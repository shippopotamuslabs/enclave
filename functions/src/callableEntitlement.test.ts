import { expect } from 'chai';
import 'mocha';
import functionsTest from 'firebase-functions-test';
// NOTE: firebase-admin exposes `firestore` as a getter-only accessor on its
// namespace prototype, so `sinon.stub(admin, 'firestore')` silently fails to
// intercept (sloppy-mode assignment to a setter-less inherited property).
// Define an own data property on the shared module exports instead; every
// compiled caller resolves through this same object. `delete` restores the
// prototype getter.
// eslint-disable-next-line @typescript-eslint/no-var-requires
const adminLib = require('firebase-admin');

let firestoreStubbed = false;

function stubAdminFirestore(fake: () => unknown): void {
    Object.defineProperty(adminLib, 'firestore', {
        value: fake,
        configurable: true,
        writable: true,
        enumerable: true,
    });
    firestoreStubbed = true;
}
import {
    resetEntitlementFirestoreGetter,
    setEntitlementFirestoreGetter,
} from './entitlement/assertEntitled';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from './security/callableGuard';
import { backfillSyncFeedCallable } from './syncBackfillCallable';
import { rebuildProviderDailyRollups } from './telemetry/providerDailyRollup';

const testEnv = functionsTest();
const wrappedBackfill = testEnv.wrap(backfillSyncFeedCallable);
const wrappedRollup = testEnv.wrap(rebuildProviderDailyRollups);

const authed = (uid: string): unknown => ({ data: {}, auth: { uid } });

// ENC-638/ENC-714: the already-initialized backfill path reads the sync-feed
// meta document through two surfaces — the lease transaction's tx.get() and,
// on the short-circuit, drainDeferredSyncTriggersFromFirestore's
// firestore.doc(...).get() plus a deferred-docs collection query. Both reads
// must serve the same snapshot, so the meta document is defined once here
// and shared by both surfaces; the deferred queue is empty.
function fakeInitializedSyncFeedFirestore(nextSequence: number): unknown {
    const metaSnapshot = {
        exists: true,
        data: () => ({ feedInitialized: true, nextSequence }),
    };
    return {
        doc: (path: string) => ({
            path,
            get: async () => metaSnapshot,
        }),
        collection: () => ({
            orderBy: () => ({
                limit: () => ({
                    get: async () => ({ docs: [] }),
                }),
            }),
        }),
        runTransaction: async (fn: (tx: unknown) => Promise<unknown>) =>
            fn({
                get: async () => metaSnapshot,
                set: () => undefined,
            }),
    };
}

async function expectUnauthenticated(call: () => Promise<unknown>): Promise<void> {
    try {
        await call();
        expect.fail('Should have thrown');
    } catch (e: unknown) {
        const error = e as { code?: string };
        expect(error.code).to.equal('unauthenticated');
    }
}

async function expectSubscriptionRequired(call: () => Promise<unknown>): Promise<void> {
    try {
        await call();
        expect.fail('Should have thrown');
    } catch (e: unknown) {
        const error = e as { code?: string; message?: string };
        expect(error.code).to.equal('permission-denied');
        expect(error.message).to.equal('Enclave subscription required.');
    }
}

describe('callable entitlement boundary (wrap)', () => {
    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
    });

    afterEach(() => {
        resetEntitlementFirestoreGetter();
        resetCallableRateLimiterFactory();
        if (firestoreStubbed) {
            delete adminLib.firestore;
            firestoreStubbed = false;
        }
    });

    after(() => {
        testEnv.cleanup();
    });

    it('backfillSyncFeedCallable rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() => wrappedBackfill({ data: {} } as never));
    });

    it('rebuildProviderDailyRollups rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() => wrappedRollup({ data: {} } as never));
    });

    it('backfillSyncFeedCallable rejects authenticated callers without entitlement', async () => {
        setEntitlementFirestoreGetter(async () => undefined);
        await expectSubscriptionRequired(() => wrappedBackfill(authed('alice') as never));
    });

    it('backfillSyncFeedCallable proceeds for stripe-entitled callers', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        stubAdminFirestore(() => fakeInitializedSyncFeedFirestore(7));

        const result = await wrappedBackfill(authed('alice') as never);
        expect(result).to.deep.equal({
            status: 'already_initialized',
            eventsWritten: 0,
            nextSequence: 7,
        });
    });

    it('rebuildProviderDailyRollups rejects stripe-active callers without an override', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        await expectSubscriptionRequired(() =>
            wrappedRollup({
                data: {},
                auth: { uid: 'alice', token: { admin: true } },
            } as never),
        );
    });

    it('rebuildProviderDailyRollups rejects override-entitled callers without admin claim', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'override' ? { freeAccess: true } : undefined,
        );
        try {
            await wrappedRollup(authed('alice') as never);
            expect.fail('Should have thrown');
        } catch (e: unknown) {
            const error = e as { code?: string; message?: string };
            expect(error.code).to.equal('permission-denied');
            expect(error.message).to.equal('Admin privileges required.');
        }
    });

    it('rebuildProviderDailyRollups proceeds for admin + override-entitled callers', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'override' ? { freeAccess: true } : undefined,
        );
        const result = await wrappedRollup({
            data: {},
            auth: { uid: 'alice', token: { admin: true } },
        } as never);
        expect(result).to.deep.equal({ status: 'noop' });
    });
});
