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
import { initSharedChatUpload, uploadSharedChat } from './index';
import { backfillSyncFeedCallable } from './syncBackfillCallable';
import { rebuildProviderDailyRollups } from './telemetry/providerDailyRollup';

const testEnv = functionsTest();
const wrappedUpload = testEnv.wrap(uploadSharedChat);
const wrappedInit = testEnv.wrap(initSharedChatUpload);
const wrappedBackfill = testEnv.wrap(backfillSyncFeedCallable);
const wrappedRollup = testEnv.wrap(rebuildProviderDailyRollups);

const authed = (uid: string): unknown => ({ data: {}, auth: { uid } });

// ENC-345: uploadSharedChat now validates UUIDv4/base64 inputs and saves via
// createFirestoreSharedChatRepository's transaction (tx.get/tx.set/tx.create),
// so entitled-caller stubs must model runTransaction, not doc().set().
const VALID_SHARE_PAYLOAD = {
    encryptedPayload: Buffer.from('valid-ciphertext').toString('base64'),
    iv: Buffer.alloc(12, 9).toString('base64'),
};

function fakeTransactionalFirestore(
    created?: Array<{ collection: string; id: string }>,
): unknown {
    return {
        collection: (collection: string) => ({
            doc: (id: string) => ({ collection, id }),
        }),
        runTransaction: async (fn: (tx: unknown) => Promise<void>) => {
            const tx = {
                get: async () => ({ exists: false, data: () => undefined }),
                set: () => undefined,
                create: (ref: { collection: string; id: string }) => {
                    created?.push({ collection: ref.collection, id: ref.id });
                },
            };
            await fn(tx);
        },
    };
}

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

    it('uploadSharedChat rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() =>
            wrappedUpload({ data: { shareId: 's', encryptedPayload: 'p', iv: 'v' } } as never),
        );
    });

    it('initSharedChatUpload rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() => wrappedInit({ data: {} } as never));
    });

    it('initSharedChatUpload rejects authenticated callers without entitlement', async () => {
        setEntitlementFirestoreGetter(async () => undefined);
        await expectSubscriptionRequired(() => wrappedInit({ data: {}, auth: { uid: 'alice' } } as never));
    });

    it('initSharedChatUpload proceeds for entitled callers and creates a pending doc with a server UUIDv4', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'override' ? { freeAccess: true } : undefined,
        );
        const saved: Array<{ collection: string; id: string }> = [];
        stubAdminFirestore(() => fakeTransactionalFirestore(saved));

        const result = (await wrappedInit({ data: {}, auth: { uid: 'alice' } } as never)) as { shareId: string };
        expect(result.shareId).to.match(
            /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
        );
        expect(saved).to.deep.equal([{ collection: 'shared_chats', id: result.shareId }]);
    });

    it('backfillSyncFeedCallable rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() => wrappedBackfill({ data: {} } as never));
    });

    it('rebuildProviderDailyRollups rejects unauthenticated callers', async () => {
        await expectUnauthenticated(() => wrappedRollup({ data: {} } as never));
    });

    it('uploadSharedChat rejects authenticated callers without entitlement', async () => {
        setEntitlementFirestoreGetter(async () => undefined);
        await expectSubscriptionRequired(() =>
            wrappedUpload({
                data: { shareId: 's', encryptedPayload: 'p', iv: 'v' },
                auth: { uid: 'alice' },
            } as never),
        );
    });

    it('backfillSyncFeedCallable rejects authenticated callers without entitlement', async () => {
        setEntitlementFirestoreGetter(async () => undefined);
        await expectSubscriptionRequired(() => wrappedBackfill(authed('alice') as never));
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

    it('uploadSharedChat proceeds for stripe-entitled callers without touching entitlement writes', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'stripe' ? { active: true } : undefined,
        );
        const saved: Array<{ collection: string; id: string }> = [];
        stubAdminFirestore(() => fakeTransactionalFirestore(saved));

        const shareId = '550e8400-e29b-41d4-a716-446655440000';
        const result = (await wrappedUpload({
            data: { shareId, ...VALID_SHARE_PAYLOAD },
            auth: { uid: 'alice' },
        } as never)) as { shareId: string };
        expect(result.shareId).to.equal(shareId);
        expect(saved).to.deep.equal([{ collection: 'shared_chats', id: shareId }]);
    });

    it('uploadSharedChat proceeds for override-entitled callers', async () => {
        setEntitlementFirestoreGetter(async (_uid: string, docId: string) =>
            docId === 'override' ? { freeAccess: true } : undefined,
        );
        stubAdminFirestore(() => fakeTransactionalFirestore());

        const shareId = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
        const result = (await wrappedUpload({
            data: { shareId, ...VALID_SHARE_PAYLOAD },
            auth: { uid: 'alice' },
        } as never)) as { shareId: string };
        expect(result.shareId).to.equal(shareId);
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
