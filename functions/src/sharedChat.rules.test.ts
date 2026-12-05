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
    handleUploadSharedChat,
} from './sharedChatUpload';

const PROJECT_ID = 'pocket-crew-shared-chat-rules-test';
const SHARE_ID_1 = '550e8400-e29b-41d4-a716-446655440000';
const SHARE_ID_2 = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
const VALID_PAYLOAD = Buffer.from('victim-ciphertext').toString('base64');
const VALID_IV = Buffer.alloc(12, 9).toString('base64');

describe('shared_chats security rules & atomic overwrite protection (ENC-345)', () => {
    let rulesEnv: RulesTestEnvironment;
    let adminApp: admin.app.App;

    before(async () => {
        const repoRoot = path.resolve(__dirname, '..', '..');
        const rules = fs.readFileSync(path.join(repoRoot, 'firestore.rules'), 'utf8');
        rulesEnv = await initializeTestEnvironment({
            projectId: PROJECT_ID,
            firestore: { rules },
        });
        adminApp = admin.initializeApp({ projectId: PROJECT_ID }, 'shared-chat-rules-admin');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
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

    it('denies all direct client writes to shared_chats while allowing single-doc get by exact shareId', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await ctx.firestore().collection('shared_chats').doc(SHARE_ID_1).set({
                id: SHARE_ID_1,
                ownerId: 'victim',
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
            });
        });

        const unauthDb = rulesEnv.unauthenticatedContext().firestore();
        const attackerDb = rulesEnv.authenticatedContext('attacker').firestore();

        const snap = await assertSucceeds(unauthDb.doc(`shared_chats/${SHARE_ID_1}`).get());
        expect(snap.exists).to.equal(true);
        expect(snap.data()?.encryptedPayload).to.equal(VALID_PAYLOAD);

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

    it('adversarial: non-owner create-over existing shareId fails in Firestore transaction and preserves doc byte-for-byte', async () => {
        const adminDb = adminApp.firestore();
        const repository = createFirestoreSharedChatRepository(adminDb);

        await handleUploadSharedChat(
            {
                shareId: SHARE_ID_1,
                encryptedPayload: VALID_PAYLOAD,
                iv: VALID_IV,
                mediaPaths: [`shared_chat_media/${SHARE_ID_1}/m1`],
            },
            'victim-uid',
            repository,
            { nowMs: 1_700_000_000_000 },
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
        expect(caughtCode).to.equal('already-exists');

        const afterDoc = (
            await adminDb.collection('shared_chats').doc(SHARE_ID_1).get()
        ).data();
        expect(afterDoc).to.deep.equal(beforeDoc);
    });
});
