import { expect } from 'chai';
import 'mocha';
import {
    codedError,
    FakeRequest,
    GATEWAY_TEST_DAEMON_BEARER,
    GATEWAY_TEST_DAEMON_URL,
    GATEWAY_TEST_KEYRING,
    GATEWAY_TEST_NOW_MS,
    GATEWAY_TEST_TOKEN,
    jsonResponse,
    makeCacGatewayHarness,
    runCacGateway,
} from './cacTestFakes';
import {
    CAC_ASSERTION_HEADER_NAME,
    InMemoryAssertionReplayCache,
    verifyTenantAssertion,
} from './tenantAssertion';

const NOW_MS = GATEWAY_TEST_NOW_MS;
const VALID_TOKEN = GATEWAY_TEST_TOKEN;
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const DAEMON_URL = GATEWAY_TEST_DAEMON_URL;
const DAEMON_BEARER = GATEWAY_TEST_DAEMON_BEARER;
const KEYRING = GATEWAY_TEST_KEYRING;

const makeDeps = makeCacGatewayHarness;
const run = runCacGateway;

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
            const { deps, daemonFetch, callEvents } = makeDeps();
            const res = await run(makeRequest({ headers: {} }), deps);
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(daemonFetch.calls).to.have.lengthOf(0);
            // ENC-1327: the refused log line carries the gate reason so
            // the refusal is diagnosable from logs alone.
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0]).to.deep.include({
                uid: null,
                tenant: null,
                outcome: 'refused',
                status: 401,
                reason: 'missing_bearer',
            });
            expect(callEvents[0]).to.not.have.property('authErrorCode');
        });

        it('logs verify_failed with the Firebase authErrorCode on refusal (ENC-1327)', async () => {
            const { deps, daemonFetch, callEvents } = makeDeps({
                verifyIdToken: async () => {
                    throw codedError('auth/id-token-expired');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(401);
            expect(daemonFetch.calls).to.have.lengthOf(0);
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0]).to.deep.include({
                uid: null,
                tenant: null,
                outcome: 'refused',
                status: 401,
                reason: 'verify_failed',
                authErrorCode: 'auth/id-token-expired',
            });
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
            const { deps, daemonFetch, callEvents } = makeDeps({
                assertEntitled: async () => {
                    throw codedError('permission-denied');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('entitlement_required');
            expect(daemonFetch.calls).to.have.lengthOf(0);
            // ENC-1327: non-unauthenticated gate refusals carry the gate
            // code as reason, mirroring otelProxy.
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0]).to.deep.include({
                outcome: 'refused',
                status: 403,
                reason: 'permission-denied',
            });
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
            const claims = verifyTenantAssertion(
                assertion as string,
                KEYRING,
                new InMemoryAssertionReplayCache(),
                NOW_MS,
            );
            expect(claims.ok).to.equal(true);
            if (claims.ok) {
                expect(claims.tenantUid).to.equal('user-a');
            }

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

        it('forwards MCP session and protocol headers and returns the daemon session id', async () => {
            const { deps, daemonFetch } = makeDeps();
            daemonFetch.push(
                new Response(JSON.stringify({ jsonrpc: '2.0', id: 1, result: {} }), {
                    status: 200,
                    headers: {
                        'Content-Type': 'application/json',
                        'Mcp-Session-Id': 'session-42',
                    },
                }),
            );
            const res = await run(
                makeRequest({
                    headers: {
                        authorization: VALID_AUTH_HEADER,
                        'mcp-session-id': 'session-42',
                        'mcp-protocol-version': '2025-06-18',
                        'last-event-id': 'event-9',
                        accept: 'application/json, text/event-stream',
                    },
                }),
                deps,
            );
            expect(daemonFetch.calls).to.have.lengthOf(1);
            const headers = daemonFetch.calls[0].init.headers ?? {};
            expect(headers['Mcp-Session-Id']).to.equal('session-42');
            expect(headers['MCP-Protocol-Version']).to.equal('2025-06-18');
            expect(headers['Last-Event-ID']).to.equal('event-9');
            expect(headers.Accept).to.equal('application/json, text/event-stream');
            expect(res.writeHeadHeaders['mcp-session-id']).to.equal('session-42');
        });

        it('defaults the daemon Accept header to JSON and SSE when the client sent none', async () => {
            const { deps, daemonFetch } = makeDeps();
            daemonFetch.push(jsonResponse(200, { jsonrpc: '2.0', id: 1, result: {} }));
            await run(makeRequest(), deps);
            expect(daemonFetch.calls).to.have.lengthOf(1);
            expect(daemonFetch.calls[0].init.headers?.Accept).to.equal(
                'application/json, text/event-stream',
            );
        });

        it('streams a chunked upstream body to the client in order', async () => {
            const { deps, daemonFetch } = makeDeps();
            const encoder = new TextEncoder();
            daemonFetch.push(
                new Response(
                    new ReadableStream<Uint8Array>({
                        start(controller) {
                            controller.enqueue(encoder.encode('{"jsonrpc":"2.0",'));
                            controller.enqueue(encoder.encode('"id":1,"result":{}}'));
                            controller.close();
                        },
                    }),
                    { status: 200, headers: { 'Content-Type': 'application/json' } },
                ),
            );
            const res = await run(makeRequest(), deps);
            expect(res.writeHeadStatus).to.equal(200);
            expect(res.bodyText()).to.equal('{"jsonrpc":"2.0","id":1,"result":{}}');
            expect(res.ended).to.equal(true);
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
