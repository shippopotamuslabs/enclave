import { expect } from 'chai';
import {
    assertFails,
    assertSucceeds,
    initializeTestEnvironment,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import * as fs from 'fs';
import 'mocha';
import * as path from 'path';

describe('usage ledger docs (security rules)', () => {
    let rulesEnv: RulesTestEnvironment;

    before(async () => {
        const repoRoot = path.resolve(__dirname, '..', '..');
        const firebaseJson = JSON.parse(fs.readFileSync(path.join(repoRoot, 'firebase.json'), 'utf8')) as {
            firestore?: { rules?: string };
        };
        const rulesPath = firebaseJson.firestore?.rules;
        expect(rulesPath).to.equal('firestore.rules');
        if (!rulesPath) {
            throw new Error('firebase.json missing firestore.rules path');
        }
        rulesEnv = await initializeTestEnvironment({
            projectId: 'enclave-usage-ledger-test',
            firestore: {
                rules: fs.readFileSync(path.join(repoRoot, rulesPath), 'utf8'),
            },
        });
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
    });

    after(async () => {
        await rulesEnv.cleanup();
    });

    it('owner can read own usage summary doc', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();

        await assertSucceeds(ownerFirestore.doc('users/alice/usage/m_2026-12').get());
    });

    it('other user cannot read usage summary', async () => {
        const nonOwnerFirestore = rulesEnv.authenticatedContext('bob').firestore();

        await assertFails(nonOwnerFirestore.doc('users/alice/usage/m_2026-12').get());
    });

    it('unauthenticated client cannot read usage summary', async () => {
        const unauthedFirestore = rulesEnv.unauthenticatedContext().firestore();

        await assertFails(unauthedFirestore.doc('users/alice/usage/m_2026-12').get());
    });

    it('owner cannot write usage summary', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            ownerFirestore.doc('users/alice/usage/m_2026-12').set({
                allowanceMicroUsd: 999999999,
                settledTokensMicroUsd: 0,
                settledComputeMicroUsd: 0,
                reservedTokensMicroUsd: 0,
                reservedComputeMicroUsd: 0,
                periodStartMillis: 1700000000000,
                periodEndMillis: 1700000000000,
                updatedAt: 1700000000000,
            }),
        );
    });

    it('owner cannot read or write holds', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();
        const holdPath = 'users/alice/usage/m_2026-12/holds/res-1';

        await assertFails(ownerFirestore.doc(holdPath).get());
        await assertFails(
            ownerFirestore.doc(holdPath).set({
                kind: 'tokens',
                reservedMicroUsd: 100,
                createdAtMillis: 1700000000000,
                expiresAtMillis: 1700001200000,
            }),
        );
    });

    it('owner cannot read or write ledger entries', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();
        const entryPath = 'users/alice/usage/m_2026-12/ledger/res-1';

        await assertFails(ownerFirestore.doc(entryPath).get());
        await assertFails(
            ownerFirestore.doc(entryPath).set({
                kind: 'tokens',
                costMicroUsd: 100,
                reservedMicroUsd: 100,
                status: 'completed',
                createdAtMillis: 1700000000000,
                reservationId: 'res-1',
            }),
        );
    });

    it('non-owner and unauthenticated clients cannot access holds or ledger', async () => {
        const nonOwnerFirestore = rulesEnv.authenticatedContext('bob').firestore();
        const unauthedFirestore = rulesEnv.unauthenticatedContext().firestore();

        await assertFails(
            nonOwnerFirestore.doc('users/alice/usage/m_2026-12/holds/res-1').get(),
        );
        await assertFails(
            unauthedFirestore.doc('users/alice/usage/m_2026-12/ledger/res-1').get(),
        );
    });
});
