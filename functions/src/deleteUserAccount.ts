import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { createFirestoreBillingRepository } from './billing/billing';
import {
    handleRevokeInferenceKey,
    KeyProvisioningDeps,
} from './inference/keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
} from './inference/keyProvisioningRuntime';
import {
    CALLABLE_RATE_LIMITS_COLLECTION,
    DELETE_ACCOUNT_RATE_LIMIT,
    requireGuardedCaller,
} from './security/callableGuard';

const SHARED_MEDIA_PREFIX = 'shared_chat_media/';
const RATE_LIMIT_COLLECTIONS = [
    'share_rate_limits',
    'telemetry_rate_limits',
    CALLABLE_RATE_LIMITS_COLLECTION,
] as const;

export type InferenceKeyCleanupOutcome = 'revoked' | 'not-provisioned' | 'failed';

export interface DeleteUserAccountDeps {
    listOwnedShareIds(uid: string): Promise<string[]>;
    deleteStoragePrefix(prefix: string): Promise<void>;
    deleteShareDoc(shareId: string): Promise<void>;
    revokeInferenceKey(uid: string): Promise<'revoked' | 'not-provisioned'>;
    markAccountDeleted(uid: string): Promise<void>;
    deleteStripeCustomerMappings(uid: string): Promise<void>;
    recursiveDeleteUserDoc(uid: string): Promise<void>;
    deleteRateLimitDocs(uid: string): Promise<void>;
    deleteAuthUser(uid: string): Promise<void>;
}

export interface DeleteUserAccountResult {
    deleted: boolean;
    deletedShareCount: number;
    inferenceKeyCleanup: InferenceKeyCleanupOutcome;
}

function isAuthUserNotFoundError(error: unknown): boolean {
    if (!error || typeof error !== 'object') return false;
    return (error as { code?: unknown }).code === 'auth/user-not-found';
}

/**
 * ENC-1043 deletion adapter over the provisioner-side revoke handler.
 * A 'provisioning' metadata doc means a key may already be minted and
 * stored but not yet finalized; reporting that as 'not-provisioned' would
 * orphan it silently, so it surfaces as a failure instead — the deletion
 * handler logs it, completes the account deletion, and the daily
 * reconciler reaps the orphaned key/secret.
 */
export async function revokeInferenceKeyForDeletion(
    uid: string,
    deps: Pick<KeyProvisioningDeps, 'management' | 'secretStore' | 'repo' | 'nowMs'>,
): Promise<'revoked' | 'not-provisioned'> {
    const metadata = await deps.repo.get(uid);
    if (metadata?.status === 'provisioning') {
        throw new Error('Inference key provisioning is in flight for this account.');
    }
    const result = await handleRevokeInferenceKey(uid, deps);
    return result.status;
}

export async function handleDeleteUserAccount(
    uid: string,
    deps: DeleteUserAccountDeps,
): Promise<DeleteUserAccountResult> {
    const shareIds = await deps.listOwnedShareIds(uid);
    for (const shareId of shareIds) {
        await deps.deleteStoragePrefix(`${SHARED_MEDIA_PREFIX}${shareId}/`);
        await deps.deleteShareDoc(shareId);
    }

    // ENC-1043: revoke the caller's OpenRouter key and delete its per-user
    // secret inline, BEFORE the recursive delete below removes the
    // users/{uid}/inferenceKey/openrouter metadata doc the revoke path reads
    // to find the key hash. Best-effort with loud logging: a revoke failure
    // must not block account deletion (the account must stay deletable), and
    // it must not silently orphan either — the failure is logged at error
    // level with the caught error, surfaced in the result, and the daily
    // reconcileOpenRouterKeys sweep remains the backstop that reaps the
    // orphaned key/secret past its grace age.
    let inferenceKeyCleanup: InferenceKeyCleanupOutcome = 'not-provisioned';
    try {
        inferenceKeyCleanup = await deps.revokeInferenceKey(uid);
    } catch (error) {
        inferenceKeyCleanup = 'failed';
        logger.error(
            'account deletion: inference key revocation failed; orphan left for the reconciler',
            { uid, error: error instanceof Error ? error.message : String(error) },
        );
    }

    // Tombstone the account and delete its Stripe customer mappings BEFORE
    // the recursive delete: the mappings are keyed by customer id, so the
    // recursive delete cannot reach them, and the tombstone makes the
    // Stripe webhook drop entitlement writes for this uid instead of
    // recreating a partial users/{uid} doc for a deleted account. Both run
    // before auth deletion so a failure leaves the deletion retryable,
    // like the other Firestore steps.
    await deps.markAccountDeleted(uid);
    await deps.deleteStripeCustomerMappings(uid);

    await deps.deleteStoragePrefix(`users/${uid}/`);
    await deps.recursiveDeleteUserDoc(uid);

    try {
        await deps.deleteAuthUser(uid);
    } catch (error) {
        if (!isAuthUserNotFoundError(error)) {
            throw error;
        }
    }

    // Delete rate-limit documents only after auth deletion succeeds so failed auth
    // deletion attempts do not wipe the DELETE_ACCOUNT_RATE_LIMIT bucket before retries.
    await deps.deleteRateLimitDocs(uid);

    return {
        deleted: true,
        deletedShareCount: shareIds.length,
        inferenceKeyCleanup,
    };
}

export const deleteUserAccount = functions
    .runWith({ secrets: [openRouterManagementKey] })
    .https.onCall(async (_data, context) => {
        const uid = await requireGuardedCaller(context, {
            unauthenticatedMessage: 'User must be logged in to delete their account.',
            rateLimitPolicy: DELETE_ACCOUNT_RATE_LIMIT,
        });

        const firestore = admin.firestore();
        const bucket = admin.storage().bucket();
        const billingRepo = createFirestoreBillingRepository(firestore);

        return handleDeleteUserAccount(uid, {
            listOwnedShareIds: async (ownerId) => {
                const snap = await firestore
                    .collection('shared_chats')
                    .where('ownerId', '==', ownerId)
                    .get();
                return snap.docs.map((doc) => doc.id);
            },
            deleteStoragePrefix: async (prefix) => {
                await bucket.deleteFiles({ prefix });
            },
            deleteShareDoc: async (shareId) => {
                await firestore.collection('shared_chats').doc(shareId).delete();
            },
            revokeInferenceKey: async (ownerId) => {
                // Reuse the provisioner-side revoke handler (ENC-980) via
                // the shared deps factory rather than duplicating key-store
                // logic: it disables + deletes the upstream key and deletes
                // the per-user secret. Users who never provisioned a key
                // get a clean 'not-provisioned' no-op.
                return revokeInferenceKeyForDeletion(
                    ownerId,
                    createDefaultKeyProvisioningDeps(firestore),
                );
            },
            markAccountDeleted: async (ownerId) => {
                await billingRepo.markAccountDeleted(ownerId, Date.now());
            },
            deleteStripeCustomerMappings: async (ownerId) => {
                await billingRepo.deleteCustomerMappingsByUid(ownerId);
            },
            recursiveDeleteUserDoc: async (ownerId) => {
                await firestore.recursiveDelete(firestore.doc(`users/${ownerId}`));
            },
            deleteRateLimitDocs: async (ownerId) => {
                for (const collectionName of RATE_LIMIT_COLLECTIONS) {
                    await firestore.collection(collectionName).doc(ownerId).delete();
                }
            },
            deleteAuthUser: async (ownerId) => {
                await admin.auth().deleteUser(ownerId);
            },
        });
    });
