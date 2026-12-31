import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { HttpsError, onCall, type CallableRequest } from 'firebase-functions/v2/https';
import { createFirestoreBillingRepository } from './billing/billing';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    accountDeletionRevocationUrl,
    createRevocationRequestDeps,
    requestRevocationForAccountDeletion,
} from './inference/accountDeletionRevocation';
import {
    createFirestoreRevocationTombstoneStore,
    type RevocationTombstoneStore,
} from './inference/revocationTombstones';
import {
    CALLABLE_RATE_LIMITS_COLLECTION,
    DELETE_ACCOUNT_RATE_LIMIT,
    requireGuardedCallerV2,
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
    /** Delegated revocation POST to the key provisioner; throws on any non-200 (incl. 409 in-flight). */
    revokeInferenceKey(uid: string): Promise<'revoked' | 'not-provisioned'>;
    tombstones: RevocationTombstoneStore;
    nowMs(): number;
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

export async function handleDeleteUserAccount(
    uid: string,
    deps: DeleteUserAccountDeps,
): Promise<DeleteUserAccountResult> {
    const shareIds = await deps.listOwnedShareIds(uid);
    for (const shareId of shareIds) {
        await deps.deleteStoragePrefix(`${SHARED_MEDIA_PREFIX}${shareId}/`);
        await deps.deleteShareDoc(shareId);
    }

    // ENC-1036 slice 9B: tombstone BEFORE the recursive delete (top-level, survives it), then delegate revocation to the key provisioner — this SA holds no OpenRouter/Secret Manager access. Success clears the tombstone; transient failure or 409 leaves it for the reconciler drain while deletion proceeds ('failed'). Each step is isolated: a write failure must not skip revocation, and a clear failure after success must not overwrite the outcome.
    let inferenceKeyCleanup: InferenceKeyCleanupOutcome = 'not-provisioned';
    const logRevocationFailure = (step: string, error: unknown) => logger.error(`account deletion: delegated inference key revocation ${step} failed; tombstone left for the reconciler`, { uid, error: error instanceof Error ? error.message : String(error) });
    let tombstoneWritten = false;
    try { await deps.tombstones.write(uid, deps.nowMs()); tombstoneWritten = true; } catch (error) { inferenceKeyCleanup = 'failed'; logRevocationFailure('tombstone write', error); }
    try { inferenceKeyCleanup = await deps.revokeInferenceKey(uid); } catch (error) { inferenceKeyCleanup = 'failed'; logRevocationFailure('endpoint call', error); }
    if (inferenceKeyCleanup !== 'failed' && tombstoneWritten) {
        try { await deps.tombstones.delete(uid); } catch (error) { logRevocationFailure('tombstone clear', error); }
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

export const deleteUserAccountOptions = { region: 'us-central1', serviceAccount: ACCOUNT_DELETION_SERVICE_ACCOUNT };

/** Gen 2 callable entry: uid from the verified auth token only; a mismatched body uid is rejected before the rate-limit write (zero writes). */
export async function handleDeleteUserAccountCallable(
    req: CallableRequest<{ uid?: unknown }>,
    deps: DeleteUserAccountDeps,
): Promise<DeleteUserAccountResult> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to delete their account.',
        rateLimitPolicy: DELETE_ACCOUNT_RATE_LIMIT,
        beforeRateLimit: async (authedUid) => { if (req.data?.uid !== undefined && req.data.uid !== authedUid) throw new HttpsError('invalid-argument', 'Account deletion applies only to the authenticated user.'); },
    });
    return handleDeleteUserAccount(uid, deps);
}

export const deleteUserAccount = onCall(deleteUserAccountOptions, async (req) => {
    const firestore = admin.firestore(); const bucket = admin.storage().bucket(); const billingRepo = createFirestoreBillingRepository(firestore);
    return handleDeleteUserAccountCallable(req, {
        listOwnedShareIds: async (ownerId) => {
            const snap = await firestore.collection('shared_chats').where('ownerId', '==', ownerId).get();
            return snap.docs.map((doc) => doc.id);
        },
        deleteStoragePrefix: async (prefix) => { await bucket.deleteFiles({ prefix }); },
        deleteShareDoc: async (shareId) => { await firestore.collection('shared_chats').doc(shareId).delete(); },
        revokeInferenceKey: (ownerId) => requestRevocationForAccountDeletion(
            ownerId,
            createRevocationRequestDeps(accountDeletionRevocationUrl.value()),
        ),
        tombstones: createFirestoreRevocationTombstoneStore(firestore),
        nowMs: () => Date.now(),
        markAccountDeleted: async (ownerId) => { await billingRepo.markAccountDeleted(ownerId, Date.now()); },
        deleteStripeCustomerMappings: async (ownerId) => { await billingRepo.deleteCustomerMappingsByUid(ownerId); },
        // ENC-1383: recursiveDelete also clears the server-only contentDek subcollection.
        recursiveDeleteUserDoc: async (ownerId) => { await firestore.recursiveDelete(firestore.doc(`users/${ownerId}`)); },
        deleteRateLimitDocs: async (ownerId) => { for (const collectionName of RATE_LIMIT_COLLECTIONS) await firestore.collection(collectionName).doc(ownerId).delete(); },
        deleteAuthUser: async (ownerId) => { await admin.auth().deleteUser(ownerId); },
    });
});
