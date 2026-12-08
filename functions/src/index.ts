import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { v4 as uuidv4 } from 'uuid';
import {
    createFirestoreSharedChatRepository,
    handleInitSharedChatUpload,
    handleUploadSharedChat,
} from './sharedChatUpload';
import { handleShareHttpRequest } from './sharePage';
import { assertUserEntitled } from './entitlement/assertEntitled';
import { assertAppCheckIfEnforced } from './security/callableGuard';
export { cleanupExpiredShares } from './scheduledCleanup';
export { rebuildProviderDailyRollups } from './telemetry/providerDailyRollup';
export { uploadTelemetryBatch } from './telemetry/uploadTelemetryBatch';
export {
    handleSyncEntityWrite,
    handleSyncEntityWriteTrigger,
    backfillSyncFeedCallable,
} from './syncEventFeed';
export { stripeWebhook } from './billing/stripeWebhook';
export { createCheckoutSession, createPortalSession } from './billing/checkoutSessions';
export { mintModelDownloadUrl } from './models/modelDownloadUrl';
export { deleteUserAccount } from './deleteUserAccount';

admin.initializeApp();

/** Public HTTPS download URL for a Storage object (bucket must allow read). */
export function buildPublicStorageMediaUrl(bucketName: string, storagePath: string): string {
    return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encodeURIComponent(storagePath)}?alt=media`;
}

function resolveDefaultStorageBucketName(): string {
    return admin.storage().bucket().name;
}

export const initSharedChatUpload = functions.https.onCall(async (_data, context) => {
    assertAppCheckIfEnforced(context);
    if (!context.auth) {
        throw new functions.https.HttpsError('unauthenticated', 'User must be logged in to share chats.');
    }
    await assertUserEntitled(context.auth.uid);

    return handleInitSharedChatUpload(
        context.auth.uid,
        createFirestoreSharedChatRepository(admin.firestore()),
        { generateShareId: () => uuidv4() },
    );
});

export const uploadSharedChat = functions.https.onCall(async (data, context) => {
    assertAppCheckIfEnforced(context);
    if (!context.auth) {
        throw new functions.https.HttpsError('unauthenticated', 'User must be logged in to share chats.');
    }
    await assertUserEntitled(context.auth.uid);

    return handleUploadSharedChat(
        data,
        context.auth.uid,
        createFirestoreSharedChatRepository(admin.firestore()),
        { generateShareId: () => uuidv4() },
    );
});

/**
 * Public HTTPS request handler to render the shared chat as HTML.
 */
export const share = functions.https.onRequest(async (req, res) => {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
        res.status(405).set('Allow', 'GET, HEAD').send('Method Not Allowed');
        return;
    }

    const response = await handleShareHttpRequest(
        req,
        {
            getById: async (shareId) => {
                const doc = await admin.firestore().collection('shared_chats').doc(shareId).get();
                return doc.exists ? (doc.data() as Record<string, unknown>) : null;
            },
        },
        resolveDefaultStorageBucketName,
    );

    Object.entries(response.headers).forEach(([header, value]) => {
        res.set(header, value);
    });
    res.status(response.status).send(response.body);
});
