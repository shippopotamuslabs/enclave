import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { HttpsError, onCall, type CallableRequest } from 'firebase-functions/v2/https';
import { GoogleAuth } from 'google-auth-library';
import { createFirestoreBillingRepository } from './billing/billing';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { accountDeletionRevocationUrl } from './inference/accountDeletionRevocation';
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
    nowMs?(): number;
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

/** Non-200 from the delegated revocation endpoint (409 = provisioning in flight); tombstone stays for the reconciler drain. */
export class RevocationEndpointError extends Error {
    constructor(readonly status: number) {
        super(`Account-deletion revocation endpoint returned ${status}.`);
        this.name = 'RevocationEndpointError';
    }
}

export interface RevocationRequestDeps {
    url: string;
    fetchIdToken(audience: string): Promise<string>;
    fetchFn: typeof fetch;
}

/** POST {uid} to the provisioner endpoint with an ID token whose audience is exactly that URL. */
export async function requestRevocationForAccountDeletion(
    uid: string,
    deps: RevocationRequestDeps,
): Promise<'revoked' | 'not-provisioned'> {
    const token = await deps.fetchIdToken(deps.url);
    const res = await deps.fetchFn(deps.url, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ uid }),
    });
    if (!res.ok) throw new RevocationEndpointError(res.status);
    const body = (await res.json()) as { status?: unknown };
    return body.status === 'revoked' ? 'revoked' : 'not-provisioned';
}

async function fetchGoogleIdToken(audience: string): Promise<string> {
    const client = await new GoogleAuth().getIdTokenClient(audience);
    const headers = await client.getRequestHeaders();
    const match = /^Bearer (.+)$/.exec(headers.Authorization ?? '');
    if (!match) throw new Error('GoogleAuth ID token client returned no bearer token.');
    return match[1];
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

    // ENC-1036 slice 9B: tombstone BEFORE the recursive delete (it lives
    // top-level and survives it), then delegate revocation to the key
    // provisioner — this SA holds no OpenRouter/Secret Manager access.
    // Success clears the tombstone; transient failure or 409 in-flight
    // leaves it for the reconcileOpenRouterKeys drain while deletion
    // proceeds (reported as 'failed', never blocking account deletion).
    let inferenceKeyCleanup: InferenceKeyCleanupOutcome = 'not-provisioned';
    try {
        await deps.tombstones.write(uid, (deps.nowMs ?? Date.now)());
        inferenceKeyCleanup = await deps.revokeInferenceKey(uid);
        await deps.tombstones.delete(uid);
    } catch (error) {
        inferenceKeyCleanup = 'failed';
        logger.error(
            'account deletion: delegated inference key revocation failed; tombstone left for the reconciler',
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

export const deleteUserAccountOptions = {
    region: 'us-central1',
    serviceAccount: ACCOUNT_DELETION_SERVICE_ACCOUNT,
};

/**
 * Gen 2 callable entry: uid comes from the verified auth token only — a
 * body-supplied uid that differs is rejected before the rate-limit write,
 * so a mismatch performs zero writes.
 */
export async function handleDeleteUserAccountCallable(
    req: CallableRequest<{ uid?: unknown }>,
    deps: DeleteUserAccountDeps,
): Promise<DeleteUserAccountResult> {
    const bodyUid = req.data?.uid;
    if (req.auth?.uid && bodyUid !== undefined && bodyUid !== req.auth.uid) {
        throw new HttpsError('invalid-argument', 'Account deletion applies only to the authenticated user.');
    }
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to delete their account.',
        rateLimitPolicy: DELETE_ACCOUNT_RATE_LIMIT,
    });
    return handleDeleteUserAccount(uid, deps);
}

export const deleteUserAccount = onCall(deleteUserAccountOptions, async (req) => {
    const firestore = admin.firestore();
    const bucket = admin.storage().bucket();
    const billingRepo = createFirestoreBillingRepository(firestore);
    return handleDeleteUserAccountCallable(req, {
        listOwnedShareIds: async (ownerId) => {
            const snap = await firestore.collection('shared_chats').where('ownerId', '==', ownerId).get();
            return snap.docs.map((doc) => doc.id);
        },
        deleteStoragePrefix: async (prefix) => { await bucket.deleteFiles({ prefix }); },
        deleteShareDoc: async (shareId) => { await firestore.collection('shared_chats').doc(shareId).delete(); },
        revokeInferenceKey: (ownerId) => requestRevocationForAccountDeletion(ownerId, {
            url: accountDeletionRevocationUrl.value(),
            fetchIdToken: fetchGoogleIdToken,
            fetchFn: fetch,
        }),
        tombstones: createFirestoreRevocationTombstoneStore(firestore),
        markAccountDeleted: async (ownerId) => { await billingRepo.markAccountDeleted(ownerId, Date.now()); },
        deleteStripeCustomerMappings: async (ownerId) => { await billingRepo.deleteCustomerMappingsByUid(ownerId); },
        recursiveDeleteUserDoc: async (ownerId) => { await firestore.recursiveDelete(firestore.doc(`users/${ownerId}`)); },
        deleteRateLimitDocs: async (ownerId) => {
            for (const collectionName of RATE_LIMIT_COLLECTIONS) {
                await firestore.collection(collectionName).doc(ownerId).delete();
            }
        },
        deleteAuthUser: async (ownerId) => { await admin.auth().deleteUser(ownerId); },
    });
});
