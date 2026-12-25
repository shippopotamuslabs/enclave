import {
    assertFails,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import { expect } from 'chai';
import { deleteDoc, doc, setDoc, updateDoc } from 'firebase/firestore';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';
import { initializeFirestoreRulesEnvironment } from './rulesTestHelpers';
import { parseRulesAllowlist } from './syncCollectionRegistry';

describe('byok vault credentials (security rules)', () => {
    let rulesEnv: RulesTestEnvironment;

    const CREDENTIAL = {
        provider: 'openai',
        label: 'Test key',
        wrappedDekB64: 'wrapped',
        nonceB64: 'nonce',
        ciphertextB64: 'ciphertext',
        createdAtMs: 1700000001000,
    };

    before(async () => {
        rulesEnv = await initializeFirestoreRulesEnvironment('enclave-byok-credentials-test');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await setDoc(doc(ctx.firestore(), 'users/alice/byokCredentials/cred-1'), CREDENTIAL);
        });
    });

    after(async () => {
        await rulesEnv.cleanup();
    });

    it('owner cannot read own byokCredentials docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(ownerDb.doc('users/alice/byokCredentials/cred-1').get());
    });

    it('owner cannot create byokCredentials docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            setDoc(doc(ownerDb, 'users/alice/byokCredentials/cred-2'), CREDENTIAL),
        );
    });

    it('owner cannot update byokCredentials docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            updateDoc(doc(ownerDb, 'users/alice/byokCredentials/cred-1'), { label: 'Changed' }),
        );
    });

    it('owner cannot delete byokCredentials docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(deleteDoc(doc(ownerDb, 'users/alice/byokCredentials/cred-1')));
    });

    it('non-owner cannot read or write byokCredentials docs', async () => {
        const nonOwnerDb = rulesEnv.authenticatedContext('bob').firestore();

        await assertFails(nonOwnerDb.doc('users/alice/byokCredentials/cred-1').get());
        await assertFails(
            setDoc(doc(nonOwnerDb, 'users/alice/byokCredentials/cred-2'), CREDENTIAL),
        );
        await assertFails(deleteDoc(doc(nonOwnerDb, 'users/alice/byokCredentials/cred-1')));
    });

    it('unauthenticated client cannot read byokCredentials docs', async () => {
        const unauthedDb = rulesEnv.unauthenticatedContext().firestore();

        await assertFails(unauthedDb.doc('users/alice/byokCredentials/cred-1').get());
    });

    it('byokCredentials stays out of the sync allowlist and keeps its server-only block', async () => {
        const rulesSource = fs.readFileSync(
            path.resolve(__dirname, '..', '..', 'firestore.rules'),
            'utf8',
        );

        expect(parseRulesAllowlist(rulesSource)).to.not.include('byokCredentials');
        expect(rulesSource).to.match(
            /match \/byokCredentials\/\{docId\} \{\s*allow read, write: if false;/,
        );
    });
});
