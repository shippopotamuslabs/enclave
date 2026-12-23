import {
    assertFails,
    assertSucceeds,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import 'mocha';
import { initializeFirestoreRulesEnvironment } from './rulesTestHelpers';

describe('entitlement docs (security rules)', () => {
    let rulesEnv: RulesTestEnvironment;

    before(async () => {
        rulesEnv = await initializeFirestoreRulesEnvironment('enclave-entitlement-test');
    });

    beforeEach(async () => {
        await rulesEnv.clearFirestore();
    });

    after(async () => {
        await rulesEnv.cleanup();
    });

    it('owner can read own stripe and override entitlement docs', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();

        await assertSucceeds(ownerFirestore.doc('users/alice/entitlement/stripe').get());
        await assertSucceeds(ownerFirestore.doc('users/alice/entitlement/override').get());
    });

    it('owner cannot write entitlement docs', async () => {
        const ownerFirestore = rulesEnv.authenticatedContext('alice').firestore();

        await assertFails(
            ownerFirestore.doc('users/alice/entitlement/stripe').set({
                active: true,
                stripeCustomerId: 'cus_123',
                stripeSubscriptionId: 'sub_123',
                updatedAt: 1700000001000,
            }),
        );
        await assertFails(
            ownerFirestore.doc('users/alice/entitlement/override').set({
                freeAccess: true,
            }),
        );
    });

    it('non-owner cannot read entitlement docs', async () => {
        const nonOwnerFirestore = rulesEnv.authenticatedContext('bob').firestore();

        await assertFails(nonOwnerFirestore.doc('users/alice/entitlement/stripe').get());
        await assertFails(nonOwnerFirestore.doc('users/alice/entitlement/override').get());
    });

    it('unauthenticated client cannot read entitlement docs', async () => {
        const unauthedFirestore = rulesEnv.unauthenticatedContext().firestore();

        await assertFails(unauthedFirestore.doc('users/alice/entitlement/stripe').get());
    });
});
