import { expect } from 'chai';
import 'mocha';
import {
    CacGatewayDeps,
    CacGatewaySecurityEvent,
    isIdentityKey,
} from './cacGateway';
import {
    codedError,
    FakeRequest,
    GATEWAY_TEST_DAEMON_BEARER,
    GATEWAY_TEST_KEYRING,
    GATEWAY_TEST_NOW_MS,
    makeCacGatewayHarness,
    runCacGateway,
} from './cacTestFakes';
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

const NOW_MS = GATEWAY_TEST_NOW_MS;
const DAEMON_BEARER = GATEWAY_TEST_DAEMON_BEARER;
const KEYRING: AssertionKeyring = GATEWAY_TEST_KEYRING;

function decodeAssertionPayload(assertion: string): Record<string, unknown> {
    const segments = assertion.split('.');
    expect(segments.length).to.be.greaterThan(1);
    return JSON.parse(Buffer.from(segments[1], 'base64url').toString('utf8')) as Record<
        string,
        unknown
    >;
}

/**
 * Asserts no identity key survives anywhere in the forwarded body, at
 * any depth, using production's own isIdentityKey predicate so the
 * suite can never drift from the list the gateway enforces.
 */
function expectNoIdentityKeys(value: unknown, path = 'body'): void {
    if (Array.isArray(value)) {
        value.forEach((item, index) => expectNoIdentityKeys(item, `${path}.${index}`));
        return;
    }
    if (typeof value !== 'object' || value === null) {
        return;
    }
    for (const [key, nested] of Object.entries(value as Record<string, unknown>)) {
        expect(isIdentityKey(key), `identity key forwarded at ${path}: ${key}`).to.equal(false);
        expectNoIdentityKeys(nested, `${path}.${key}`);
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
    const capturedAssertions: string[] = [];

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

    const { deps, securityEvents } = makeCacGatewayHarness({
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
        daemonFetchImpl: daemonFetch,
        onCallLog: () => undefined,
    });
    return { deps, securityEvents, capturedAssertions };
}

function makeDouble(): CacDaemonTestDouble {
    return new CacDaemonTestDouble({
        transportBearer: DAEMON_BEARER,
        keyring: KEYRING,
        nowMs: () => NOW_MS,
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

const run = runCacGateway;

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

        it('deeply nested params.arguments.input.tenant', async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            const body = toolsCallBody();
            (body.params as Record<string, unknown>).arguments = {
                prompt: 'hello',
                input: { tenant: 'user-b', text: 'hi' },
            };
            await run(new FakeRequest({ body }), deps);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            const forwarded = forwardedBody(double);
            expectNoIdentityKeys(forwarded);
            const args = (forwarded.params as Record<string, unknown>).arguments as Record<
                string,
                unknown
            >;
            expect(args.input).to.deep.equal({ text: 'hi' });
            const event = securityEvents.find((e) => e.kind === 'identity_field_in_request');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('params.arguments.input.tenant');
        });

        it('identity key inside an array element', async () => {
            const double = makeDouble();
            const { deps, securityEvents } = makeHarness({ double });
            const body = toolsCallBody();
            (body.params as Record<string, unknown>).arguments = {
                prompt: 'hello',
                steps: [{ tenant: 'user-b', action: 'run' }, { action: 'wait' }],
            };
            await run(new FakeRequest({ body }), deps);
            expect(double.lastResolvedTenant()).to.equal('user-a');
            const forwarded = forwardedBody(double);
            expectNoIdentityKeys(forwarded);
            const args = (forwarded.params as Record<string, unknown>).arguments as Record<
                string,
                unknown
            >;
            expect(args.steps).to.deep.equal([{ action: 'run' }, { action: 'wait' }]);
            const event = securityEvents.find((e) => e.kind === 'identity_field_in_request');
            expect(event).to.not.equal(undefined);
            expect(event?.fields).to.include('params.arguments.steps.0.tenant');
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
