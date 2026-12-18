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
import {
    createFirestoreSharedChatRepository,
    handleInitSharedChatUpload,
    handleUploadSharedChat,
} from './sharedChatUpload';

const PROJECT_ID = process.env.GCLOUD_PROJECT ?? 'enclave-497101';
const SHARE_ID_1 = '550e8400-e29b-41d4-a716-446655440000';
const SHARE_ID_2 = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
const VALID_PAYLOAD = Buffer.from('victim-ciphertext').toString('base64');
const VALID_IV = Buffer.alloc(12, 9).toString('base64');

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
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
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
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
            });
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                status: 'pending',
                encryptedPayload: '',
                iv: '',
            });
        });

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const attackerDb = rulesEnv.authenticatedContext('attacker').firestore();

        const snap = await assertSucceeds(unauthDb.doc(`shared_chats/${SHARE_ID_1}`).get());
        expect(snap.exists).to.equal(true);
        expect(snap.data()?.encryptedPayload).to.equal(VALID_PAYLOAD);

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
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                expiresAt: now - 60_000,
            });
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                status: 'ready',
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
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
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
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

    it('adversarial: non-owner create-over existing shareId fails in Firestore transaction and preserves doc byte-for-byte', async () => {
        const adminDb = adminApp.firestore();
        const repository = createFirestoreSharedChatRepository(adminDb);

        await handleInitSharedChatUpload('victim-uid', repository, {
            generateShareId: () => SHARE_ID_1,
            nowMs: 1_700_000_000_000,
        });
        await handleUploadSharedChat(
            {
                shareId: SHARE_ID_1,
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                mediaPaths: [`shared_chat_media/${SHARE_ID_1}/m1`],
            },
            'victim-uid',
            repository,
            { nowMs: 1_700_000_001_000 },
        );

        const beforeDoc = (
            await adminDb.collection('shared_chats').doc(SHARE_ID_1).get()
        ).data();

        let caughtCode: string | undefined;
        try {
            await handleUploadSharedChat(
                {
                    shareId: SHARE_ID_1,
                    encryptedPayload: Buffer.from('attacker-overwrite').toString('base64'),
                    iv: VALID_IV,
                    mediaPaths: [],
                },
                'attacker-uid',
                repository,
                { nowMs: 1_700_000_010_000 },
            );
            expect.fail('Expected overwrite to fail');
        } catch (err: unknown) {
            caughtCode = (err as { code?: string }).code;
        }
        expect(caughtCode).to.equal('permission-denied');

        const afterDoc = (
            await adminDb.collection('shared_chats').doc(SHARE_ID_1).get()
        ).data();
        expect(afterDoc).to.deep.equal(beforeDoc);
    });

    it('adversarial (ENC-348): denies unauthenticated, pre-doc, non-owner, wrong-MIME, 0-byte, and post-ready Storage writes; allows owner upload for pending share', async () => {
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
                encryptedPayload: '',
                iv: '',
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

        // 4. Legitimate owner upload with application/octet-stream to pending share -> SUCCEEDS
        await assertSucceeds(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m1`, payload, octetMeta),
        );

        // 5. Public single-object read succeeds, but listing prefix fails
        await assertSucceeds(
            unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}/m1`).getDownloadURL(),
        );
        await assertFails(unauthStorage.ref(`shared_chat_media/${SHARE_ID_1}`).listAll());

        // 6. Once share transitions to 'ready', even owner cannot overwrite/append media
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).update({
                status: 'ready',
            });
        });
        await assertFails(
            putBlob(ownerStorage, `shared_chat_media/${SHARE_ID_1}/m2`, payload, octetMeta),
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
                encryptedPayload: '',
                iv: '',
            });
            // Legacy pre-ENC-348 share: no status field at all.
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_2).set({
                id: SHARE_ID_2,
                ownerId: 'victim',
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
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
        expect(legacySnap.data()?.encryptedPayload).to.equal(VALID_PAYLOAD);
    });
});
