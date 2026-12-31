import { expect } from 'chai';
import {
    assertFails,
    assertSucceeds,
    initializeTestEnvironment,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import * as admin from 'firebase-admin';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';

const PROJECT_ID = process.env.GCLOUD_PROJECT ?? 'enclave-497101';
const SHARE_ID_1 = '550e8400-e29b-41d4-a716-446655440000';
const SHARE_ID_2 = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
const VALID_PAYLOAD = Buffer.from('victim-ciphertext').toString('base64');

describe('shared_chats & shared_chat_media security rules (ENC-345 + ENC-348)', () => {
    let rulesEnv: RulesTestEnvironment;
    let adminApp: admin.app.App;

    before(async () => {
        const repoRoot = path.resolve(__dirname, '..', '..');
        const firestoreRules = fs.readFileSync(path.join(repoRoot, 'firestore.rules'), 'utf8');
        const storageRules = fs.readFileSync(path.join(repoRoot, 'storage.rules'), 'utf8');
        rulesEnv = await initializeTestEnvironment({
            projectId: PROJECT_ID,
            firestore: { rules: firestoreRules },
            storage: { rules: storageRules },
        });
        adminApp = admin.initializeApp({ projectId: PROJECT_ID }, 'shared-chat-rules-admin');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
        await rulesEnv.clearStorage();
    });

    after(async () => {
        await adminApp.delete();
        await rulesEnv.cleanup();
    });

    it('adversarial: unauthenticated and signed-in list/query enumeration of shared_chats fail', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'victim',
                status: 'ready',
                payloadEnvelope: VALID_PAYLOAD,
            });
        });

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const attackerDb = rulesEnv.authenticatedContext('attacker').firestore();

        await assertFails(unauthDb.collection('shared_chats').get());
        await assertFails(unauthDb.collection('shared_chats').limit(1).get());
        await assertFails(
            unauthDb.collection('shared_chats').where('ownerId', '==', 'victim').get(),
        );
        await assertFails(attackerDb.collection('shared_chats').get());
    });

    it('denies client writes to shared_chats and hides pending docs while allowing get on ready docs', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'victim',
                status: 'ready',
                payloadEnvelope: VALID_PAYLOAD,
            });
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                status: 'pending',
                payloadEnvelope: '',
            });
        });

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const attackerDb = rulesEnv.authenticatedContext('attacker').firestore();

        const snap = await assertSucceeds(unauthDb.doc(`shared_chats/${SHARE_ID_1}`).get());
        expect(snap.exists).to.equal(true);
        expect(snap.data()?.payloadEnvelope).to.equal(VALID_PAYLOAD);

        await assertFails(unauthDb.doc(`shared_chats/${SHARE_ID_2}`).get());
        await assertFails(
            unauthDb.doc(`shared_chats/${SHARE_ID_2}`).set({ ownerId: 'unauth' }),
        );
        await assertFails(
            attackerDb.doc(`shared_chats/${SHARE_ID_1}`).set({ ownerId: 'attacker' }),
        );
        await assertFails(
            attackerDb.doc(`shared_chats/${SHARE_ID_1}`).update({ ownerId: 'attacker' }),
        );
        await assertFails(attackerDb.doc(`shared_chats/${SHARE_ID_1}`).delete());
    });

    it('ENC-1042: expired shares are denied by the rules themselves, unexpired stay readable', async () => {
        const now = Date.now();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'victim',
                status: 'ready',
                payloadEnvelope: VALID_PAYLOAD,
                expiresAt: now - 60_000,
            });
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                status: 'ready',
                payloadEnvelope: VALID_PAYLOAD,
                expiresAt: now + 60_000,
            });
            const payload = new Uint8Array([1, 2, 3, 4]);
            await ctx
                .storage()
                .ref(`shared_chat_media/${SHARE_ID_1}/m1`)
                .put(payload, { contentType: 'application/octet-stream' });
            await ctx
                .storage()
                .ref(`shared_chat_media/${SHARE_ID_2}/m1`)
                .put(payload, { contentType: 'application/octet-stream' });
        });

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const unauthStorage = rulesEnv.unauthenticatedContext().storage();

        // Firestore doc: expired denied even though the hourly cleanup has
        // not deleted it yet; unexpired still readable.
        await assertFails(unauthDb.doc(`shared_chats/${SHARE_ID_1}`).get());
        const snap = await assertSucceeds(unauthDb.doc(`shared_chats/${SHARE_ID_2}`).get());
        expect(snap.exists).to.equal(true);

        // Storage media follows the same expiry through the cross-check.
        await assertFails(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}/m1`).getDownloadURL(),
        );
        await assertSucceeds(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_2}/m1`).getDownloadURL(),
        );
    });

    it('ENC-1042: media with no share doc (or a deleted doc) is denied in Storage, unexpired stays readable', async () => {
        const now = Date.now();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            const payload = new Uint8Array([1, 2, 3, 4]);
            // Media blob with NO shared_chats doc at all (orphaned blob).
            await ctx
                .storage()
                .ref(`shared_chat_media/${SHARE_ID_1}/m1`)
                .put(payload, { contentType: 'application/octet-stream' });
            // Unexpired share whose media must stay readable.
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                status: 'ready',
                payloadEnvelope: VALID_PAYLOAD,
                expiresAt: now + 60_000,
            });
            await ctx
                .storage()
                .ref(`shared_chat_media/${SHARE_ID_2}/m1`)
                .put(payload, { contentType: 'application/octet-stream' });
        });

        const unauthStorage = rulesEnv.unauthenticatedContext().storage();

        // Fail closed: no doc -> no media read.
        await assertFails(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}/m1`).getDownloadURL(),
        );
        await assertSucceeds(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_2}/m1`).getDownloadURL(),
        );

        // Doc deleted after the blob was written -> media read denied too.
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).delete();
        });
        await assertFails(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_2}/m1`).getDownloadURL(),
        );
    });

    it('adversarial (ENC-348, ENC-1390): denies all client writes under shared_chat_media/ (unauthenticated, pre-doc, non-owner, entitled owner, wrong-MIME, 0-byte, and post-ready); public get on seeded media still succeeds', async () => {
        const unauthStorage = rulesEnv.unauthenticatedContext().storage();
        const attackerStorage = rulesEnv.authenticatedContext('attacker').storage();
        const ownerStorage = rulesEnv.authenticatedContext('victim').storage();
        const payload = new Uint8Array([1, 2, 3, 4]);
        const octetMeta = { contentType: 'application/octet-stream' };
        const putBlob = (
            st: ReturnType<ReturnType<RulesTestEnvironment['authenticatedContext']>['storage']>,
            objectPath: string,
            bytes: Uint8Array,
            metadata: { contentType: string },
        ) => Promise.resolve(st.ref(objectPath).put(bytes, metadata));

        // 1. Pre-document write (no shared_chats doc exists yet) -> DENIED
        await assertFails(
            putBlob(unauthStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );
        await assertFails(
            putBlob(attackerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );

        // Create pending share owned by 'victim'. GitHub storage.rules are
        // entitlement-gated (ENC-239), so seed override entitlement docs for
        // both test users (same pattern as storageEntitlement.rules.test.ts):
        // both are entitled, so the non-owner denial below isolates ownership.
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().doc('users/victim/entitlement/override').set({ freeAccess: true });
            await ctx.firestore().doc('users/attacker/entitlement/override').set({ freeAccess: true });
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'victim',
                status: 'pending',
                payloadEnvelope: '',
            });
        });

        // 2. Non-owner write to victim's pending share -> DENIED
        await assertFails(
            putBlob(attackerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );

        // 3. Owner write with wrong contentType or empty payload -> DENIED
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, {
                contentType: 'text/html',
            }),
        );
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, {
                contentType: 'image/jpeg',
            }),
        );
        await assertFails(
            putBlob(
                ownerStorage,
                `shared_chat_media/${SHARE_ID_1}/m1`,
                new Uint8Array(0),
                octetMeta,
            ),
        );

        // 4. ENC-1390: even the entitled owner cannot create under
        // shared_chat_media/ now, although a pending share doc exists and
        // matches owner/status. Media is written server-side only.
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );
        await assertFails(
            putBlob(unauthStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );

        // 5. Authenticated update is also denied: seed the blob server-side
        // (rules disabled), then an entitled-owner put to the same path fails.
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx
                .storage()
                .ref(`shared_chat_media/${SHARE_ID_1}/m1`)
                .put(payload, octetMeta);
        });
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );

        // 6. Public single-object read of the server-seeded blob succeeds,
        // but listing the prefix still fails.
        await assertSucceeds(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}/m1`).getDownloadURL(),
        );
        await assertFails(unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}`).listAll());

        // 7. Once share transitions to 'ready', owner still cannot write media.
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).update({
                status: 'ready',
            });
        });
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m2`, payload, octetMeta),
        );
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );
    });

    it('adversarial (ENC-348): unentitled owner cannot upload to own pending share; legacy doc without status stays readable', async () => {
        const noentStorage = rulesEnv.authenticatedContext('noent-owner').storage();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            // Pending share owned by a user with NO entitlement docs.
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'noent-owner',
                status: 'pending',
                payloadEnvelope: '',
            });
            // Legacy pre-ENC-348 share: no status field at all.
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                payloadEnvelope: VALID_PAYLOAD,
            });
        });

        await assertFails(
            Promise.resolve(
                noentStorage
                    .ref(`shared_chat_media/${SHARE_ID_1}/m1`)
                    .put(new Uint8Array([1, 2, 3]), { contentType: 'application/octet-stream' }),
            ),
        );

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const legacySnap = await assertSucceeds(unauthDb.doc(`shared_chats/${SHARE_ID_2}`).get());
        expect(legacySnap.exists).to.equal(true);
        expect(legacySnap.data()?.payloadEnvelope).to.equal(VALID_PAYLOAD);
    });
});
