import { expect } from 'chai';
import {
    assertFails,
    assertSucceeds,
    initializeTestEnvironment,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import { doc, setDoc } from 'firebase/firestore';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';
import { BACKFILL_COLLECTION_ORDER, SYNC_FEED_ALLOWLIST } from './syncEventFeed';

// ENC-954: per-user isolation sweep over the whole synced surface.
//
// ALLOWLISTED_SYNC_COLLECTIONS is the coverage registry for this file. It
// enumerates every synced entity collection from four sources that must
// agree (asserted by the coverage suite below, which fails loudly naming
// any drifted collection):
//   1. firestore.rules isAllowlistedEntityCollection (23 names).
//   2. Kotlin FirestoreSyncDependencyGraph GRAPH keys (23 names).
//   3. Kotlin FirestoreSyncCollectionOrder.reconciliationOrder (22 names;
//      search_tool_settings is synced via SearchToolSettingsSyncHandler and
//      the dependency graph but is not in the reconciliation/backfill order).
//   4. syncEventFeed.ts BACKFILL_COLLECTION_ORDER (22) and
//      SYNC_FEED_ALLOWLIST (22), same search_tool_settings exception.
// Adding a synced collection anywhere above without adding it here (and
// here exercising cross-user denial) breaks the coverage suite.
const ALLOWLISTED_SYNC_COLLECTIONS: readonly string[] = [
    'chats',
    'messages',
    'chat_summaries',
    'memories',
    'vision_analysis',
    'message_files',
    'web_search_sources',
    'search_tool_settings',
    'message_transcript_segments',
    'message_inference_telemetry',
    'documents',
    'api_credentials',
    'api_keys',
    'api_model_configs',
    'local_models',
    'utility_models',
    'local_model_configs',
    'default_models',
    'tts_providers',
    'live_voice_providers',
    'media_providers',
    'studio_albums',
    'studio_gallery',
];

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

function sorted(values: Iterable<string>): string[] {
    return [...values].sort();
}

function difference(a: Iterable<string>, b: ReadonlySet<string>): string[] {
    return [...a].filter((value) => !b.has(value));
}

function parseRulesAllowlist(rulesSource: string): string[] {
    const fnMatch = rulesSource.match(
        /function isAllowlistedEntityCollection\(collection\)\s*\{([\s\S]*?)\n {4}\}/,
    );
    expect(fnMatch, 'isAllowlistedEntityCollection not found in firestore.rules').to.not.equal(null);
    return Array.from(fnMatch![1].matchAll(/collection == '([^']+)'/g)).map((m) => m[1]);
}

function parseKotlinReconciliationOrder(kotlinSource: string): string[] {
    const listMatch = kotlinSource.match(/listOf\(([\s\S]*?)\)/);
    expect(listMatch, 'Could not find listOf(...) in FirestoreSyncCollectionOrder.kt').to.not.equal(null);
    return Array.from(listMatch![1].matchAll(/"([^"]+)"/g)).map((m) => m[1]);
}

function parseDependencyGraphCollections(kotlinSource: string): string[] {
    const graphStart = kotlinSource.indexOf('val GRAPH');
    const graphEnd = kotlinSource.indexOf('fun collectionPaths()', graphStart);
    expect(graphStart, 'GRAPH map not found in FirestoreSyncDependencyGraph.kt').to.be.greaterThan(-1);
    expect(graphEnd, 'collectionPaths() not found after GRAPH in FirestoreSyncDependencyGraph.kt').to.be.greaterThan(graphStart);
    const graphBlock = kotlinSource.slice(graphStart, graphEnd);
    return Array.from(graphBlock.matchAll(/"([^"]+)"\s+to\s+/g)).map((m) => m[1]);
}

// Coverage completeness (ENC-954): every synced collection named by any
// source must have cross-user isolation cases in this file. The emulator
// loops below iterate ALLOWLISTED_SYNC_COLLECTIONS, so equality between
// that registry and each parsed source is the guarantee; a new synced
// collection in Kotlin, the Functions backfill, or firestore.rules fails
// here until it is added to the registry and exercised.
describe('sync collection coverage registry (ENC-954)', () => {
    const repoRoot = path.resolve(__dirname, '..', '..');
    const firestoreDir = path.join(
        repoRoot,
        'core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/firestore',
    );

    it('registry has no duplicates and matches firestore.rules isAllowlistedEntityCollection', () => {
        expect(new Set(ALLOWLISTED_SYNC_COLLECTIONS).size).to.equal(ALLOWLISTED_SYNC_COLLECTIONS.length);
        const rulesAllowlist = parseRulesAllowlist(
            fs.readFileSync(path.join(repoRoot, 'firestore.rules'), 'utf8'),
        );
        expect(
            sorted(ALLOWLISTED_SYNC_COLLECTIONS),
            'ALLOWLISTED_SYNC_COLLECTIONS drifted from firestore.rules isAllowlistedEntityCollection; ' +
                'add isolation coverage for the new collection (or remove it from the rules allowlist)',
        ).to.deep.equal(sorted(rulesAllowlist));
    });

    it('registry matches Kotlin FirestoreSyncDependencyGraph GRAPH keys', () => {
        const graphCollections = parseDependencyGraphCollections(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncDependencyGraph.kt'), 'utf8'),
        );
        expect(
            sorted(ALLOWLISTED_SYNC_COLLECTIONS),
            'ALLOWLISTED_SYNC_COLLECTIONS drifted from FirestoreSyncDependencyGraph.kt GRAPH keys; ' +
                'add isolation coverage for the new synced collection',
        ).to.deep.equal(sorted(graphCollections));
    });

    it('every Kotlin reconciliationOrder collection is covered (search_tool_settings is the one pinned exception)', () => {
        const kotlinOrder = parseKotlinReconciliationOrder(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncCollectionOrder.kt'), 'utf8'),
        );
        const registry = new Set(ALLOWLISTED_SYNC_COLLECTIONS);
        expect(
            difference(kotlinOrder, registry),
            'FirestoreSyncCollectionOrder.reconciliationOrder contains collections missing from ALLOWLISTED_SYNC_COLLECTIONS; add isolation coverage',
        ).to.deep.equal([]);
        // search_tool_settings syncs via its handler + dependency graph but
        // is deliberately absent from the reconciliation/backfill order.
        // If that changes, this pin must be revisited consciously.
        expect(difference(ALLOWLISTED_SYNC_COLLECTIONS, new Set(kotlinOrder))).to.deep.equal([
            'search_tool_settings',
        ]);
    });

    it('Functions backfill order and sync-feed allowlist stay within the covered registry', () => {
        const registry = new Set(ALLOWLISTED_SYNC_COLLECTIONS);
        const kotlinOrder = parseKotlinReconciliationOrder(
            fs.readFileSync(path.join(firestoreDir, 'FirestoreSyncCollectionOrder.kt'), 'utf8'),
        );
        expect(sorted(BACKFILL_COLLECTION_ORDER)).to.deep.equal(sorted(kotlinOrder));
        expect(difference(SYNC_FEED_ALLOWLIST, registry)).to.deep.equal([]);
        expect(difference(ALLOWLISTED_SYNC_COLLECTIONS, new Set(SYNC_FEED_ALLOWLIST))).to.deep.equal([
            'search_tool_settings',
        ]);
    });
});

// `alice` and `bob` both hold active stripe entitlements, so every
// cross-user denial below isolates ownership, never entitlement state.
// `carol` has no entitlement docs unless a test seeds them.
describe('per-user isolation sweep (security rules)', function () {
    this.timeout(120000);
    let rulesEnv: RulesTestEnvironment;

    before(async () => {
        const repoRoot = path.resolve(__dirname, '..', '..');
        const firebaseJson = JSON.parse(fs.readFileSync(path.join(repoRoot, 'firebase.json'), 'utf8')) as {
            firestore?: { rules?: string };
        };
        expect(firebaseJson.firestore?.rules).to.equal('firestore.rules');
        if (!firebaseJson.firestore?.rules) {
            throw new Error('firebase.json missing firestore.rules path');
        }
        rulesEnv = await initializeTestEnvironment({
            projectId: 'enclave-user-isolation-test',
            firestore: {
                rules: fs.readFileSync(path.join(repoRoot, firebaseJson.firestore.rules), 'utf8'),
            },
        });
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

    it('non-owner is denied on the users/{uid} document and every server-owned subcollection', async () => {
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
