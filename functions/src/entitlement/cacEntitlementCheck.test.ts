import { expect } from 'chai';
import 'mocha';
import {
    CacEntitlementCheckDeps,
    CacEntitlementCheckFailureLog,
    CacEntitlementCheckRequest,
    runCacEntitlementCheck,
} from './cacEntitlementCheck';

describe('cacEntitlementCheck', () => {
    const NOW_MS = 1_700_000_000_000;
    const TOKEN = 'test-cac-entitlement-token';

    function makeDeps(
        overrides: Partial<CacEntitlementCheckDeps> = {},
    ): { deps: CacEntitlementCheckDeps; logs: CacEntitlementCheckFailureLog[] } {
        const logs: CacEntitlementCheckFailureLog[] = [];
        return {
            logs,
            deps: {
                getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
                nowMs: () => NOW_MS,
                logFailure: (entry) => logs.push(entry),
                ...overrides,
            },
        };
    }

    function makeReq(
        overrides: Partial<CacEntitlementCheckRequest> = {},
    ): CacEntitlementCheckRequest {
        return {
            method: 'POST',
            headers: { authorization: `Bearer ${TOKEN}` },
            body: { uid: 'alice', tenantId: 'tenant-1' },
            ...overrides,
        };
    }

    it('returns 200 entitled true for override freeAccess', async () => {
        const { deps, logs } = makeDeps();
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(true);
        expect(Object.keys(result)).to.deep.equal(['status', 'entitled']);
        expect(logs).to.deep.equal([]);
    });

    it('returns 200 entitled true for active stripe with future expiry', async () => {
        const { deps } = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: { active: true, expiryTimeMillis: NOW_MS + 60_000, planKey: 'standard' },
            }),
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(true);
        expect(Object.keys(result)).to.deep.equal(['status', 'entitled']);
    });

    it('returns 200 entitled false when a stripe doc is present but inactive', async () => {
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => ({ stripe: { active: false } }),
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(false);
        expect(Object.keys(result)).to.deep.equal(['status', 'entitled']);
        expect(logs).to.deep.equal([]);
    });

    it('returns 200 entitled false for an expired stripe doc', async () => {
        const { deps } = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: { active: true, expiryTimeMillis: NOW_MS - 1, planKey: 'standard' },
            }),
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(false);
    });

    it('returns 200 entitled false when only an inactive override doc is present', async () => {
        const { deps } = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: undefined,
                override: { freeAccess: false },
            }),
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(false);
    });

    it('returns 404 when both entitlement docs are undefined', async () => {
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => ({ stripe: undefined, override: undefined }),
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(404);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(logs).to.deep.equal([]);
    });

    it('ignores tenantId entirely', async () => {
        const { deps } = makeDeps();
        const missing = await runCacEntitlementCheck(
            makeReq({ body: { uid: 'alice' } }),
            TOKEN,
            deps,
        );
        expect(missing.status).to.equal(200);
        if (missing.status !== 200) throw new Error('expected status 200');
        expect(missing.entitled).to.equal(true);

        const wrongType = await runCacEntitlementCheck(
            makeReq({ body: { uid: 'alice', tenantId: 12345 } }),
            TOKEN,
            deps,
        );
        expect(wrongType.status).to.equal(200);
        if (wrongType.status !== 200) throw new Error('expected status 200');
        expect(wrongType.entitled).to.equal(true);
    });

    it('returns 401 for a wrong token', async () => {
        let docsRead = false;
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => {
                docsRead = true;
                return { override: { freeAccess: true } };
            },
        });
        const result = await runCacEntitlementCheck(
            makeReq({ headers: { authorization: 'Bearer wrong-token' } }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(401);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(docsRead).to.equal(false);
        expect(logs).to.deep.equal([]);
    });

    it('returns 401 for a same-length wrong token', async () => {
        let docsRead = false;
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => {
                docsRead = true;
                return { override: { freeAccess: true } };
            },
        });
        const wrongToken = 'xest-cac-entitlement-token';
        expect(wrongToken).to.have.lengthOf(TOKEN.length);
        const result = await runCacEntitlementCheck(
            makeReq({ headers: { authorization: `Bearer ${wrongToken}` } }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(401);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(docsRead).to.equal(false);
        expect(logs).to.deep.equal([]);
    });

    it('returns 401 when the Authorization header is missing', async () => {
        const { deps } = makeDeps();
        const result = await runCacEntitlementCheck(makeReq({ headers: {} }), TOKEN, deps);
        expect(result.status).to.equal(401);
        expect(Object.keys(result)).to.deep.equal(['status']);
    });

    it('returns 401 for a malformed Authorization header', async () => {
        const { deps } = makeDeps();
        const noScheme = await runCacEntitlementCheck(
            makeReq({ headers: { authorization: TOKEN } }),
            TOKEN,
            deps,
        );
        expect(noScheme.status).to.equal(401);
        expect(Object.keys(noScheme)).to.deep.equal(['status']);

        const noToken = await runCacEntitlementCheck(
            makeReq({ headers: { authorization: 'Bearer ' } }),
            TOKEN,
            deps,
        );
        expect(noToken.status).to.equal(401);
        expect(Object.keys(noToken)).to.deep.equal(['status']);
    });

    it('accepts the Bearer scheme case-insensitively with surrounding whitespace', async () => {
        const { deps } = makeDeps();
        const result = await runCacEntitlementCheck(
            makeReq({ headers: { Authorization: `  bearer   ${TOKEN}  ` } }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(200);
        if (result.status !== 200) throw new Error('expected status 200');
        expect(result.entitled).to.equal(true);
    });

    it('checks auth before method and body', async () => {
        const { deps } = makeDeps();
        const result = await runCacEntitlementCheck(
            makeReq({
                method: 'GET',
                headers: { authorization: 'Bearer wrong-token' },
                body: null,
            }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(401);
        expect(Object.keys(result)).to.deep.equal(['status']);
    });

    it('returns 405 for non-POST methods with a valid token', async () => {
        const { deps, logs } = makeDeps();
        const result = await runCacEntitlementCheck(makeReq({ method: 'GET' }), TOKEN, deps);
        expect(result.status).to.equal(405);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(logs).to.deep.equal([]);
    });

    it('returns 400 when uid is missing', async () => {
        const { deps } = makeDeps();
        const result = await runCacEntitlementCheck(
            makeReq({ body: { tenantId: 'tenant-1' } }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(400);
        expect(Object.keys(result)).to.deep.equal(['status']);
    });

    it('returns 400 when uid is not a string', async () => {
        const { deps } = makeDeps();
        const result = await runCacEntitlementCheck(
            makeReq({ body: { uid: 42, tenantId: 'tenant-1' } }),
            TOKEN,
            deps,
        );
        expect(result.status).to.equal(400);
        expect(Object.keys(result)).to.deep.equal(['status']);
    });

    it('returns 400 for empty uid and non-object bodies', async () => {
        const { deps } = makeDeps();
        const bodies: unknown[] = [{ uid: '' }, null, [{ uid: 'alice' }], 'alice', 42];
        for (const body of bodies) {
            const result = await runCacEntitlementCheck(makeReq({ body }), TOKEN, deps);
            expect(result.status).to.equal(400);
            expect(Object.keys(result)).to.deep.equal(['status']);
        }
    });

    it('returns 400 for uid containing a slash, a backslash, or only whitespace', async () => {
        const badUids = ['a/b', 'a\\b', '   '];
        for (const uid of badUids) {
            let docsRead = false;
            const { deps, logs } = makeDeps({
                getEntitlementDocs: async () => {
                    docsRead = true;
                    return { override: { freeAccess: true } };
                },
            });
            const result = await runCacEntitlementCheck(makeReq({ body: { uid } }), TOKEN, deps);
            expect(result.status).to.equal(400);
            expect(Object.keys(result)).to.deep.equal(['status']);
            expect(docsRead).to.equal(false);
            expect(logs).to.deep.equal([]);
        }
    });

    it('returns 500 and logs fn, uid, and code once when reading docs fails', async () => {
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => {
                throw Object.assign(new Error('deadline exceeded'), { code: 'deadline-exceeded' });
            },
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(500);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(logs).to.deep.equal([
            { fn: 'cacEntitlementCheck', uid: 'alice', code: 'deadline-exceeded' },
        ]);
        expect(JSON.stringify(logs)).to.not.contain(TOKEN);
        expect(JSON.stringify(result)).to.not.contain(TOKEN);
    });

    it('logs code internal when the docs error has no code', async () => {
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => {
                throw new Error('boom');
            },
        });
        const result = await runCacEntitlementCheck(makeReq(), TOKEN, deps);
        expect(result.status).to.equal(500);
        expect(Object.keys(result)).to.deep.equal(['status']);
        expect(logs).to.deep.equal([{ fn: 'cacEntitlementCheck', uid: 'alice', code: 'internal' }]);
        expect(JSON.stringify(logs)).to.not.contain(TOKEN);
    });
});
