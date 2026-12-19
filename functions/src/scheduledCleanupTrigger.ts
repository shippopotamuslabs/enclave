import { Bucket } from '@google-cloud/storage';
import * as admin from 'firebase-admin';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { CLEANUP_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { UsageLedgerRepository } from './inference/usageLedger';
import { createFirestoreUsageLedgerRepository } from './inference/usageLedgerFirestore';
import {
    buildCleanupFailureSummary,
    cleanupFailureMessage,
    CleanupDeps,
    runCleanupExpiredShares,
    SHARED_MEDIA_PREFIX,
} from './scheduledCleanup';

export const cleanupExpiredSharesOptions = {
    schedule: 'every 60 minutes',
    region: 'us-central1',
    serviceAccount: CLEANUP_FUNCTIONS_SERVICE_ACCOUNT,
};

/** Production Firestore/Storage deps, built exactly as the v1 wrapper did. */
export function createProductionCleanupDeps(
    firestore: admin.firestore.Firestore,
    bucket: Bucket,
    usageLedger: UsageLedgerRepository,
): CleanupDeps {
    return {
        listExpiredShareIds: async (nowMs) => {
            const snap = await firestore
                .collection('shared_chats')
                .where('expiresAt', '<', nowMs)
                .get();
            return snap.docs.map((doc) => doc.id);
        },
        deleteShareDoc: async (shareId) => {
            await firestore.collection('shared_chats').doc(shareId).delete();
        },
        shareDocExists: async (shareId) => {
            const snap = await firestore.collection('shared_chats').doc(shareId).get();
            return snap.exists;
        },
        deletePrefix: async (prefix) => {
            await bucket.deleteFiles({ prefix });
        },
        listMediaFilesPage: async (pageToken) => {
            const [files, nextQuery] = await bucket.getFiles({
                prefix: SHARED_MEDIA_PREFIX,
                autoPaginate: false,
                pageToken,
            });
            const nextToken =
                nextQuery && typeof (nextQuery as { pageToken?: unknown }).pageToken === 'string'
                    ? (nextQuery as { pageToken: string }).pageToken
                    : undefined;
            return {
                files: files.map((file) => ({
                    name: file.name,
                    metadata: file.metadata as { timeCreated?: string; updated?: string } | undefined,
                    delete: () => file.delete(),
                })),
                nextPageToken: nextToken,
            };
        },
        listExpiredUsageHolds: (nowMs, limit) => usageLedger.listExpiredHolds(nowMs, limit),
        settleExpiredUsageHold: async (ref) => {
            await usageLedger.settle({
                uid: ref.uid,
                periodKey: ref.periodKey,
                reservationId: ref.reservationId,
                outcome: 'aborted',
                nowMs: Date.now(),
            });
        },
    };
}

/**
 * Runs the sweep and preserves the throw-on-partial-failure contract: any
 * failed share/orphan deletion surfaces as a thrown error after logging the
 * summary, so the scheduler invocation is marked failed.
 */
export async function runScheduledCleanupExpiredShares(deps: CleanupDeps): Promise<void> {
    const result = await runCleanupExpiredShares(deps);
    const summary = buildCleanupFailureSummary(result);
    if (summary !== null) {
        console.error(
            'scheduledCleanup expired shares summary',
            JSON.stringify(summary),
        );
        throw new Error(cleanupFailureMessage(summary));
    }
}

// Hourly, not daily: usage holds expire after 20 minutes, so an hourly sweep
// bounds an orphaned hold's allowance squat to ~1h instead of ~24h; the
// expired-share cleanup simply runs more often with identical behavior.
export const cleanupExpiredShares = onSchedule(
    cleanupExpiredSharesOptions,
    async () => {
        const firestore = admin.firestore();
        const bucket = admin.storage().bucket();
        const usageLedger = createFirestoreUsageLedgerRepository(firestore);
        await runScheduledCleanupExpiredShares(
            createProductionCleanupDeps(firestore, bucket, usageLedger),
        );
    },
);
