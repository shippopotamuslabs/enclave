import { expect } from 'chai';
import 'mocha';
import * as functions from 'firebase-functions/v1';
import {
    DeleteUserAccountDeps,
    deleteUserAccount,
    handleDeleteUserAccount,
} from './deleteUserAccount';
import {
    handleRevokeInferenceKey,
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
        recursiveDeleteUserDoc: async () => undefined,
        deleteStripeCustomerMappings: async () => undefined,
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

    it('deletes owned shared chats, revokes the inference key, deletes the user subtree, stripe mappings, auth user, then rate limits', async () => {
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
            recursiveDeleteUserDoc: async (uid) => {
                calls.push(`recursiveDeleteUserDoc:${uid}`);
            },
            deleteStripeCustomerMappings: async (uid) => {
                calls.push(`deleteStripeCustomerMappings:${uid}`);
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
            // reads for the key hash lives under users/{uid}.
            'revokeInferenceKey:uid-123',
            'deleteStoragePrefix:users/uid-123/',
            'recursiveDeleteUserDoc:uid-123',
            'deleteStripeCustomerMappings:uid-123',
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
    async function provisionedKeyDeps(): Promise<{
        provisioning: KeyProvisioningDeps;
        management: FakeManagementClient;
        secretStore: FakeSecretStore;
        repo: InMemoryKeyProvisioningRepository;
    }> {
        const management = new FakeManagementClient();
        const secretStore = new FakeSecretStore();
        const repo = new InMemoryKeyProvisioningRepository();
        const provisioning: KeyProvisioningDeps = {
            management,
            secretStore,
            repo,
            getEntitlementDocs: async () => ({}),
            nowMs: () => NOW_MS,
            newClaimToken: () => 'claim-token',
        };
        // Seed an active provisioned key the same way provisioning finalizes:
        // claim, store the secret, finalize the metadata with the hash.
        const minted = await management.createKey({ name: 'enclave-uid-key', limitUsd: 5 });
        await secretStore.put('uid-key', minted.hash, minted.rawKey);
        await repo.claim('uid-key', 'claim-token', NOW_MS);
        await repo.finalize('uid-key', 'claim-token', {
            keyHash: minted.hash,
            limitUsd: 5,
            nowMs: NOW_MS,
        });
        return { provisioning, management, secretStore, repo };
    }

    it('revokes the provisioned key upstream and deletes its per-user secret', async () => {
        const { provisioning, management, secretStore } = await provisionedKeyDeps();
        const hash = [...management.infos.keys()][0];
        expect(await secretStore.get('uid-key', hash)).to.not.equal(undefined);

        const deps = baseDeps({
            revokeInferenceKey: async (uid) => {
                const result = await handleRevokeInferenceKey(uid, provisioning);
                return result.status;
            },
        });

        const result = await handleDeleteUserAccount('uid-key', deps);

        expect(result.inferenceKeyCleanup).to.equal('revoked');
        // Upstream key disabled then deleted, addressed by the stored hash.
        expect(management.patches).to.deep.equal([{ hash, patch: { disabled: true } }]);
        expect(management.infos.has(hash)).to.equal(false);
        expect(management.log).to.include(`delete:${hash}`);
        // Per-user secret is gone.
        expect(await secretStore.get('uid-key', hash)).to.equal(undefined);
        expect(await secretStore.listUserKeySecrets()).to.deep.equal([]);
    });

    it('is a clean no-op for a user who never provisioned a key', async () => {
        const management = new FakeManagementClient();
        const secretStore = new FakeSecretStore();
        const provisioning: KeyProvisioningDeps = {
            management,
            secretStore,
            repo: new InMemoryKeyProvisioningRepository(),
            getEntitlementDocs: async () => ({}),
            nowMs: () => NOW_MS,
            newClaimToken: () => 'claim-token',
        };
        let authDeleted = false;
        const deps = baseDeps({
            revokeInferenceKey: async (uid) => {
                const result = await handleRevokeInferenceKey(uid, provisioning);
                return result.status;
            },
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
        const { provisioning, management, secretStore } = await provisionedKeyDeps();
        const hash = [...management.infos.keys()][0];
        // Disable step fails with a non-404 error: handleRevokeInferenceKey
        // surfaces it instead of proceeding.
        management.updateKeyError = new Error('upstream unavailable');

        const calls: string[] = [];
        const deps = baseDeps({
            revokeInferenceKey: async (uid) => {
                const result = await handleRevokeInferenceKey(uid, provisioning);
                return result.status;
            },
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
});
