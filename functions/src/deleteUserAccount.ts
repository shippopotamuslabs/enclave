import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { randomUUID } from 'node:crypto';
import { STRIPE_CUSTOMER_MAPPINGS_COLLECTION } from './billing/billing';
import { getEntitlementDocs } from './entitlement/assertEntitled';
import {
    createFirestoreKeyProvisioningRepository,
    handleRevokeInferenceKey,
    KeyProvisioningDeps,
} from './inference/keyProvisioning';
import { openRouterManagementKey } from './inference/keyProvisioningRuntime';
import { createOpenRouterManagementClient } from './inference/openRouterKeysClient';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
} from './inference/userKeyStore';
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
    recursiveDeleteUserDoc(uid: string): Promise<void>;
    deleteStripeCustomerMappings(uid: string): Promise<void>;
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
    // level and the daily reconcileOpenRouterKeys sweep remains the backstop
    // that reaps the orphaned key/secret past its grace age.
    let inferenceKeyCleanup: InferenceKeyCleanupOutcome = 'not-provisioned';
    try {
        inferenceKeyCleanup = await deps.revokeInferenceKey(uid);
    } catch {
        inferenceKeyCleanup = 'failed';
        logger.error(
            'account deletion: inference key revocation failed; orphan left for the reconciler',
            { uid },
        );
    }

    await deps.deleteStoragePrefix(`users/${uid}/`);
    await deps.recursiveDeleteUserDoc(uid);

    // The stripe_customers mapping is keyed by customer id, so the recursive
    // delete above cannot reach it. Delete it here: if it survived, a later
    // subscription webhook for that customer would resolve back to this uid
    // and recreate a partial users/{uid} entitlement doc for a deleted
    // account. Runs before auth deletion so a failure leaves the deletion
    // retryable, like the other Firestore steps.
    await deps.deleteStripeCustomerMappings(uid);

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

function defaultKeyProvisioningDeps(
    firestore: admin.firestore.Firestore,
): KeyProvisioningDeps {
    return {
        management: createOpenRouterManagementClient({
            managementApiKey: openRouterManagementKey.value(),
        }),
        secretStore: createSecretManagerUserKeyStore({
            projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
        }),
        repo: createFirestoreKeyProvisioningRepository(firestore),
        getEntitlementDocs,
        nowMs: () => Date.now(),
        newClaimToken: () => randomUUID(),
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
                // Reuse the provisioner-side revoke handler (ENC-980) rather
                // than duplicating key-store logic: it disables + deletes the
                // upstream key, deletes the per-user secret, and marks the
                // metadata revoked. Users who never provisioned a key get a
                // clean 'not-provisioned' no-op.
                const result = await handleRevokeInferenceKey(
                    ownerId,
                    defaultKeyProvisioningDeps(firestore),
                );
                return result.status;
            },
            recursiveDeleteUserDoc: async (ownerId) => {
                await firestore.recursiveDelete(firestore.doc(`users/${ownerId}`));
            },
            deleteStripeCustomerMappings: async (ownerId) => {
                const snap = await firestore
                    .collection(STRIPE_CUSTOMER_MAPPINGS_COLLECTION)
                    .where('uid', '==', ownerId)
                    .get();
                for (const doc of snap.docs) {
                    await doc.ref.delete();
                }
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
