import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import {
    assertAppCheckIfEnforced,
    DELETE_ACCOUNT_RATE_LIMIT,
    enforceCallableRateLimit,
} from './security/callableGuard';

const SHARED_MEDIA_PREFIX = 'shared_chat_media/';

export interface DeleteUserAccountDeps {
    listOwnedShareIds(uid: string): Promise<string[]>;
    deleteStoragePrefix(prefix: string): Promise<void>;
    deleteShareDoc(shareId: string): Promise<void>;
    recursiveDeleteUserDoc(uid: string): Promise<void>;
    deleteShareRateLimitDoc(uid: string): Promise<void>;
    deleteTelemetryRateLimitDoc?(uid: string): Promise<void>;
    deleteCallableRateLimitDoc?(uid: string): Promise<void>;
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
    await deps.deleteShareRateLimitDoc(uid);
    await deps.deleteTelemetryRateLimitDoc?.(uid);
    await deps.deleteCallableRateLimitDoc?.(uid);

    try {
        await deps.deleteAuthUser(uid);
    } catch (error) {
        if (!isAuthUserNotFoundError(error)) {
            throw error;
        }
    }

    return {
        deleted: true,
        deletedShareCount: shareIds.length,
    };
}

export const deleteUserAccount = functions.https.onCall(async (_data, context) => {
    assertAppCheckIfEnforced(context);
    if (!context.auth?.uid) {
        throw new functions.https.HttpsError(
            'unauthenticated',
            'User must be logged in to delete their account.',
        );
    }

    const uid = context.auth.uid;
    await enforceCallableRateLimit(uid, DELETE_ACCOUNT_RATE_LIMIT);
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
        deleteShareRateLimitDoc: async (ownerId) => {
            await firestore.collection('share_rate_limits').doc(ownerId).delete();
        },
        deleteTelemetryRateLimitDoc: async (ownerId) => {
            await firestore.collection('telemetry_rate_limits').doc(ownerId).delete();
        },
        deleteCallableRateLimitDoc: async (ownerId) => {
            await firestore.collection('callable_rate_limits').doc(ownerId).delete();
        },
        deleteAuthUser: async (ownerId) => {
            await admin.auth().deleteUser(ownerId);
        },
    });
});
