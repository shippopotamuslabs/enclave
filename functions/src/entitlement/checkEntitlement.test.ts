import { expect } from 'chai';
import 'mocha';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from '../security/callableGuard';
import {
    CheckEntitlementDeps,
    CheckEntitlementFailureLog,
    runCheckEntitlement,
} from './checkEntitlement';

describe('checkEntitlement', () => {
    const NOW_MS = 1_700_000_000_000;

    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
    });

    afterEach(() => {
        resetCallableRateLimiterFactory();
    });

    function makeDeps(
        overrides: Partial<CheckEntitlementDeps> = {},
    ): { deps: CheckEntitlementDeps; logs: CheckEntitlementFailureLog[] } {
        const logs: CheckEntitlementFailureLog[] = [];
        return {
            logs,
            deps: {
                getEntitlementDocs: async () => ({}),
                nowMs: () => NOW_MS,
                logFailure: (entry) => logs.push(entry),
                ...overrides,
            },
        };
    }

    it('rejects unauthenticated callers', async () => {
        const { deps } = makeDeps();
        try {
            await runCheckEntitlement({ data: {} } as never, deps);
            expect.fail('Should have thrown');
        } catch (error: unknown) {
            expect((error as { code?: string }).code).to.equal('unauthenticated');
        }
    });

    it('returns override freeAccess verdict over inactive or missing stripe doc', async () => {
        const { deps } = makeDeps({
            getEntitlementDocs: async (uid) => {
                expect(uid).to.equal('alice');
                return { stripe: { active: false }, override: { freeAccess: true } };
            },
        });
        const result = await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, deps);
        expect(result).to.deep.equal({
            entitled: true,
            expiryTimeMillis: null,
            planKey: 'freeAccess',
            source: 'override',
            checkedAtMillis: NOW_MS,
        });
    });

    it('treats absent stripe and override docs as loaded-and-inactive', async () => {
        const { deps } = makeDeps({
            getEntitlementDocs: async () => ({ stripe: undefined, override: undefined }),
        });
        const result = await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, deps);
        expect(result).to.deep.equal({
            entitled: false,
            expiryTimeMillis: null,
            planKey: null,
            source: 'none',
            checkedAtMillis: NOW_MS,
        });
    });

    it('returns active stripe verdict with future expiry and planKey', async () => {
        const expiry = NOW_MS + 60_000;
        const { deps } = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: { active: true, expiryTimeMillis: expiry, planKey: 'standard' },
            }),
        });
        const result = await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, deps);
        expect(result).to.deep.equal({
            entitled: true,
            expiryTimeMillis: expiry,
            planKey: 'standard',
            source: 'stripe',
            checkedAtMillis: NOW_MS,
        });
    });

    it('denies expired or non-finite stripe expiry', async () => {
        const expired = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: { active: true, expiryTimeMillis: NOW_MS - 1 },
            }),
        });
        expect(
            (await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, expired.deps))
                .entitled,
        ).to.equal(false);

        const infinite = makeDeps({
            getEntitlementDocs: async () => ({
                stripe: { active: true, expiryTimeMillis: Number.POSITIVE_INFINITY },
            }),
        });
        expect(
            (await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, infinite.deps))
                .entitled,
        ).to.equal(false);
    });

    it('logs function name, uid, and error code when reading entitlement docs fails', async () => {
        const { deps, logs } = makeDeps({
            getEntitlementDocs: async () => {
                throw Object.assign(new Error('deadline exceeded'), { code: 'deadline-exceeded' });
            },
        });
        try {
            await runCheckEntitlement({ data: {}, auth: { uid: 'alice' } } as never, deps);
            expect.fail('Should have thrown');
        } catch (error: unknown) {
            const err = error as { code?: string; message?: string };
            expect(err.code).to.equal('internal');
            expect(err.message).to.equal('Unable to check entitlement.');
        }
        expect(logs).to.deep.equal([
            { fn: 'checkEntitlement', uid: 'alice', code: 'deadline-exceeded' },
        ]);
    });
});
