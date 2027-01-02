import { expect } from 'chai';
import 'mocha';
import { codedError, FakeRequest, GATEWAY_TEST_DAEMON_BEARER, GATEWAY_TEST_DAEMON_URL } from './cacTestFakes';
import { GATEWAY_TEST_KEYRING, GATEWAY_TEST_NOW_MS, GATEWAY_TEST_TOKEN, jsonResponse, makeCacGatewayHarness, runCacGateway } from './cacTestFakes';
import { CAC_ASSERTION_HEADER_NAME, InMemoryAssertionReplayCache, verifyTenantAssertion } from './tenantAssertion';

const NOW_MS = GATEWAY_TEST_NOW_MS;
const ORIGIN = new URL(GATEWAY_TEST_DAEMON_URL).origin;
const AUTH = 'Bearer ' + GATEWAY_TEST_TOKEN;

function makeRequest(method: string, pathname: string, o: Partial<FakeRequest> = {}): FakeRequest {
    const req = new FakeRequest({ ...o, method, path: pathname }); req.url = o.url ?? pathname;
    if (o.headers) req.headers = o.headers; if (o.body !== undefined) req.body = o.body;
    if (o.query !== undefined) req.query = o.query;
    return req;
}

function expectAssertion(headers: Record<string, string> | undefined): void {
    const assertion = headers?.[CAC_ASSERTION_HEADER_NAME]; expect(assertion).to.be.a('string').and.not.empty;
    const claims = verifyTenantAssertion(assertion as string, GATEWAY_TEST_KEYRING, new InMemoryAssertionReplayCache(), NOW_MS);
    expect(claims.ok).to.equal(true); if (claims.ok) expect(claims.tenantUid).to.equal('user-a');
}

const ROUTES: ReadonlyArray<readonly [string, string]> = [
    ['GET', '/api/environments'], ['POST', '/api/environments'], ['GET', '/api/environments/env-1'],
    ['GET', '/api/environments/env-1/branches'], ['GET', '/api/checkpoints'],
    ['POST', '/api/environments/env-1/start'], ['GET', '/api/account/github-installation'],
    ['POST', '/api/account/github/connect'], ['POST', '/api/account/github-installation/unregister'],
    ['GET', '/api/sessions/sess-1/pull-requests'], ['GET', '/api/sessions/sess-1/pull-requests/pr-9'],
    ['POST', '/api/sessions/sess-1/pull-requests/pr-9/merge'], ['GET', '/api/sessions/sess-1/working-diff'],
    ['GET', '/api/sessions/sess-1/artifacts'],
    ['POST', '/api/sessions/sess-1/artifacts/art-1/ack'],
];

describe('cacGateway management routes (ENC-1102)', () => {
    describe('forwarding', () => {
        for (const [method, pathname] of ROUTES) {
            it(`forwards ${method} ${pathname} with daemon bearer and assertion`, async () => {
                const { deps, daemonFetch, callEvents } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, { ok: true }));
                const body = method === 'POST' ? { ping: 1 } : undefined;
                const res = await runCacGateway(makeRequest(method, pathname, { body }), deps);
                expect(daemonFetch.calls).to.have.lengthOf(1); const call = daemonFetch.calls[0];
                expect(call.url).to.equal(`${ORIGIN}${pathname}`); expect(call.init.method).to.equal(method);
                expect(call.init.headers?.Authorization).to.equal(`Bearer ${GATEWAY_TEST_DAEMON_BEARER}`);
                expect(call.init.headers?.Authorization).to.not.contain(GATEWAY_TEST_TOKEN); expectAssertion(call.init.headers);
                expect(call.init.headers?.Accept).to.equal('application/json');
                expect(call.init.headers?.['Mcp-Session-Id']).to.equal(undefined);
                expect(call.init.headers?.['Content-Type']).to.equal(method === 'POST' ? 'application/json' : undefined);
                expect(call.init.body).to.equal(method === 'POST' ? JSON.stringify(body) : undefined);
                expect(res.writeHeadStatus).to.equal(200); expect(res.bodyText()).to.equal(JSON.stringify({ ok: true }));
                expect(callEvents).to.have.lengthOf(1); expect(callEvents[0]).to.deep.include({ uid: 'user-a', tenant: 'user-a', outcome: 'forwarded', status: 200 });
                expect(callEvents[0].method).to.contain(method); expect(callEvents[0].method).to.not.contain('env-1');
                expect(callEvents[0].method).to.not.contain('sess-1'); expect(callEvents[0].method).to.not.contain('pr-9');
            });
        }
        it('forwards merge to /pull-requests/7/merge and logs the merge template', async () => {
            const { deps, daemonFetch, callEvents } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
            const res = await runCacGateway(makeRequest('POST', '/api/sessions/sess-1/pull-requests/7/merge', { body: {} }), deps);
            expect(res.writeHeadStatus).to.equal(200); expect(daemonFetch.calls[0].url.endsWith('/pull-requests/7/merge')).to.equal(true);
            expect(callEvents[0].method).to.equal('POST /api/sessions/{seg}/pull-requests/{seg}/merge');
        });
        for (const seg of ['my%20env', '%252e']) {
            it(`preserves percent-encoding ${seg} as sent and logs the template`, async () => {
                const { deps, daemonFetch, callEvents } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
                const res = await runCacGateway(makeRequest('GET', `/api/environments/${seg}`), deps);
                expect(res.writeHeadStatus).to.equal(200); expect(daemonFetch.calls[0].url).to.equal(`${ORIGIN}/api/environments/${seg}`);
                expect(callEvents[0].method).to.equal('GET /api/environments/{seg}');
            });
        }
        it('forwards an empty-body POST as {}', async () => {
            const { deps, daemonFetch } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
            await runCacGateway(makeRequest('POST', '/api/account/github/connect'), deps);
            expect(daemonFetch.calls[0].init.body).to.equal('{}');
        });
        it('never forwards MCP session headers or the client token', async () => {
            const { deps, daemonFetch } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
            await runCacGateway(makeRequest('GET', '/api/environments', {
                headers: { authorization: AUTH, 'mcp-session-id': 's42', 'mcp-protocol-version': '2025-06-18' },
            }), deps);
            const headers = daemonFetch.calls[0].init.headers ?? {}; expect(headers['Mcp-Session-Id']).to.equal(undefined);
            expect(headers['MCP-Protocol-Version']).to.equal(undefined);
            expect(Object.values(headers).join(' ')).to.not.contain(GATEWAY_TEST_TOKEN);
        });
    });
    describe('identity scan', () => {
        it('strips body keys at depth, identity headers, and identity query keys', async () => {
            const { deps, daemonFetch, securityEvents } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
            await runCacGateway(makeRequest('POST', '/api/environments', { url: '/api/environments?tenant=user-b&keep=yes',
                headers: { authorization: AUTH, 'x-tenant-id': 'user-b' },
                query: { tenant: 'user-b', keep: 'yes' },
                body: { name: 'x', tenant: 'user-b', nested: { owner_id: 'user-b', keep: 1 }, steps: [{ uid: 'user-b', action: 'run' }] },
            }), deps);
            const call = daemonFetch.calls[0]; expect(call.url).to.equal(`${ORIGIN}/api/environments?keep=yes`);
            expect(JSON.parse(call.init.body as string)).to.deep.equal({ name: 'x', nested: { keep: 1 }, steps: [{ action: 'run' }] });
            expect(Object.keys(call.init.headers ?? {}).map((n) => n.toLowerCase())).to.not.include('x-tenant-id');
            const fields = (kind: string): string[] => securityEvents.find((e) => e.kind === kind)?.fields ?? [];
            expect(fields('identity_field_in_request')).to.include('tenant'); expect(fields('identity_field_in_request')).to.include('nested.owner_id');
            expect(fields('identity_field_in_request')).to.include('steps.0.uid'); expect(fields('identity_header')).to.include('x-tenant-id');
            expect(fields('identity_query_param')).to.include('tenant');
        });
        for (const bad of ['tenant[]=victim', 'tenant[x]=victim']) {
            it(`drops bracket-form identity query ${bad} and forwards only keep=1`, async () => {
                const { deps, daemonFetch } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
                await runCacGateway(makeRequest('GET', '/api/environments', { url: `/api/environments?${bad}&keep=1` }), deps);
                expect(daemonFetch.calls[0].url).to.equal(`${ORIGIN}/api/environments?keep=1`);
            });
        }
        it('forwards non-identity params from the parsed query object', async () => {
            const { deps, daemonFetch, securityEvents } = makeCacGatewayHarness(); daemonFetch.push(jsonResponse(200, {}));
            await runCacGateway(makeRequest('GET', '/api/sessions/sess-1/pull-requests', {
                url: '/api/sessions/sess-1/pull-requests', query: { state: 'open', user_id: 'user-b' },
            }), deps);
            expect(daemonFetch.calls[0].url).to.equal(`${ORIGIN}/api/sessions/sess-1/pull-requests?state=open`);
            expect(securityEvents.find((e) => e.kind === 'identity_query_param')?.fields).to.include('user_id');
        });
    });
    describe('gate and route refusals', () => {
        it('refuses bad token / unentitled / rate-limited / malformed JSON, never fetching', async () => {
            const cases: Array<{ setup: () => ReturnType<typeof makeCacGatewayHarness>; req: FakeRequest; status: number; code: string }> = [
                { setup: () => makeCacGatewayHarness(), req: makeRequest('GET', '/api/environments', { headers: { authorization: 'Bearer [REDACTED]' } }), status: 401, code: 'unauthenticated' },
                { setup: () => makeCacGatewayHarness({ assertEntitled: async () => { throw codedError('permission-denied'); } }), req: makeRequest('POST', '/api/environments', { body: {} }), status: 403, code: 'entitlement_required' },
                { setup: () => { const h = makeCacGatewayHarness(); h.deps.rateLimiter = { assertAndRecord: async () => { throw codedError('resource-exhausted'); } }; return h; }, req: makeRequest('GET', '/api/environments'), status: 429, code: 'rate_limited' },
                { setup: () => makeCacGatewayHarness(), req: makeRequest('POST', '/api/environments', { body: '{not json' }), status: 400, code: 'invalid_request' },
            ];
            for (const c of cases) {
                const { deps, daemonFetch } = c.setup(); const res = await runCacGateway(c.req, deps);
                expect(res.statusCode).to.equal(c.status); expect(res.errorBody().error.code).to.equal(c.code);
                expect(daemonFetch.calls).to.have.lengthOf(0);
            }
        });
        const NOT_FOUND: ReadonlyArray<readonly [string, string]> = [
            ['GET', '/api/users'], ['GET', '/api/environments/a/b/c'], ['GET', '/api/environments/../x'], ['GET', '/api/environments/%2e%2e'],
            ['POST', '/api/environments/../x'], ['GET', '/api/environments/'], ['GET', '/api/environments//x'], ['GET', '/api/environments/%2E'],
            ['GET', '/api'], ['GET', '/other'], ['POST', '/other'], ['GET', '/'], ['POST', '/api/environments/%2e%2e/x'], ['GET', '/api/sessions/%2e%2e/working-diff'],
            ['GET', '/api/environments/a%2fb'], ['GET', '/api/environments/a%5cb'],
        ];
        for (const [method, pathname] of NOT_FOUND) {
            it(`refuses ${method} ${pathname} with 404, never fetching`, async () => {
                const { deps, daemonFetch } = makeCacGatewayHarness();
                const res = await runCacGateway(makeRequest(method, pathname, { body: {} }), deps);
                expect(res.statusCode).to.equal(404);
                expect(res.errorBody().error.code).to.equal('not_found'); expect(daemonFetch.calls).to.have.lengthOf(0);
            });
        }
        const WRONG_METHOD: ReadonlyArray<readonly [string, string]> = [
            ['DELETE', '/api/environments'], ['POST', '/api/environments/env-1'],
            ['PUT', '/api/sessions/sess-1/working-diff'], ['POST', '/api/account/github-installation'],
            ['DELETE', '/api/sessions/sess-1/pull-requests/pr-9'], ['POST', '/api/sessions/sess-1/pull-requests'],
            ['POST', '/api/sessions/sess-1/pull-requests/pr-9'],
        ];
        for (const [method, pathname] of WRONG_METHOD) {
            it(`refuses ${method} ${pathname} with 405, never fetching`, async () => {
                const { deps, daemonFetch } = makeCacGatewayHarness();
                const res = await runCacGateway(makeRequest(method, pathname, { body: {} }), deps);
                expect(res.statusCode).to.equal(405);
                expect(res.errorBody().error.code).to.equal('method_not_allowed'); expect(daemonFetch.calls).to.have.lengthOf(0);
            });
        }
    });
    describe('response passthrough', () => {
        it('passes status, content-type, cache-control, and body through', async () => {
            const { deps, daemonFetch } = makeCacGatewayHarness();
            daemonFetch.push(new Response(JSON.stringify({ created: true }), { status: 201, headers: { 'Content-Type': 'application/json; charset=utf-8' } }));
            const res = await runCacGateway(makeRequest('POST', '/api/environments', { body: { name: 'x' } }), deps);
            expect(res.writeHeadStatus).to.equal(201);
            expect(res.writeHeadHeaders['content-type']).to.contain('application/json'); expect(res.writeHeadHeaders['cache-control']).to.equal('no-store');
            expect(res.bodyText()).to.equal(JSON.stringify({ created: true })); expect(res.ended).to.equal(true);
        });
        it('passes a 202 body through instead of swallowing it like MCP', async () => {
            const { deps, daemonFetch, callEvents } = makeCacGatewayHarness();
            daemonFetch.push(new Response(JSON.stringify({ accepted: true }), { status: 202, headers: { 'Content-Type': 'application/json' } }));
            const res = await runCacGateway(makeRequest('POST', '/api/environments/env-1/start', { body: {} }), deps);
            expect(res.writeHeadStatus).to.equal(202); expect(res.bodyText()).to.equal(JSON.stringify({ accepted: true }));
            expect(callEvents[0].method).to.equal('POST /api/environments/{seg}/{seg}');
        });
        it('artifact download passes binary headers through and sends no JSON Accept', async () => {
            const { deps, daemonFetch } = makeCacGatewayHarness();
            daemonFetch.push(new Response(new Uint8Array([37, 80, 68, 70]), {
                status: 200,
                headers: {
                    'Content-Type': 'application/pdf',
                    'Content-Disposition': 'attachment; filename="report.pdf"',
                    'Content-Length': '4',
                    'X-Content-Type-Options': 'nosniff',
                },
            }));
            const res = await runCacGateway(makeRequest('GET', '/api/sessions/sess-1/artifacts/art-1'), deps);
            expect(res.writeHeadStatus).to.equal(200);
            expect(res.writeHeadHeaders['content-type']).to.equal('application/pdf');
            expect(res.writeHeadHeaders['content-disposition']).to.equal('attachment; filename="report.pdf"');
            expect(res.writeHeadHeaders['content-length']).to.equal('4');
            expect(res.writeHeadHeaders['x-content-type-options']).to.equal('nosniff');
            expect(res.writeHeadHeaders['cache-control']).to.equal('no-store');
            expect(daemonFetch.calls[0].init.headers?.Accept).to.equal(undefined);
            expect(Array.from(Buffer.from(res.bodyText(), 'latin1')).map((b) => b & 0xff)).to.deep.equal([37, 80, 68, 70]);
        });
        it('artifact ack passes the daemon 201 through', async () => {
            const { deps, daemonFetch, callEvents } = makeCacGatewayHarness();
            daemonFetch.push(jsonResponse(201, { ok: true, session_id: 'sess-1', artifact_id: 'art-1', seq: 3, type: 'session.artifact_acked' }));
            const res = await runCacGateway(makeRequest('POST', '/api/sessions/sess-1/artifacts/art-1/ack', { body: {} }), deps);
            expect(res.writeHeadStatus).to.equal(201);
            expect(daemonFetch.calls[0].url.endsWith('/artifacts/art-1/ack')).to.equal(true);
            expect(callEvents[0].method).to.equal('POST /api/sessions/{seg}/artifacts/{seg}/ack');
        });
        it('maps an upstream fetch failure to 502 upstream_error', async () => {
            const { deps, daemonFetch, callEvents } = makeCacGatewayHarness(); daemonFetch.pushError(new Error('connection refused'));
            const res = await runCacGateway(makeRequest('GET', '/api/environments'), deps);
            expect(daemonFetch.calls).to.have.lengthOf(1); expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('upstream_error');
            expect(callEvents[0]).to.deep.include({ method: 'GET /api/environments', outcome: 'upstream_error' });
        });
        it('maps an unparseable daemon url to 502 upstream_error without fetching', async () => {
            const { deps, daemonFetch, callEvents } = makeCacGatewayHarness(); deps.daemon.url = 'not a url';
            const res = await runCacGateway(makeRequest('GET', '/api/environments'), deps);
            expect(res.statusCode).to.equal(502); expect(res.errorBody().error.code).to.equal('upstream_error');
            expect(callEvents).to.have.lengthOf(1);
            expect(callEvents[0]).to.deep.include({ uid: 'user-a', tenant: 'user-a', method: 'GET /api/environments',
                outcome: 'upstream_error', status: 502 });
            expect(daemonFetch.calls).to.have.lengthOf(0);
        });
    });
});
