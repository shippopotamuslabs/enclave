import * as admin from 'firebase-admin';
export { createShareSnapshot, revokeShareSnapshot } from './shareSnapshot';
export { share } from './shareFunction';
export { cleanupExpiredShares } from './scheduledCleanupTrigger';
export { rebuildProviderDailyRollups } from './telemetry/providerDailyRollup';
export { otelProxy } from './telemetry/otelProxy';
export { handleSyncEntityWrite } from './syncEventFeed';
export { handleSyncEntityWriteTrigger } from './syncEventFeedTrigger';
export { backfillSyncFeedCallable } from './syncBackfillCallable';
export { stripeWebhook } from './billing/stripeWebhookFunction';
export { createCheckoutSession, createPortalSession } from './billing/checkoutSessions';
export { checkEntitlement } from './entitlement/checkEntitlement';
export { cacEntitlementCheck } from './entitlement/cacEntitlementCheck';
export { resolveGemmaDownloadUrl } from './models/gemmaDownloadUrl';
export { deleteUserAccount } from './deleteUserAccount';
export { rotateInferenceKey, revokeInferenceKey } from './inference/keyProvisioningCallables';
export { reconcileOpenRouterKeys } from './inference/keyReconciliation';
export { revokeKeyForAccountDeletion } from './inference/accountDeletionRevocation';
export { inferenceProxy } from './inference/inferenceProxy';
export { inferenceGateway } from './inference/inferenceGateway';
export { cacGateway } from './cac/cacGateway';
export { usageLedgerApi } from './inference/usageLedgerApi';
export { providedUsage } from './inference/providedUsage';
export {
    providedWebSearch,
    providedWebExtract,
    providedExaSearch,
    providedExaContents,
    providedXSearch,
} from './inference/providedSearch';
export { providedImageGeneration, providedVideoGeneration } from './inference/providedMedia';
export { providedFalModelCatalog } from './inference/falModelCatalog';
export { byokCredentialEnroll, byokCredentialUpdate, byokCredentialDelete, byokCacCredentialRestore } from './inference/byokVault';
export {
    userContentEnroll, userContentEncrypt, userContentDecrypt,
    userContentEncryptBatch, userContentDecryptBatch,
    userContentEncryptChunk, userContentDecryptChunk,
} from './content/contentFunctions';
export { byokModelDiscovery } from './inference/byokModelDiscovery';
export { providedLiveCatalog, rebuildOpenRouterCatalog } from './inference/providedLiveCatalog';
export { refreshFalPricing, rebuildFalPricing } from './inference/providedFalPricing';
export { rebuildFalMediaCatalog } from './inference/providedFalMediaCatalog';

admin.initializeApp();

/** Public HTTPS download URL for a Storage object (bucket must allow read). */
export function buildPublicStorageMediaUrl(bucketName: string, storagePath: string): string {
    return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encodeURIComponent(storagePath)}?alt=media`;
}
