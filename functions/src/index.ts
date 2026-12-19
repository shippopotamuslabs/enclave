import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { handleShareHttpRequest } from './sharePage';
export { initSharedChatUpload, uploadSharedChat } from './sharedChatCallables';
export { cleanupExpiredShares } from './scheduledCleanup';
export { rebuildProviderDailyRollups } from './telemetry/providerDailyRollup';
export { otelProxy } from './telemetry/otelProxy';
export {
    handleSyncEntityWrite,
    handleSyncEntityWriteTrigger,
} from './syncEventFeed';
export { backfillSyncFeedCallable } from './syncBackfillCallable';
export { stripeWebhook } from './billing/stripeWebhook';
export { createCheckoutSession, createPortalSession } from './billing/checkoutSessions';
export { resolveGemmaDownloadUrl } from './models/gemmaDownloadUrl';
export { deleteUserAccount } from './deleteUserAccount';
export { ensureInferenceKey, rotateInferenceKey, revokeInferenceKey } from './inference/keyProvisioningCallables';
export { reconcileOpenRouterKeys } from './inference/keyReconciliation';
export { inferenceProxy } from './inference/inferenceProxy';
export { cacGateway } from './cac/cacGateway';
export { usageLedgerApi } from './inference/usageLedgerApi';

admin.initializeApp();

/** Public HTTPS download URL for a Storage object (bucket must allow read). */
export function buildPublicStorageMediaUrl(bucketName: string, storagePath: string): string {
    return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encodeURIComponent(storagePath)}?alt=media`;
}

function resolveDefaultStorageBucketName(): string {
    return admin.storage().bucket().name;
}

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
