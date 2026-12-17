import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    CacGatewayCallEvent,
    CacGatewayDeps,
    CacGatewaySecurityEvent,
    handleCacGatewayRequest,
} from './cacGateway';
import { CacGatewayRequestLike, CacGatewayResponseLike } from './cacGatewayContract';
import {
    AssertionKeyring,
    CAC_ASSERTION_HEADER_NAME,
    InMemoryAssertionReplayCache,
    verifyTenantAssertion,
} from './tenantAssertion';

const NOW_MS = 1_700_000_000_000;
const VALID_TOKEN = 'token-a';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const DAEMON_URL = 'https://cac-daemon.example.test/mcp';
const DAEMON_BEARER = 'daemon-transport-bearer';
const KEYRING: AssertionKeyring = {
    current: { kid: 'k1', secret: 'test-assertion-secret' },
};

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: Record<string, string | string[] | undefined> = {
        authorization: VALID_AUTH_HEADER,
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

    bodyText(): string {
        return Buffer.concat(this.chunks).toString('utf8');
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }
}

interface FetchCall {
    url: string;
    init: {
        method?: string;
        headers?: Record<string, string>;
        body?: string;
        signal?: AbortSignal;
    };
}

class FakeDaemonFetch {
    readonly calls: FetchCall[] = [];
    private readonly queue: Array<() => Response> = [];

    push(response: Response): void {
        this.queue.push(() => response);
    }

    pushError(error: Error): void {
        this.queue.push(() => {
            throw error;
        });
    }

    readonly fetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : (input as { url: string }).url;
        const callInit = (init ?? {}) as FetchCall['init'];
        this.calls.push({ url, init: callInit });
        const next = this.queue.shift();
        if (!next) {
            throw new Error('FakeDaemonFetch: no queued response');
        }
        return next();
    };
}

function jsonResponse(status: number, body: unknown): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': 'application/json' },
    });
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

interface Harness {
    deps: CacGatewayDeps;
    daemonFetch: FakeDaemonFetch;
    callEvents: CacGatewayCallEvent[];
    securityEvents: CacGatewaySecurityEvent[];
}

function makeDeps(overrides: Partial<CacGatewayDeps> = {}): Harness {
    const daemonFetch = new FakeDaemonFetch();
    const callEvents: CacGatewayCallEvent[] = [];
    const securityEvents: CacGatewaySecurityEvent[] = [];
    let jtiCounter = 0;
    const deps: CacGatewayDeps = {
        verifyIdToken: async (token) => {
            if (token === VALID_TOKEN) {
                return { uid: 'user-a' };
            }
            throw new Error('invalid token');
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        assertionKeyring: () => KEYRING,
        newJti: () => `jti-${++jtiCounter}`,
        daemon: { url: DAEMON_URL, bearer: DAEMON_BEARER, fetch: daemonFetch.fetch },
        onCallLog: (event) => {
            callEvents.push(event);
        },
        onSecurityEvent: (event) => {
            securityEvents.push(event);
        },
        nowMs: () => NOW_MS,
        ...overrides,
    };
    return { deps, daemonFetch, callEvents, securityEvents };
}

function makeRequest(overrides: Partial<FakeRequest> = {}): FakeRequest {
    const req = new FakeRequest();
    req.body = { jsonrpc: '2.0', id: 1, method: 'tools/list', params: {} };
    Object.assign(req, overrides);
    if (overrides.headers) {
        req.headers = overrides.headers;
    }
    if (overrides.body !== undefined) {
        req.body = overrides.body;
    }
    return req;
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

describe('cacGateway (ENC-1030)', () => {
    describe('gates', () => {
        it('rejects non-POST with 405 method_not_allowed and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps();
            const res = await run(makeRequest({ method: 'GET' }), deps);
            expect(res.statusCode).to.equal(405);
            expect(res.errorBody().error.code).to.equal('method_not_allowed');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });

        it('rejects missing Authorization with 401 and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps();
            const res = await run(makeRequest({ headers: {} }), deps);
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });

        it('rejects a bad ID token with 401 and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps();
            const res = await run(
                makeRequest({ headers: { authorization: 'Bearer bad-token' } }),
                deps,
            );
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });

        it('rejects unentitled callers with 403 entitlement_required and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps({
                assertEntitled: async () => {
                    throw codedError('permission-denied');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('entitlement_required');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });

        it('rejects malformed JSON with 400 invalid_request and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps();
            const res = await run(makeRequest({ body: '{not json' }), deps);
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });

        it('rejects an array body with 400 invalid_request and never fetches', async () => {
            const { deps, daemonFetch } = makeDeps();
            const res = await run(
                makeRequest({ body: [{ jsonrpc: '2.0', id: 1, method: 'tools/list' }] }),
                deps,
            );
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });
    });

    describe('forwarding', () => {
        it('forwards tools/list with the daemon bearer and a verifiable assertion for the caller uid, passing the response through verbatim', async () => {
            const upstreamBody = { jsonrpc: '2.0', id: 1, result: { tools: [] } };
            const { deps, daemonFetch, callEvents } = makeDeps();
            daemonFetch.push(jsonResponse(200, upstreamBody));
            const res = await run(makeRequest(), deps);

            expect(daemonFetch.calls).to.have.lengthOf(1);
            const call = daemonFetch.calls[0];
            expect(call.url).to.equal(DAEMON_URL);
            expect(call.init.method).to.equal('POST');
            expect(call.init.headers?.Authorization).to.equal(`Bearer ${DAEMON_BEARER}`);
            const assertion = call.init.headers?.[CAC_ASSERTION_HEADER_NAME];
            expect(assertion).to.be.a('string').and.not.empty;
            const claims = await verifyTenantAssertion({
                assertion: assertion as string,
                keyring: KEYRING,
                replayCache: new InMemoryAssertionReplayCache(),
                nowMs: NOW_MS,
            });
            expect(claims.sub).to.equal('user-a');

            expect(res.writeHeadStatus).to.equal(200);
            expect(res.bodyText()).to.equal(JSON.stringify(upstreamBody));
            expect(res.ended).to.equal(true);
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0]).to.deep.include({
                uid: 'user-a',
                tenant: 'user-a',
                method: 'tools/list',
                outcome: 'forwarded',
                status: 200,
            });
        });

        it('answers a notification (no id) with 202 and an empty body when the daemon returns 202', async () => {
            const { deps, daemonFetch } = makeDeps();
            daemonFetch.push(new Response(null, { status: 202 }));
            const res = await run(
                makeRequest({
                    body: {
                        jsonrpc: '2.0',
                        method: 'notifications/initialized',
                        params: {},
                    },
                }),
                deps,
            );
            expect(daemonFetch.calls).to.have.lengthOf(1);
            expect(res.writeHeadStatus).to.equal(202);
            expect(res.bodyText()).to.equal('');
            expect(res.ended).to.equal(true);
        });

        it('passes a daemon 401 through with status and body unchanged', async () => {
            const upstreamBody = { error: { code: -32001, message: 'daemon unauthorized' } };
            const { deps, daemonFetch } = makeDeps();
            daemonFetch.push(jsonResponse(401, upstreamBody));
            const res = await run(makeRequest(), deps);
            expect(daemonFetch.calls).to.have.lengthOf(1);
            expect(res.writeHeadStatus).to.equal(401);
            expect(res.bodyText()).to.equal(JSON.stringify(upstreamBody));
            expect(res.ended).to.equal(true);
        });

        it('maps a daemon fetch failure to 502 upstream_error', async () => {
            const { deps, daemonFetch, callEvents } = makeDeps();
            daemonFetch.pushError(new Error('connection refused'));
            const res = await run(makeRequest(), deps);
            expect(daemonFetch.calls).to.have.lengthOf(1);
            expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('upstream_error');
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0].outcome).to.equal('upstream_error');
        });
    });
});
