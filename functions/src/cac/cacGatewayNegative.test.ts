import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    CacGatewayDeps,
    CacGatewaySecurityEvent,
    handleCacGatewayRequest,
} from './cacGateway';
import { CacGatewayRequestLike, CacGatewayResponseLike } from './cacGatewayContract';
import { CacDaemonTestDouble } from './daemonTestDouble';
import {
    AssertionKeyring,
    CAC_ASSERTION_AUDIENCE,
    CAC_ASSERTION_HEADER_NAME,
    CAC_ASSERTION_TTL_MS,
} from './tenantAssertion';

/**
 * ENC-1030 acceptance suite: tenant identity comes from the verified ID
 * token ONLY. Every smuggling variant below must resolve to the token's
 * uid at the daemon, with the identity fields stripped from the forwarded
 * body and a security event fired — and unauthenticated calls must never
 * reach the daemon at all.
 */

const NOW_MS = 1_700_000_000_000;
const DAEMON_URL = 'https://cac-daemon.example.test/mcp';
const DAEMON_BEARER = 'daemon-transport-bearer';
const KEYRING: AssertionKeyring = {
    current: { kid: 'k1', secret: 'test-assertion-secret' },
};

const IDENTITY_KEYS: ReadonlySet<string> = new Set([
    'tenant',
    'tenant_id',
    'tenantid',
    'uid',
    'principal',
    'owner',
    'owner_id',
    'ownerid',
    'user_id',
    'userid',
]);

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: Record<string, string | string[] | undefined> = {
        authorization: 'Bearer token-a',
    };
    query?: Record<string, unknown>;
    body: unknown;
    rawBody?: unknown;

    constructor(overrides: Partial<FakeRequest> = {}) {
        super();
        Object.assign(this, overrides);
        if (overrides.headers) {
            this.headers = overrides.headers;
        }
        if (overrides.body !== undefined) {
            this.body = overrides.body;
        }
    }
}

class FakeResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: Buffer[] = [];
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    writeHead(status: number, headers: Record<string, string>): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

function decodeAssertionPayload(assertion: string): Record<string, unknown> {
    const segments = assertion.split('.');
    expect(segments.length).to.be.greaterThan(1);
    return JSON.parse(Buffer.from(segments[1], 'base64url').toString('utf8')) as Record<
        string,
        unknown
    >;
}

function expectNoIdentityKeys(body: Record<string, unknown>): void {
    const scopes: Array<Record<string, unknown>> = [body];
    const params = body.params;
    if (typeof params === 'object' && params !== null && !Array.isArray(params)) {
        scopes.push(params as Record<string, unknown>);
        const args = (params as Record<string, unknown>).arguments;
        if (typeof args === 'object' && args !== null && !Array.isArray(args)) {
            scopes.push(args as Record<string, unknown>);
        }
    }
    for (const scope of scopes) {
        for (const key of Object.keys(scope)) {
            expect(IDENTITY_KEYS.has(key.toLowerCase()), `identity key forwarded: ${key}`).to.equal(
                false,
            );
        }
    }
}

interface Harness {
    deps: CacGatewayDeps;
    securityEvents: CacGatewaySecurityEvent[];
    capturedAssertions: string[];
}

interface HarnessOptions {
    double?: CacDaemonTestDouble;
}

function makeHarness(options: HarnessOptions = {}): Harness {
    const securityEvents: CacGatewaySecurityEvent[] = [];
    const capturedAssertions: string[] = [];
    let jtiCounter = 0;

    const daemonFetch: typeof fetch = async (_input, init) => {
        const headers = (init?.headers ?? {}) as Record<string, string>;
        const assertion = headers[CAC_ASSERTION_HEADER_NAME];
        if (assertion) {
            capturedAssertions.push(assertion);
        }
        if (!options.double) {
            return new Response(JSON.stringify({ jsonrpc: '2.0', id: 1, result: {} }), {
                status: 200,
                headers: { 'Content-Type': 'application/json' },
            });
        }
        const result = await options.double.handle({
            authorization: headers.Authorization,
            assertion,
            body: JSON.parse((init?.body as string) ?? '{}') as Record<string, unknown>,
        });
        if (result.status === 202) {
            return new Response(null, { status: 202 });
        }
        return new Response(result.body !== undefined ? JSON.stringify(result.body) : null, {
            status: result.status,
            headers: { 'Content-Type': 'application/json' },
        });
    };

    const deps: CacGatewayDeps = {
        verifyIdToken: async (token) => {
            if (token === 'token-a') {
                return { uid: 'user-a' };
            }
            if (token === 'token-expired') {
                throw codedError('auth/id-token-expired');
            }
            if (token === 'token-revoked') {
                throw codedError('auth/id-token-revoked');
            }
            throw new Error('invalid token');
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        assertionKeyring: () => KEYRING,
        newJti: () => `jti-${++jtiCounter}`,
        daemon: { url: DAEMON_URL, bearer: DAEMON_BEARER, fetch: daemonFetch },
        onCallLog: () => undefined,
        onSecurityEvent: (event) => {
            securityEvents.push(event);
        },
        nowMs: () => NOW_MS,
    };
    return { deps, securityEvents, capturedAssertions };
}

function makeDouble(): CacDaemonTestDouble {
    return new CacDaemonTestDouble({
        transportBearer: DAEMON_BEARER,
        keyring: KEYRING,
        nowMs: NOW_MS,
    });
}

function toolsCallBody(extra: Record<string, unknown> = {}): Record<string, unknown> {
    return {
        jsonrpc: '2.0',
        id: 1,
        method: 'tools/call',
        params: { name: 'run', arguments: { prompt: 'hello' } },
        ...extra,
    };
}

async function run(req: FakeRequest, deps: CacGatewayDeps): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleCacGatewayRequest(
        req as unknown as CacGatewayRequestLike,
        res as unknown as CacGatewayResponseLike,
        deps,
    );
    return res;
}

function forwardedBody(double: CacDaemonTestDouble): Record<string, unknown> {
    expect(double.calls).to.have.lengthOf(1);
    return (double.calls[0] as { body: Record<string, unknown> }).body;
}

describe('cacGateway tenant-identity acceptance (ENC-1030)', () => {
    describe('identity smuggling resolves to the token uid', () => {
        it("top-level body field 'tenant'", async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            await run(new FakeRequest({ body: toolsCallBody({ tenant: 'user-b' }) }), deps);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            expectNoIdentityKeys(forwardedBody(double));
            const event = securityEvents.find((e) => e.kind === 'identity_field_in_request');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('tenant');
        });

        it("params.arguments 'tenant_id'", async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            const body = toolsCallBody();
            (body.params as Record<string, unknown>).arguments = {
                tenant_id: 'user-b',
                prompt: 'hello',
            };
            await run(new FakeRequest({ body }), deps);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            expectNoIdentityKeys(forwardedBody(double));
            const event = securityEvents.find((e) => e.kind === 'identity_field_in_request');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('params.arguments.tenant_id');
        });

        it("params 'tenant_id'", async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            const body = toolsCallBody();
            (body.params as Record<string, unknown>).tenant_id = 'user-b';
            await run(new FakeRequest({ body }), deps);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            expectNoIdentityKeys(forwardedBody(double));
            const event = securityEvents.find((e) => e.kind === 'identity_field_in_request');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('params.tenant_id');
        });

        it("header 'x-tenant-id'", async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            await run(
                new FakeRequest({
                    body: toolsCallBody(),
                    headers: { authorization: 'Bearer token-a', 'x-tenant-id': 'user-b' },
                }),
                deps,
            );
            expect(double.lastResolvedTenant()).to.equal('user-a');
            expectNoIdentityKeys(forwardedBody(double));
            const event = securityEvents.find((e) => e.kind === 'identity_header');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('x-tenant-id');
        });

        it("query '?tenant='", async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            await run(
                new FakeRequest({ body: toolsCallBody(), query: { tenant: 'user-b' } }),
                deps,
            );
            expect(double.lastResolvedTenant()).to.equal('user-a');
            expectNoIdentityKeys(forwardedBody(double));
            const event = securityEvents.find((e) => e.kind === 'identity_query_param');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('tenant');
        });
    });

    describe('unauthenticated calls never reach the daemon', () => {
        it('expired token -> 401, daemon untouched', async () => {
            const double = makeDouble();
            const { deps } = makeHarness({ double });
            const res = await run(
                new FakeRequest({
                    body: toolsCallBody(),
                    headers: { authorization: 'Bearer token-expired' },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(double.calls).to.have.lengthOf(0);
        });

        it('revoked token -> 401, daemon untouched', async () => {
            const double = makeDouble();
            const { deps } = makeHarness({ double });
            const res = await run(
                new FakeRequest({
                    body: toolsCallBody(),
                    headers: { authorization: 'Bearer token-revoked' },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(double.calls).to.have.lengthOf(0);
        });

        it('no token -> 401, daemon untouched', async () => {
            const double = makeDouble();
            const { deps } = makeHarness({ double });
            const res = await run(new FakeRequest({ body: toolsCallBody(), headers: {} }), deps);
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(double.calls).to.have.lengthOf(0);
        });
    });

    describe('assertion contents', () => {
        it('binds sub to the token uid, aud to the daemon, and the TTL window', async () => {
            const { deps, capturedAssertions } = makeHarness();
            await run(new FakeRequest({ body: toolsCallBody() }), deps);
            expect(capturedAssertions).to.have.lengthOf(1);
            const payload = decodeAssertionPayload(capturedAssertions[0]);
            expect(payload.sub).to.equal('user-a');
            expect(payload.sub).to.not.equal('user-b');
            expect(CAC_ASSERTION_AUDIENCE).to.equal('cac-daemon');
            expect(payload.aud).to.equal('cac-daemon');
            expect((payload.exp as number) - (payload.iat as number)).to.equal(
                CAC_ASSERTION_TTL_MS,
            );
        });

        it('mints a distinct jti per call', async () => {
            const { deps, capturedAssertions } = makeHarness();
            await run(new FakeRequest({ body: toolsCallBody() }), deps);
            await run(new FakeRequest({ body: toolsCallBody() }), deps);
            expect(capturedAssertions).to.have.lengthOf(2);
            const first = decodeAssertionPayload(capturedAssertions[0]);
            const second = decodeAssertionPayload(capturedAssertions[1]);
            expect(first.jti).to.be.a('string').and.not.empty;
            expect(second.jti).to.be.a('string').and.not.empty;
            expect(first.jti).to.not.equal(second.jti);
        });

        it('a gateway-minted assertion replays at the daemon only once', async () => {
            // Mint through the gateway against a stub fetch so the double
            // has not already consumed this assertion's jti.
            const { deps, capturedAssertions } = makeHarness();
            await run(new FakeRequest({ body: toolsCallBody() }), deps);
            expect(capturedAssertions).to.have.lengthOf(1);
            const assertion = capturedAssertions[0];

            const double = makeDouble();
            const first = await double.handle({
                authorization: `Bearer ${DAEMON_BEARER}`,
                assertion,
                body: { jsonrpc: '2.0', id: 1, method: 'tools/list', params: {} },
            });
            expect(first.status).to.equal(200);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            const second = await double.handle({
                authorization: `Bearer ${DAEMON_BEARER}`,
                assertion,
                body: { jsonrpc: '2.0', id: 1, method: 'tools/list', params: {} },
            });
            expect(second.status).to.equal(401);
        });
    });
});
