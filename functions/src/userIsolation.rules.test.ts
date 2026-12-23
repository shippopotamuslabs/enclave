import { expect } from 'chai';
import {
    assertFails,
    assertSucceeds,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import { doc, setDoc } from 'firebase/firestore';
import 'mocha';
import { initializeFirestoreRulesEnvironment } from './rulesTestHelpers';
import { ALLOWLISTED_SYNC_COLLECTIONS } from './syncCollectionRegistry';

// ENC-954: per-user isolation sweep over the whole synced surface. The
// loops below iterate ALLOWLISTED_SYNC_COLLECTIONS, derived at module load
// from firestore.rules in syncCollectionRegistry.ts; completeness against
// the Kotlin sync surface and the Functions sync lists is asserted without
// an emulator by syncCollectionCoverage.test.ts (plain `npm test` suite).

const VALID_META = {
    _sync_device_id: 'device-a',
    _sync_client_mutation_id: 'mutation-a',
    _sync_written_at: 1700000001000,
};

const ACTIVE_STRIPE = {
    active: true,
    stripeCustomerId: 'cus_iso',
    stripeSubscriptionId: 'sub_iso',
    expiryTimeMillis: 9999999999999,
    updatedAt: 1700000000000,
};

// `alice` and `bob` both hold active stripe entitlements, so every
// cross-user denial below isolates ownership, never entitlement state.
// `carol` has no entitlement docs unless a test seeds them.
describe('per-user isolation sweep (security rules)', function () {
    this.timeout(120000);
    let rulesEnv: RulesTestEnvironment;

    before(async () => {
        rulesEnv = await initializeFirestoreRulesEnvironment('enclave-user-isolation-test');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            const db = ctx.firestore();
            await setDoc(doc(db, 'users/alice/entitlement/stripe'), ACTIVE_STRIPE);
            await setDoc(doc(db, 'users/bob/entitlement/stripe'), ACTIVE_STRIPE);
            await setDoc(doc(db, 'users/alice'), { displayName: 'alice' });
            for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
                await setDoc(doc(db, `users/alice/${collection}/doc-1`), { name: 'seed', ...VALID_META });
            }
            await setDoc(doc(db, 'users/alice/sync_events/00000000000000000001'), { sequence: 1 });
            await setDoc(doc(db, 'users/alice/sync_meta/state'), { value: 1 });
            await setDoc(doc(db, 'users/alice/sync_processed_events/proc-1'), { done: true });
            await setDoc(doc(db, 'users/alice/not_allowlisted/doc-1'), { value: true });
            await setDoc(doc(db, 'stripe_customers/cus_alice'), { uid: 'alice' });
        });
    });

    after(async () => {
        await rulesEnv.cleanup();
    });

    it('entitled non-owner is denied get/list/create/update/delete on EVERY allowlisted collection', async () => {
        const db = rulesEnv.authenticatedContext('bob').firestore();
        for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
            const docPath = `users/alice/${collection}/doc-1`;
            await assertFails(db.doc(docPath).get());
            await assertFails(db.collection(`users/alice/${collection}`).get());
            await assertFails(db.doc(docPath).set({ name: 'bob', ...VALID_META }));
            // CREATE on a fresh doc: the set() above lands on the update clause.
            await assertFails(db.doc(`users/alice/${collection}/doc-bob`).set({ name: 'bob', ...VALID_META }));
            await assertFails(db.doc(docPath).update({ name: 'bob' }));
            await assertFails(db.doc(docPath).delete());
        }
    });

    it('entitled owner can get/list/create/update/delete on EVERY allowlisted collection', async () => {
        const db = rulesEnv.authenticatedContext('alice').firestore();
        for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
            await assertSucceeds(db.doc(`users/alice/${collection}/doc-1`).get());
            await assertSucceeds(db.collection(`users/alice/${collection}`).get());
            await assertSucceeds(db.doc(`users/alice/${collection}/doc-2`).set({ name: 'x', ...VALID_META }));
            await assertSucceeds(db.doc(`users/alice/${collection}/doc-1`).update({ name: 'changed' }));
            await assertSucceeds(db.doc(`users/alice/${collection}/doc-2`).delete());
        }
    });

    it('non-entitled owner keeps the delete purge carve-out on EVERY allowlisted collection, but not read/write', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            const db = ctx.firestore();
            for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
                await setDoc(doc(db, `users/carol/${collection}/doc-1`), { name: 'seed', ...VALID_META });
            }
        });
        const db = rulesEnv.authenticatedContext('carol').firestore();
        for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
            await assertFails(db.doc(`users/carol/${collection}/doc-1`).get());
            await assertFails(db.doc(`users/carol/${collection}/doc-2`).set({ name: 'x', ...VALID_META }));
            await assertSucceeds(db.doc(`users/carol/${collection}/doc-1`).delete());
        }
    });

    it('non-owner is denied on the users/{uid} document and every server-owned sync/entitlement subcollection', async () => {
        const db = rulesEnv.authenticatedContext('bob').firestore();
        // users/{uid} profile document.
        await assertFails(db.doc('users/alice').get());
        await assertFails(db.doc('users/alice').set({ displayName: 'bob' }));
        await assertFails(db.doc('users/alice').update({ displayName: 'bob' }));
        await assertFails(db.doc('users/alice').delete());
        // Server-owned sync feed: no cross-user read, no client write at all.
        await assertFails(db.doc('users/alice/sync_events/00000000000000000001').get());
        await assertFails(db.doc('users/alice/sync_meta/state').get());
        await assertFails(db.doc('users/alice/sync_processed_events/proc-1').get());
        await assertFails(db.doc('users/alice/sync_processed_events/proc-1').set({ done: false }));
        await assertFails(db.doc('users/alice/sync_processed_events/proc-1').delete());
        // Entitlement docs and the Stripe customer mapping.
        await assertFails(db.doc('users/alice/entitlement/stripe').get());
        await assertFails(db.doc('users/alice/entitlement/override').get());
        await assertFails(db.doc('stripe_customers/cus_alice').get());
        await assertFails(db.doc('stripe_customers/cus_alice').set({ uid: 'bob' }));
        await assertFails(db.doc('stripe_customers/cus_alice').delete());
    });

    it('owner lifecycle on the users/{uid} document succeeds', async () => {
        const db = rulesEnv.authenticatedContext('alice').firestore();
        await assertSucceeds(db.doc('users/alice').get());
        await assertSucceeds(db.doc('users/alice').update({ displayName: 'Alice A' }));
        await assertSucceeds(db.doc('users/alice').delete());
    });

    it('client cannot self-grant entitlement by any write path, and a forged attempt grants nothing', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await setDoc(doc(ctx.firestore(), 'users/carol/entitlement/stripe'), {
                active: false,
                expiryTimeMillis: 1,
            });
        });
        const carol = rulesEnv.authenticatedContext('carol').firestore();
        // Direct document forgeries: override, a fresh stripe mirror, an
        // update flipping a seeded inactive stripe doc, deletes, and the
        // stripe_customers mapping.
        await assertFails(carol.doc('users/carol/entitlement/override').set({ freeAccess: true }));
        await assertFails(
            carol.doc('users/carol/entitlement/stripe').set({ active: true, expiryTimeMillis: 9999999999999 }),
        );
        await assertFails(carol.doc('users/carol/entitlement/stripe').update({ active: true }));
        await assertFails(carol.doc('users/carol/entitlement/stripe').delete());
        await assertFails(carol.doc('users/carol/entitlement/override').delete());
        await assertFails(carol.doc('stripe_customers/cus_carol').set({ uid: 'carol' }));
        // Even an entitled owner cannot rewrite their own entitlement docs.
        const alice = rulesEnv.authenticatedContext('alice').firestore();
        await assertFails(alice.doc('users/alice/entitlement/override').set({ freeAccess: true }));
        await assertFails(alice.doc('users/alice/entitlement/stripe').update({ active: true }));
        await assertFails(alice.doc('users/alice/entitlement/stripe').delete());
        // Writing lookalike fields onto the owner-writable users/{uid} doc
        // succeeds as a profile write but grants no sync access: the rules
        // read only users/{uid}/entitlement/{override,stripe}.
        await assertSucceeds(carol.doc('users/carol').set({ freeAccess: true, active: true }));
        await assertFails(carol.doc('users/carol/chats/chat-1').set({ name: 'x', ...VALID_META }));
        await assertFails(carol.doc('users/carol/chats/chat-1').get());
    });

    it('non-allowlisted subcollections are denied to owner and non-owner alike', async () => {
        const alice = rulesEnv.authenticatedContext('alice').firestore();
        await assertFails(alice.doc('users/alice/not_allowlisted/doc-1').get());
        await assertFails(alice.collection('users/alice/not_allowlisted').get());
        await assertFails(alice.doc('users/alice/not_allowlisted/doc-1').update({ value: false }));
        await assertFails(alice.doc('users/alice/not_allowlisted/doc-1').delete());
        const bob = rulesEnv.authenticatedContext('bob').firestore();
        await assertFails(bob.doc('users/alice/not_allowlisted/doc-1').get());
        await assertFails(bob.doc('users/alice/not_allowlisted/doc-2').set({ value: true }));
    });

    it('unknown top-level collections and paths deeper than the rules matches are denied', async () => {
        const alice = rulesEnv.authenticatedContext('alice').firestore();
        await assertFails(alice.doc('widgets/w1').get());
        await assertFails(alice.doc('widgets/w1').set({ x: 1 }));
        await assertFails(alice.collection('users').get());
        await assertFails(alice.doc('users/alice/chats/chat-1/extra/deep').get());
        await assertFails(alice.doc('users/alice/chats/chat-1/extra/deep').set({ x: 1 }));
    });

    it('unauthenticated client is denied on every allowlisted collection and every other top-level path', async () => {
        const db = rulesEnv.unauthenticatedContext().firestore();
        for (const collection of ALLOWLISTED_SYNC_COLLECTIONS) {
            await assertFails(db.doc(`users/alice/${collection}/doc-1`).get());
            await assertFails(db.doc(`users/alice/${collection}/doc-9`).set({ name: 'x', ...VALID_META }));
            await assertFails(db.collection(`users/alice/${collection}`).get());
        }
        await assertFails(db.doc('users/alice').get());
        await assertFails(db.doc('users/alice').set({ displayName: 'anon' }));
        await assertFails(db.collection('users').get());
        await assertFails(db.doc('users/alice/entitlement/stripe').get());
        await assertFails(db.doc('users/alice/entitlement/override').set({ freeAccess: true }));
        await assertFails(db.doc('users/alice/sync_events/00000000000000000001').get());
        await assertFails(db.doc('users/alice/sync_events/00000000000000000002').set({ sequence: 2 }));
        await assertFails(db.doc('users/alice/sync_meta/state').get());
        await assertFails(db.doc('users/alice/sync_processed_events/proc-1').get());
        await assertFails(db.doc('users/alice/sync_processed_events/proc-1').set({ done: true }));
        await assertFails(db.doc('users/alice/not_allowlisted/doc-1').get());
        await assertFails(db.doc('stripe_customers/cus_alice').get());
        await assertFails(db.doc('stripe_customers/cus_x').set({ uid: 'anon' }));
        await assertFails(db.doc('widgets/w1').get());
        await assertFails(db.doc('widgets/w1').set({ x: 1 }));
        await assertFails(db.collection('shared_chats').get());
    });

    // The one deliberate unauthenticated exception in firestore.rules:
    // single-document get by exact shareId on a non-pending, unexpired
    // shared_chats doc (the public share page). Pinned here so the sweep
    // above has no silent hole; full matrix lives in sharedChat.rules.test.ts.
    it('unauthenticated shared_chats exception is get-by-id only, for ready unexpired shares', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            const db = ctx.firestore();
            await setDoc(doc(db, 'shared_chats/share-ready'), {
                ownerId: 'alice',
                status: 'ready',
                encryptedPayload: 'payload',
                expiresAt: Date.now() + 60000,
            });
            await setDoc(doc(db, 'shared_chats/share-pending'), {
                ownerId: 'alice',
                status: 'pending',
                encryptedPayload: '',
            });
        });
        const db = rulesEnv.unauthenticatedContext().firestore();
        const snap = await assertSucceeds(db.doc('shared_chats/share-ready').get());
        expect(snap.exists).to.equal(true);
        await assertFails(db.doc('shared_chats/share-pending').get());
        await assertFails(db.doc('shared_chats/share-ready').set({ ownerId: 'anon' }));
        await assertFails(db.doc('shared_chats/share-ready').delete());
    });
});
