import { expect } from 'chai';
import 'mocha';
import * as functions from 'firebase-functions/v1';
import {
    DeleteUserAccountDeps,
    deleteUserAccount,
    handleDeleteUserAccount,
    InferenceKeyProvisioningInFlightError,
    revokeInferenceKeyForDeletion,
} from './deleteUserAccount';
import {
    handleEnsureInferenceKey,
    InMemoryKeyProvisioningRepository,
    KeyProvisioningDeps,
} from './inference/keyProvisioning';
import { FakeManagementClient, FakeSecretStore } from './inference/inferenceTestFakes';

const NOW_MS = Date.UTC(2026, 11, 18, 12, 0, 0);

function baseDeps(overrides: Partial<DeleteUserAccountDeps> = {}): DeleteUserAccountDeps {
    return {
        listOwnedShareIds: async () => [],
        deleteStoragePrefix: async () => undefined,
        deleteShareDoc: async () => undefined,
        revokeInferenceKey: async () => 'not-provisioned',
        markAccountDeleted: async () => undefined,
        deleteStripeCustomerMappings: async () => undefined,
        recursiveDeleteUserDoc: async () => undefined,
        deleteRateLimitDocs: async () => undefined,
        deleteAuthUser: async () => undefined,
        ...overrides,
    };
}

describe('deleteUserAccount (ENC-350)', () => {
    it('rejects unauthenticated callable invocations', async () => {
        const handler = (
            deleteUserAccount as unknown as {
                run: (data: unknown, context: Record<string, unknown>) => Promise<unknown>;
            }
        ).run;

        let caught: unknown;
        try {
            await handler({}, {});
        } catch (error) {
            caught = error;
        }

        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('unauthenticated');
    });

    it('deletes owned shared chats, revokes the inference key, tombstones the account, deletes stripe mappings and the user subtree, auth user, then rate limits', async () => {
        const calls: string[] = [];
        const deps: DeleteUserAccountDeps = {
            listOwnedShareIds: async (uid) => {
                calls.push(`listOwnedShareIds:${uid}`);
                return ['share-1', 'share-2'];
            },
            deleteStoragePrefix: async (prefix) => {
                calls.push(`deleteStoragePrefix:${prefix}`);
            },
            deleteShareDoc: async (shareId) => {
                calls.push(`deleteShareDoc:${shareId}`);
            },
            revokeInferenceKey: async (uid) => {
                calls.push(`revokeInferenceKey:${uid}`);
                return 'revoked';
            },
            markAccountDeleted: async (uid) => {
                calls.push(`markAccountDeleted:${uid}`);
            },
            deleteStripeCustomerMappings: async (uid) => {
                calls.push(`deleteStripeCustomerMappings:${uid}`);
            },
            recursiveDeleteUserDoc: async (uid) => {
                calls.push(`recursiveDeleteUserDoc:${uid}`);
            },
            deleteRateLimitDocs: async (uid) => {
                calls.push(`deleteRateLimitDocs:${uid}`);
            },
            deleteAuthUser: async (uid) => {
                calls.push(`deleteAuthUser:${uid}`);
            },
        };

        const result = await handleDeleteUserAccount('uid-123', deps);

        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 2,
            inferenceKeyCleanup: 'revoked',
        });
        expect(calls).to.deep.equal([
            'listOwnedShareIds:uid-123',
            'deleteStoragePrefix:shared_chat_media/share-1/',
            'deleteShareDoc:share-1',
            'deleteStoragePrefix:shared_chat_media/share-2/',
            'deleteShareDoc:share-2',
            // Revoke must precede the recursive delete: the metadata doc it
            // reads for the key hash lives under users/{uid}. The tombstone
            // and mapping deletion also precede it so webhook writes for
            // this uid are dropped from that point on.
            'revokeInferenceKey:uid-123',
            'markAccountDeleted:uid-123',
            'deleteStripeCustomerMappings:uid-123',
            'deleteStoragePrefix:users/uid-123/',
            'recursiveDeleteUserDoc:uid-123',
            'deleteAuthUser:uid-123',
            'deleteRateLimitDocs:uid-123',
        ]);
    });

    it('treats auth/user-not-found as idempotent success on retries', async () => {
        const deps = baseDeps({
            deleteAuthUser: async () => {
                const err = new Error('User record not found') as Error & { code: string };
                err.code = 'auth/user-not-found';
                throw err;
            },
        });

        const result = await handleDeleteUserAccount('uid-gone', deps);
        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 0,
            inferenceKeyCleanup: 'not-provisioned',
        });
    });

    it('propagates unexpected auth deletion errors without wiping rate-limit buckets', async () => {
        let rateLimitDeleted = false;
        const deps = baseDeps({
            deleteRateLimitDocs: async () => {
                rateLimitDeleted = true;
            },
            deleteAuthUser: async () => {
                throw new Error('internal auth failure');
            },
        });

        let caught: unknown;
        try {
            await handleDeleteUserAccount('uid-fail', deps);
        } catch (error) {
            caught = error;
        }

        expect((caught as Error).message).to.equal('internal auth failure');
        expect(rateLimitDeleted).to.equal(false);
    });
});

describe('deleteUserAccount inference key cleanup (ENC-1043)', () => {
    function makeProvisioning(): {
        provisioning: KeyProvisioningDeps;
        management: FakeManagementClient;
        secretStore: FakeSecretStore;
        repo: InMemoryKeyProvisioningRepository;
        revokeVia: (uid: string) => Promise<'revoked' | 'not-provisioned'>;
    } {
        const management = new FakeManagementClient();
        const secretStore = new FakeSecretStore();
        const repo = new InMemoryKeyProvisioningRepository();
        const provisioning: KeyProvisioningDeps = {
            management,
            secretStore,
            repo,
            getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
            nowMs: () => NOW_MS,
            newClaimToken: () => 'claim-token',
        };
        return {
            provisioning,
            management,
            secretStore,
            repo,
            revokeVia: (uid) => revokeInferenceKeyForDeletion(uid, provisioning),
        };
    }

    it('revokes the provisioned key upstream and deletes its per-user secret', async () => {
        const { provisioning, management, secretStore, revokeVia } = makeProvisioning();
        // Seed through the real provisioning handler, not by hand.
        await handleEnsureInferenceKey('uid-key', provisioning);
        const hash = [...management.infos.keys()][0];
        expect(await secretStore.get('uid-key', hash)).to.not.equal(undefined);
        management.log.length = 0;

        const result = await handleDeleteUserAccount(
            'uid-key',
            baseDeps({ revokeInferenceKey: revokeVia }),
        );

        expect(result.inferenceKeyCleanup).to.equal('revoked');
        // Upstream key disabled then deleted, addressed by the stored hash.
        expect(management.patches).to.deep.equal([{ hash, patch: { disabled: true } }]);
        expect(management.infos.has(hash)).to.equal(false);
        expect(management.log).to.deep.equal([
            `update:${hash}:limit=undefined:disabled=true`,
            `delete:${hash}`,
        ]);
        // Per-user secret is gone.
        expect(await secretStore.get('uid-key', hash)).to.equal(undefined);
        expect(await secretStore.listUserKeySecrets()).to.deep.equal([]);
    });

    it('is a clean no-op for a user who never provisioned a key', async () => {
        const { management, secretStore, revokeVia } = makeProvisioning();
        let authDeleted = false;
        const deps = baseDeps({
            revokeInferenceKey: revokeVia,
            deleteAuthUser: async () => {
                authDeleted = true;
            },
        });

        const result = await handleDeleteUserAccount('uid-nokey', deps);

        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 0,
            inferenceKeyCleanup: 'not-provisioned',
        });
        expect(authDeleted).to.equal(true);
        expect(management.log).to.deep.equal([]);
        expect(management.patches).to.deep.equal([]);
        expect(await secretStore.listUserKeySecrets()).to.deep.equal([]);
    });

    it('completes account deletion when revocation fails, leaving the orphan for the reconciler', async () => {
        const { provisioning, management, secretStore, revokeVia } = makeProvisioning();
        await handleEnsureInferenceKey('uid-key', provisioning);
        const hash = [...management.infos.keys()][0];
        // Disable step fails with a non-404 error: the revoke handler
        // surfaces it instead of proceeding.
        management.updateKeyError = new Error('upstream unavailable');

        const calls: string[] = [];
        const deps = baseDeps({
            revokeInferenceKey: revokeVia,
            recursiveDeleteUserDoc: async (uid) => {
                calls.push(`recursiveDeleteUserDoc:${uid}`);
            },
            deleteAuthUser: async (uid) => {
                calls.push(`deleteAuthUser:${uid}`);
            },
            deleteRateLimitDocs: async (uid) => {
                calls.push(`deleteRateLimitDocs:${uid}`);
            },
        });

        const result = await handleDeleteUserAccount('uid-key', deps);

        // Deletion is not blocked by the revoke failure...
        expect(result).to.deep.equal({
            deleted: true,
            deletedShareCount: 0,
            inferenceKeyCleanup: 'failed',
        });
        expect(calls).to.deep.equal([
            'recursiveDeleteUserDoc:uid-key',
            'deleteAuthUser:uid-key',
            'deleteRateLimitDocs:uid-key',
        ]);
        // ...and the orphan is left in the exact shape the daily reconciler
        // reaps: upstream key still present, per-user secret still present,
        // no surviving metadata doc pointing at it as active.
        expect(management.infos.has(hash)).to.equal(true);
        expect(await secretStore.get('uid-key', hash)).to.not.equal(undefined);
    });

    it('aborts the deletion retryably when provisioning is in flight instead of a false not-provisioned', async () => {
        const { management, secretStore, repo, revokeVia } = makeProvisioning();
        // A key minted + stored under a live claim, not yet finalized: the
        // metadata reads 'provisioning', not 'active'.
        await repo.claim('uid-prov', 'claim-token', NOW_MS);
        const minted = await management.createKey({ name: 'enclave-uid-prov', limitUsd: 50 });
        await secretStore.put('uid-prov', minted.hash, minted.rawKey);

        let recursiveDeleted = false;
        let authDeleted = false;
        const deps = baseDeps({
            revokeInferenceKey: revokeVia,
            recursiveDeleteUserDoc: async () => {
                recursiveDeleted = true;
            },
            deleteAuthUser: async () => {
                authDeleted = true;
            },
        });

        let caught: unknown;
        try {
            await handleDeleteUserAccount('uid-prov', deps);
        } catch (error) {
            caught = error;
        }

        // The deletion aborts before the recursive delete / auth deletion,
        // so the caller can retry once the claim settles...
        expect(caught).to.be.instanceOf(InferenceKeyProvisioningInFlightError);
        expect(recursiveDeleted).to.equal(false);
        expect(authDeleted).to.equal(false);
        // ...and nothing was touched: the minted key and its secret stay
        // for the in-flight provisioning to finalize against.
        expect(management.infos.has(minted.hash)).to.equal(true);
        expect(management.patches).to.deep.equal([]);
        expect(await secretStore.get('uid-prov', minted.hash)).to.not.equal(undefined);
    });
});
