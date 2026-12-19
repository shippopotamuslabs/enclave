import * as admin from 'firebase-admin';
import { onDocumentWritten } from 'firebase-functions/v2/firestore';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    applySyncEntityTrigger,
    DeferredSyncTrigger,
    drainDeferredSyncTriggersFromFirestore,
    SYNC_FEED_ALLOWLIST,
} from './syncEventFeed';

export const handleSyncEntityWriteTriggerOptions = {
    document: 'users/{uid}/{collectionPath}/{entityId}',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
    region: 'us-central1',
};

/** Minimal snapshot/event shapes the Gen 2 trigger mapping reads. */
export interface SyncEntityWriteSnapshotLike {
    exists: boolean;
    data: () => Record<string, unknown> | undefined;
}

export interface SyncEntityWriteEventLike {
    id: string;
    params: Record<string, string>;
    data?: {
        before?: SyncEntityWriteSnapshotLike;
        after?: SyncEntityWriteSnapshotLike;
    };
}

function snapshotData(
    snapshot: SyncEntityWriteSnapshotLike | undefined,
): Record<string, unknown> | null {
    return snapshot?.exists ? (snapshot.data() as Record<string, unknown>) : null;
}

/**
 * Maps a Gen 2 Firestore write event onto the pure core input: `before` is
 * absent on create and `after` on delete, so either may become null.
 * Returns null for collections outside the sync allowlist.
 */
export function buildSyncEntityWriteTriggerInput(
    event: SyncEntityWriteEventLike,
): (DeferredSyncTrigger & { deferredAtMillis: number }) | null {
    const uid = event.params.uid as string;
    const collectionPath = event.params.collectionPath as string;
    const entityId = event.params.entityId as string;
    if (!SYNC_FEED_ALLOWLIST.includes(collectionPath)) {
        return null;
    }
    return {
        uid,
        collectionPath,
        entityId,
        triggerEventId: event.id,
        before: snapshotData(event.data?.before),
        after: snapshotData(event.data?.after),
        deferredAtMillis: Date.now(),
    };
}

export const handleSyncEntityWriteTrigger = onDocumentWritten(
    handleSyncEntityWriteTriggerOptions,
    async (event) => {
        const input = buildSyncEntityWriteTriggerInput(
            event as unknown as SyncEntityWriteEventLike,
        );
        if (!input) {
            return;
        }
        const firestore = admin.firestore();
        // Replay anything deferred by an earlier backfill lease (ENC-638)
        // before handling this write, keeping sequences contiguous.
        await drainDeferredSyncTriggersFromFirestore(firestore, input.uid);
        await applySyncEntityTrigger(firestore, input);
    },
);
