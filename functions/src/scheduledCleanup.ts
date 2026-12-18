import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { ExpiredUsageHold } from './inference/usageLedger';
import { createFirestoreUsageLedgerRepository } from './inference/usageLedgerFirestore';

export const ORPHAN_GRACE_MS = 60 * 60 * 1000;
export const EXPIRED_USAGE_HOLDS_BATCH_LIMIT = 100;
export const SHARED_MEDIA_PREFIX = 'shared_chat_media/';

export function shareMediaPrefix(shareId: string): string {
    return `${SHARED_MEDIA_PREFIX}${shareId}/`;
}

export interface CleanupStorageFile {
    name: string;
    metadata?: {
        timeCreated?: string;
        updated?: string;
    };
    delete(): Promise<unknown>;
}

export interface CleanupDeps {
    listExpiredShareIds(nowMs: number): Promise<string[]>;
    deleteShareDoc(shareId: string): Promise<void>;
    shareDocExists(shareId: string): Promise<boolean>;
    deletePrefix(prefix: string): Promise<void>;
    listMediaFilesPage(pageToken?: string): Promise<{
        files: CleanupStorageFile[];
        nextPageToken?: string;
    }>;
    // ENC-741 hold reaper step (optional so share-only callers/tests are
    // unchanged). Production wiring always provides both.
    listExpiredUsageHolds?(nowMs: number, limit: number): Promise<ExpiredUsageHold[]>;
    settleExpiredUsageHold?(ref: ExpiredUsageHold): Promise<void>;
}

export interface CleanupResult {
    expiredSharesDeleted: number;
    orphanedFilesDeleted: number;
    attemptedShares: number;
    failedShareIds: string[];
    failedOrphanFiles: string[];
    reapedHolds: number;
    failedReapReservationIds: string[];
}

export interface CleanupFailureSummary {
    attempted: number;
    succeeded: number;
    failed: number;
    failedShareIds: string[];
    failedOrphanFiles: string[];
}

export function buildCleanupFailureSummary(
    result: CleanupResult,
): CleanupFailureSummary | null {
    if (result.failedShareIds.length === 0 && result.failedOrphanFiles.length === 0) {
        return null;
    }
    return {
        attempted: result.attemptedShares,
        succeeded: result.expiredSharesDeleted,
        failed: result.failedShareIds.length,
        failedShareIds: result.failedShareIds,
        failedOrphanFiles: result.failedOrphanFiles,
    };
}

export function cleanupFailureMessage(summary: CleanupFailureSummary): string {
    const failures: string[] = [];
    if (summary.failedShareIds.length > 0) {
        failures.push(
            `Failed to delete media for ${summary.failed} expired share(s): ${summary.failedShareIds.join(', ')}`,
        );
    }
    if (summary.failedOrphanFiles.length > 0) {
        failures.push(
            `Failed to delete ${summary.failedOrphanFiles.length} orphaned file(s): ${summary.failedOrphanFiles.join(', ')}`,
        );
    }
    return failures.join('; ');
}

export function extractShareIdFromMediaPath(objectPath: string): string | null {
    if (!objectPath.startsWith(SHARED_MEDIA_PREFIX)) return null;
    const remainder = objectPath.slice(SHARED_MEDIA_PREFIX.length);
    const slashIndex = remainder.indexOf('/');
    if (slashIndex <= 0) return null;
    const shareId = remainder.slice(0, slashIndex);
    const mediaId = remainder.slice(slashIndex + 1);
    return shareId.length > 0 && mediaId.length > 0 ? shareId : null;
}

function resolveFileTimestampMs(file: CleanupStorageFile): number | null {
    const raw = file.metadata?.timeCreated ?? file.metadata?.updated;
    if (typeof raw !== 'string') return null;
    const parsed = Date.parse(raw);
    return Number.isFinite(parsed) ? parsed : null;
}

export async function runCleanupExpiredShares(
    deps: CleanupDeps,
    options: { nowMs?: number; orphanGraceMs?: number } = {},
): Promise<CleanupResult> {
    const nowMs = options.nowMs ?? Date.now();
    const orphanGraceMs = options.orphanGraceMs ?? ORPHAN_GRACE_MS;

    const expiredIds = await deps.listExpiredShareIds(nowMs);
    let expiredSharesDeleted = 0;
    const failedShareIds: string[] = [];
    for (const shareId of expiredIds) {
        try {
            await deps.deletePrefix(shareMediaPrefix(shareId));
        } catch (e) {
            console.error(`Failed to delete media for share ${shareId}`, e);
            failedShareIds.push(shareId);
            continue;
        }
        await deps.deleteShareDoc(shareId);
        expiredSharesDeleted += 1;
    }

    const existsCache = new Map<string, boolean>();
    let orphanedFilesDeleted = 0;
    const failedOrphanFiles: string[] = [];
    let pageToken: string | undefined;

    do {
        const page = await deps.listMediaFilesPage(pageToken);
        for (const file of page.files) {
            const shareId = extractShareIdFromMediaPath(file.name);
            let hasLiveDoc = false;
            if (shareId !== null) {
                const cached = existsCache.get(shareId);
                if (cached !== undefined) {
                    hasLiveDoc = cached;
                } else {
                    hasLiveDoc = await deps.shareDocExists(shareId);
                    existsCache.set(shareId, hasLiveDoc);
                }
            }
            if (hasLiveDoc) continue;

            const createdMs = resolveFileTimestampMs(file);
            if (createdMs === null || nowMs - createdMs < orphanGraceMs) continue;

            try {
                await file.delete();
                orphanedFilesDeleted += 1;
            } catch (e) {
                console.error(`Failed to delete orphaned media ${file.name}`, e);
                failedOrphanFiles.push(file.name);
            }
        }
        pageToken = page.nextPageToken;
    } while (pageToken);

    // ENC-741: reap expired usage holds by settling each aborted at its
    // estimate. A hold whose settle already landed races to a no-op here.
    let reapedHolds = 0;
    const failedReapReservationIds: string[] = [];
    if (deps.listExpiredUsageHolds && deps.settleExpiredUsageHold) {
        const expiredHolds = await deps.listExpiredUsageHolds(
            nowMs,
            EXPIRED_USAGE_HOLDS_BATCH_LIMIT,
        );
        for (const ref of expiredHolds) {
            try {
                await deps.settleExpiredUsageHold(ref);
                reapedHolds += 1;
                console.log(
                    'reaped expired usage hold',
                    JSON.stringify({
                        uid: ref.uid,
                        periodKey: ref.periodKey,
                        reservationId: ref.reservationId,
                        kind: ref.hold.kind,
                        reservedMicroUsd: ref.hold.reservedMicroUsd,
                    }),
                );
            } catch (e) {
                console.error(
                    `Failed to reap expired usage hold ${ref.reservationId}`,
                    e,
                );
                failedReapReservationIds.push(ref.reservationId);
            }
        }
    }

    console.log(
        `Cleaned up ${expiredSharesDeleted} expired shares and ${orphanedFilesDeleted} orphaned media files. Reaped ${reapedHolds} expired usage holds.`,
    );
    return {
        expiredSharesDeleted,
        orphanedFilesDeleted,
        attemptedShares: expiredIds.length,
        failedShareIds,
        failedOrphanFiles,
        reapedHolds,
        failedReapReservationIds,
    };
}

// Hourly, not daily: usage holds expire after 20 minutes, so an hourly sweep
// bounds an orphaned hold's allowance squat to ~1h instead of ~24h; the
// expired-share cleanup simply runs more often with identical behavior.
export const cleanupExpiredShares = functions.pubsub.schedule('every 60 minutes').onRun(async () => {
    const firestore = admin.firestore();
    const bucket = admin.storage().bucket();
    const usageLedger = createFirestoreUsageLedgerRepository(firestore);

    const result = await runCleanupExpiredShares({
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
    });
    const summary = buildCleanupFailureSummary(result);
    if (summary !== null) {
        console.error(
            'scheduledCleanup expired shares summary',
            JSON.stringify(summary),
        );
        throw new Error(cleanupFailureMessage(summary));
    }
});
