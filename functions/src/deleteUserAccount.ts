import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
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

export interface DeleteUserAccountDeps {
    listOwnedShareIds(uid: string): Promise<string[]>;
    deleteStoragePrefix(prefix: string): Promise<void>;
    deleteShareDoc(shareId: string): Promise<void>;
    recursiveDeleteUserDoc(uid: string): Promise<void>;
    deleteRateLimitDocs(uid: string): Promise<void>;
    deleteAuthUser(uid: string): Promise<void>;
}

export interface DeleteUserAccountResult {
    deleted: boolean;
    deletedShareCount: number;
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
    };
}

export const deleteUserAccount = functions.https.onCall(async (_data, context) => {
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
