import {
    assertFails,
    assertSucceeds,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import { expect } from 'chai';
import { deleteDoc, doc, getDoc, setDoc, updateDoc } from 'firebase/firestore';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';
import { initializeFirestoreRulesEnvironment } from './rulesTestHelpers';

describe('per-user content DEK (security rules, ENC-1383)', () => {
    let rulesEnv: RulesTestEnvironment;

    const DEK_DOC = {
        contentWrappedDekB64: 'wrapped',
        contentDekCreatedAtMs: 1700000001000,
    };

    before(async () => {
        rulesEnv = await initializeFirestoreRulesEnvironment('enclave-content-dek-test');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            await setDoc(doc(ctx.firestore(), 'users/alice'), { displayName: 'Alice' });
            await setDoc(doc(ctx.firestore(), 'users/alice/contentDek/current'), DEK_DOC);
        });
    });

    after(async () => {
        await rulesEnv.cleanup();
    });

    it('owner cannot read own contentDek doc', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(ownerDb.doc('users/alice/contentDek/current').get());
    });

    it('owner cannot create contentDek docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            setDoc(doc(ownerDb, 'users/alice/contentDek/other'), DEK_DOC),
        );
    });

    it('owner cannot update contentDek docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            updateDoc(doc(ownerDb, 'users/alice/contentDek/current'), {
                contentWrappedDekB64: 'changed',
            }),
        );
    });

    it('owner cannot delete contentDek docs', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(deleteDoc(doc(ownerDb, 'users/alice/contentDek/current')));
    });

    it('non-owner cannot read or write contentDek docs', async () => {
        const nonOwnerDb = rulesEnv.authenticatedContext('bob').firestore();

        await assertFails(nonOwnerDb.doc('users/alice/contentDek/current').get());
        await assertFails(
            setDoc(doc(nonOwnerDb, 'users/alice/contentDek/other'), DEK_DOC),
        );
        await assertFails(deleteDoc(doc(nonOwnerDb, 'users/alice/contentDek/current')));
    });

    it('unauthenticated client cannot read contentDek docs', async () => {
        const unauthedDb = rulesEnv.unauthenticatedContext().firestore();

        await assertFails(unauthedDb.doc('users/alice/contentDek/current').get());
    });

    it('owner still reads the users/{uid} doc', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        const snap = await assertSucceeds(getDoc(doc(ownerDb, 'users/alice')));
        expect(snap.get('displayName')).to.equal('Alice');
    });

    it('owner still writes the users/{uid} doc', async () => {
        const ownerDb = rulesEnv.authenticatedContext('alice').firestore();

        await assertSucceeds(
            updateDoc(doc(ownerDb, 'users/alice'), { displayName: 'Alice A' }),
        );
    });

    it('server-only (Admin SDK equivalent) path reads and writes contentDek', async () => {
        await rulesEnv.withSecurityRulesDisabled(async (ctx) => {
            const db = ctx.firestore();
            const snap = await getDoc(doc(db, 'users/alice/contentDek/current'));
            expect(snap.get('contentWrappedDekB64')).to.equal('wrapped');
            await setDoc(doc(db, 'users/alice/contentDek/current'), {
                ...DEK_DOC,
                contentWrappedDekB64: 'rewrapped',
            });
            const after = await getDoc(doc(db, 'users/alice/contentDek/current'));
            expect(after.get('contentWrappedDekB64')).to.equal('rewrapped');
        });
    });

    it('contentDek keeps its server-only rules block', async () => {
        const rulesSource = fs.readFileSync(
            path.resolve(__dirname, '..', '..', 'firestore.rules'),
            'utf8',
        );

        expect(rulesSource).to.match(
            /match \/contentDek\/\{docId\} \{\s*allow read, write: if false;/,
        );
    });
});
