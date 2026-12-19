import * as admin from 'firebase-admin';
import { HttpsError } from 'firebase-functions/v2/https';
import { onDocumentWritten } from 'firebase-functions/v2/firestore';
import { randomUUID } from 'node:crypto';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';

export interface SyncEntityWriteInput {
    uid: string;
    collectionPath: string;
    entityId: string;
    triggerEventId: string;
    before?: Record<string, unknown> | null;
    after?: Record<string, unknown> | null;
}

export interface SyncEventDocument {
    sequence: number;
    schemaVersion: 1;
    operation: 'upsert' | 'delete';
    collectionPath: string;
    entityType: string;
    entityId: string;
    entityPath: string;
    sourceExists: boolean;
    sourceUpdatedAt: number;
    sourceDeleted: boolean;
    deviceId: string | null;
    clientMutationId: string | null;
    triggerEventId: string;
    emittedAtMillis: number;
}

export interface SyncFeedState {
    nextSequence: number;
    schemaVersion: 1;
    updatedAtMillis: number;
    feedInitialized?: boolean;
    feedEpoch?: number;
    oldestRetainedSequence?: number;
    backfilledAtMillis?: number | null;
    backfillInProgress?: boolean;
    backfillLeaseId?: string | null;
    backfillLeaseExpiresAtMillis?: number | null;
}

export const BACKFILL_LEASE_TTL_MS = 10 * 60 * 1000;
export const BACKFILL_PAGE_SIZE = 200;

export interface SyncFeedStatus {
    nextSequence: number;
    feedInitialized: boolean;
    feedEpoch: number;
    oldestRetainedSequence: number;
    schemaVersion: 1;
}

export interface BackfillSyncFeedResult {
    status: 'initialized' | 'already_initialized';
    eventsWritten: number;
    nextSequence: number;
}

/**
 * Dependency-ordered collection scan for baseline backfill and client-side entity
 * reconciliation. Parents always precede children.
 */
export const BACKFILL_COLLECTION_ORDER: ReadonlyArray<string> = Object.freeze([
    'chats',
    'memories',
    'api_credentials',
    'api_keys',
    'local_models',
    'utility_models',
    'tts_providers',
    'live_voice_providers',
    'media_providers',
    'studio_albums',
    'messages',
    'chat_summaries',
    'message_files',
    'web_search_sources',
    'message_transcript_segments',
    'message_inference_telemetry',
    'vision_analysis',
    'documents',
    'local_model_configs',
    'api_model_configs',
    'default_models',
    'studio_gallery',
]);

export interface RuleRequest {
    authenticatedUid: string | null;
    operation: 'get' | 'create';
    path: string;
}

/**
 * Allowlist of direct user subcollections that emit sync events. Any write to a
 * collection outside this set is ignored.
 */
export const SYNC_FEED_ALLOWLIST: ReadonlyArray<string> = Object.freeze([
    'chats',
    'messages',
    'chat_summaries',
    'memories',
    'vision_analysis',
    'message_files',
    'web_search_sources',
    'message_transcript_segments',
    'message_inference_telemetry',
    'documents',
    'api_credentials',
    'api_keys',
    'api_model_configs',
    'local_models',
    'utility_models',
    'local_model_configs',
    'default_models',
    'tts_providers',
    'live_voice_providers',
    'media_providers',
    'studio_albums',
    'studio_gallery',
]);

export interface DeferredSyncTrigger {
    uid: string;
    collectionPath: string;
    entityId: string;
    triggerEventId: string;
    before: Record<string, unknown> | null;
    after: Record<string, unknown> | null;
    deferredAtMillis: number;
}

export class InMemorySyncFeedFirestore {
    syncEvents: SyncEventDocument[] = [];
    syncMeta: SyncFeedState = normalizeSyncFeedState(undefined);
    processedEvents = new Map<string, number>();
    documents = new Map<string, Record<string, unknown>>();
    deferredTriggers = new Map<string, DeferredSyncTrigger>();
}

/**
 * Parks a trigger write that arrived while a backfill lease was active
 * (ENC-638). Throwing instead would lose the event under default delivery:
 * the write is absent from the baseline and no sequence gap appears.
 * Idempotent by trigger event hash.
 */
export function deferSyncEntityWrite(
    store: InMemorySyncFeedFirestore,
    deferred: DeferredSyncTrigger,
): boolean {
    if (!SYNC_FEED_ALLOWLIST.includes(deferred.collectionPath)) return false;
    const hash = hashEventId(deferred.triggerEventId);
    if (store.processedEvents.has(hash) || store.deferredTriggers.has(hash)) return false;
    store.deferredTriggers.set(hash, deferred);
    return true;
}

/** Replays deferred trigger writes in arrival order; each dedupes by hash. */
export async function drainDeferredSyncTriggers(
    store: InMemorySyncFeedFirestore,
): Promise<number> {
    const pending = Array.from(store.deferredTriggers.entries()).sort((a, b) => {
        if (a[1].deferredAtMillis !== b[1].deferredAtMillis) {
            return a[1].deferredAtMillis - b[1].deferredAtMillis;
        }
        return a[0].localeCompare(b[0]);
    });
    let drained = 0;
    for (const [hash, deferred] of pending) {
        const eventsBefore = store.syncEvents.length;
        await handleSyncEntityWrite(store, deferred);
        store.deferredTriggers.delete(hash);
        if (store.syncEvents.length > eventsBefore) drained += 1;
    }
    return drained;
}

export function normalizeSyncFeedState(raw: Partial<SyncFeedState> | undefined): SyncFeedState {
    return {
        nextSequence: raw?.nextSequence ?? 0,
        schemaVersion: 1,
        updatedAtMillis: raw?.updatedAtMillis ?? 0,
        feedInitialized: raw?.feedInitialized ?? false,
        feedEpoch: raw?.feedEpoch ?? 1,
        oldestRetainedSequence: raw?.oldestRetainedSequence ?? 1,
        backfilledAtMillis: raw?.backfilledAtMillis ?? null,
        ...(raw?.backfillInProgress !== undefined
            ? { backfillInProgress: raw.backfillInProgress }
            : {}),
        ...(raw?.backfillLeaseId !== undefined
            ? { backfillLeaseId: raw.backfillLeaseId }
            : {}),
        ...(raw?.backfillLeaseExpiresAtMillis !== undefined
            ? { backfillLeaseExpiresAtMillis: raw.backfillLeaseExpiresAtMillis }
            : {}),
    };
}

export function buildSyncFeedStatus(meta: SyncFeedState): SyncFeedStatus {
    const normalized = normalizeSyncFeedState(meta);
    return {
        nextSequence: normalized.nextSequence,
        feedInitialized: normalized.feedInitialized ?? false,
        feedEpoch: normalized.feedEpoch ?? 1,
        oldestRetainedSequence: normalized.oldestRetainedSequence ?? 1,
        schemaVersion: 1,
    };
}

export function paddedSequenceDocId(sequence: number): string {
    return paddedSequence(sequence);
}

function paddedSequence(sequence: number): string {
    return sequence.toString().padStart(20, '0');
}

function hashEventId(triggerEventId: string): string {
    return `hash-${triggerEventId}`;
}

function readField<T>(source: Record<string, unknown> | null | undefined, key: string): T | undefined {
    if (!source) return undefined;
    return source[key] as T | undefined;
}

function buildSyncEventDocument(params: {
    uid: string;
    collectionPath: string;
    entityId: string;
    sequence: number;
    operation: 'upsert' | 'delete';
    sourceExists: boolean;
    sourceUpdatedAt: number;
    sourceDeleted: boolean;
    metadataSource: Record<string, unknown> | null;
    triggerEventId: string;
    emittedAtMillis: number;
}): SyncEventDocument {
    return {
        sequence: params.sequence,
        schemaVersion: 1,
        operation: params.operation,
        collectionPath: params.collectionPath,
        entityType: params.collectionPath,
        entityId: params.entityId,
        entityPath: `users/${params.uid}/${params.collectionPath}/${params.entityId}`,
        sourceExists: params.sourceExists,
        sourceUpdatedAt: params.sourceUpdatedAt,
        sourceDeleted: params.sourceDeleted,
        deviceId: (readField<string>(params.metadataSource, '_sync_device_id') ?? null) as
            | string
            | null,
        clientMutationId: (readField<string>(
            params.metadataSource,
            '_sync_client_mutation_id',
        ) ?? null) as string | null,
        triggerEventId: params.triggerEventId,
        emittedAtMillis: params.emittedAtMillis,
    };
}

export function buildBaselineSyncEvent(
    uid: string,
    collectionPath: string,
    entityId: string,
    sequence: number,
    sourceData: Record<string, unknown>,
    emittedAtMillis: number = Date.now(),
): SyncEventDocument {
    return buildSyncEventDocument({
        uid,
        collectionPath,
        entityId,
        sequence,
        operation: 'upsert',
        sourceExists: true,
        sourceUpdatedAt: (readField<number>(sourceData, 'updated_at') ?? 0) as number,
        sourceDeleted: false,
        metadataSource: sourceData,
        triggerEventId: `backfill:${collectionPath}:${entityId}`,
        emittedAtMillis,
    });
}

export async function handleSyncEntityWrite(
    store: InMemorySyncFeedFirestore,
    input: SyncEntityWriteInput,
): Promise<void> {
    if (!SYNC_FEED_ALLOWLIST.includes(input.collectionPath)) {
        return;
    }

    const eventHash = hashEventId(input.triggerEventId);
    if (store.processedEvents.has(eventHash)) {
        return;
    }

    const sourcePath = `users/${input.uid}/${input.collectionPath}/${input.entityId}`;
    const currentSource = store.documents.get(sourcePath) ?? input.after ?? null;

    let operation: 'upsert' | 'delete';
    let sourceExists: boolean;
    let sourceUpdatedAt: number;
    let sourceDeleted: boolean;

    const isDeleteTrigger = input.after == null;

    if (isDeleteTrigger && currentSource != null) {
        // Stale-delete guard: source still exists with newer/different data — emit upsert.
        operation = 'upsert';
        sourceExists = true;
        sourceUpdatedAt = (readField<number>(currentSource, 'updated_at') ?? 0) as number;
        sourceDeleted = false;
    } else if (isDeleteTrigger) {
        operation = 'delete';
        sourceExists = false;
        sourceUpdatedAt = (readField<number>(input.before, 'updated_at') ?? 0) as number;
        sourceDeleted = true;
    } else {
        operation = 'upsert';
        sourceExists = currentSource != null;
        sourceUpdatedAt = (readField<number>(currentSource, 'updated_at')
            ?? readField<number>(input.after, 'updated_at')
            ?? 0) as number;
        sourceDeleted = false;
    }

    const metadataSource = currentSource ?? input.after ?? input.before ?? null;
    const sequence = store.syncMeta.nextSequence + 1;
    const event = buildSyncEventDocument({
        uid: input.uid,
        collectionPath: input.collectionPath,
        entityId: input.entityId,
        sequence,
        operation,
        sourceExists,
        sourceUpdatedAt,
        sourceDeleted,
        metadataSource,
        triggerEventId: input.triggerEventId,
        emittedAtMillis: Date.now(),
    });

    store.syncEvents.push(event);
    store.processedEvents.set(eventHash, sequence);
    store.syncMeta.nextSequence = sequence;
    store.syncMeta.updatedAtMillis = event.emittedAtMillis;
    // paddedSequence is used by the production Firestore writer when persisting event IDs.
    void paddedSequence(sequence);
}

export function evaluateSyncEventRule(request: RuleRequest): 'allow' | 'deny' {
    if (request.authenticatedUid == null) return 'deny';
    // Path shape: users/{uid}/sync_events/{eventId}
    const match = /^users\/([^/]+)\/sync_events\/[^/]+$/.exec(request.path);
    if (!match) return 'deny';
    const owner = match[1];
    if (owner !== request.authenticatedUid) return 'deny';
    if (request.operation === 'get') return 'allow';
    return 'deny';
}

/**
 * Cloud Functions wiring. The pure handlers above are exported for unit tests; the
 * trigger below adapts Firestore event payloads to those handlers using the Admin SDK.
 */
function isBackfillLeaseActive(meta: SyncFeedState, nowMillis: number): boolean {
    return (
        meta.backfillInProgress === true &&
        typeof meta.backfillLeaseExpiresAtMillis === "number" &&
        meta.backfillLeaseExpiresAtMillis > nowMillis
    );
}

type ApplySyncEntityTriggerResult = "applied" | "deferred" | "duplicate" | "skipped";

async function applySyncEntityTrigger(
    firestore: admin.firestore.Firestore,
    input: DeferredSyncTrigger & { deferredDocId?: string },
): Promise<ApplySyncEntityTriggerResult> {
    const { uid, collectionPath, entityId, triggerEventId, before, after } = input;
    const sourcePath = `users/${uid}/${collectionPath}/${entityId}`;
    const eventHash = hashEventId(triggerEventId);
    return firestore.runTransaction(async (transaction) => {
        const processedRef = firestore.doc(`users/${uid}/sync_processed_events/${eventHash}`);
        const metaRef = firestore.doc(`users/${uid}/sync_meta/state`);
        const sourceRef = firestore.doc(sourcePath);
        const deferredRef = input.deferredDocId
            ? firestore.doc(`users/${uid}/sync_deferred_triggers/${input.deferredDocId}`)
            : null;

        const processedSnap = await transaction.get(processedRef);
        if (processedSnap.exists) {
            if (deferredRef) transaction.delete(deferredRef);
            return "duplicate" as const;
        }

        const metaSnap = await transaction.get(metaRef);
        const meta: SyncFeedState = normalizeSyncFeedState(
            metaSnap.data() as Partial<SyncFeedState> | undefined,
        );
        if (isBackfillLeaseActive(meta, Date.now())) {
            // Durably defer instead of throwing (ENC-638): Firestore trigger
            // delivery is not retried by default, so a throw loses the event.
            transaction.set(firestore.doc(`users/${uid}/sync_deferred_triggers/${eventHash}`), {
                uid,
                collectionPath,
                entityId,
                triggerEventId,
                before,
                after,
                deferredAtMillis: Date.now(),
            });
            return "deferred" as const;
        }

        const store = new InMemorySyncFeedFirestore();
        store.syncMeta = { ...meta };
        const sourceSnap = await transaction.get(sourceRef);
        if (sourceSnap.exists) {
            store.documents.set(sourcePath, sourceSnap.data() as Record<string, unknown>);
        }

        const eventsBefore = store.syncEvents.length;
        await handleSyncEntityWrite(store, { uid, collectionPath, entityId, triggerEventId, before, after });
        if (store.syncEvents.length === eventsBefore) {
            if (deferredRef) transaction.delete(deferredRef);
            return "skipped" as const;
        }

        const event = store.syncEvents[store.syncEvents.length - 1];
        const eventDocId = paddedSequence(event.sequence);
        transaction.set(firestore.doc(`users/${uid}/sync_events/${eventDocId}`), event);
        transaction.set(processedRef, {
            triggerEventId,
            sequence: event.sequence,
            processedAtMillis: Date.now(),
        });
        transaction.set(metaRef, store.syncMeta, { merge: true });
        if (deferredRef) transaction.delete(deferredRef);
        return "applied" as const;
    });
}

async function drainDeferredSyncTriggersFromFirestore(
    firestore: admin.firestore.Firestore,
    uid: string,
    limitCount: number = 500,
): Promise<number> {
    const metaSnap = await firestore.doc(`users/${uid}/sync_meta/state`).get();
    const meta: SyncFeedState = normalizeSyncFeedState(
        metaSnap.data() as Partial<SyncFeedState> | undefined,
    );
    if (!meta.feedInitialized || isBackfillLeaseActive(meta, Date.now())) return 0;
    const snapshot = await firestore
        .collection(`users/${uid}/sync_deferred_triggers`)
        .orderBy("deferredAtMillis")
        .limit(limitCount)
        .get();
    let drained = 0;
    for (const doc of snapshot.docs) {
        const data = doc.data() as Partial<DeferredSyncTrigger>;
        if (!data.collectionPath || !data.entityId || !data.triggerEventId) continue;
        const result = await applySyncEntityTrigger(firestore, {
            uid,
            collectionPath: data.collectionPath,
            entityId: data.entityId,
            triggerEventId: data.triggerEventId,
            before: data.before ?? null,
            after: data.after ?? null,
            deferredAtMillis: typeof data.deferredAtMillis === "number" ? data.deferredAtMillis : 0,
            deferredDocId: doc.id,
        });
        if (result === "applied" || result === "duplicate" || result === "skipped") drained += 1;
    }
    return drained;
}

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

export interface SyncFeedDocumentReader {
    listCollectionPage(
        uid: string,
        collectionPath: string,
        pageSize?: number,
        startAfterDocId?: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>>;
    listCollectionDocuments(
        uid: string,
        collectionPath: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>>;
}

async function collectAllReaderPages(
    reader: SyncFeedDocumentReader,
    uid: string,
    collectionPath: string,
    pageSize: number = BACKFILL_PAGE_SIZE,
): Promise<Array<{ entityId: string; data: Record<string, unknown> }>> {
    const all: Array<{ entityId: string; data: Record<string, unknown> }> = [];
    let lastDocId: string | undefined;
    while (true) {
        const page = await reader.listCollectionPage(uid, collectionPath, pageSize, lastDocId);
        all.push(...page);
        if (page.length < pageSize) {
            break;
        }
        lastDocId = page[page.length - 1].entityId;
    }
    return all;
}

export class InMemorySyncFeedDocumentReader implements SyncFeedDocumentReader {
    constructor(private readonly store: InMemorySyncFeedFirestore) {}

    async listCollectionPage(
        uid: string,
        collectionPath: string,
        pageSize: number = BACKFILL_PAGE_SIZE,
        startAfterDocId?: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>> {
        const prefix = `users/${uid}/${collectionPath}/`;
        const results: Array<{ entityId: string; data: Record<string, unknown> }> = [];
        for (const [path, data] of this.store.documents.entries()) {
            if (!path.startsWith(prefix)) continue;
            const entityId = path.substring(prefix.length);
            if (!entityId || entityId.includes('/')) continue;
            results.push({ entityId, data });
        }
        results.sort((left, right) => left.entityId.localeCompare(right.entityId));
        const filtered =
            startAfterDocId === undefined
                ? results
                : results.filter((entry) => entry.entityId.localeCompare(startAfterDocId) > 0);
        return filtered.slice(0, Math.max(1, pageSize));
    }

    async listCollectionDocuments(
        uid: string,
        collectionPath: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>> {
        return collectAllReaderPages(this, uid, collectionPath);
    }
}

export class FirestoreSyncFeedDocumentReader implements SyncFeedDocumentReader {
    constructor(private readonly firestore: admin.firestore.Firestore) {}

    async listCollectionPage(
        uid: string,
        collectionPath: string,
        pageSize: number = BACKFILL_PAGE_SIZE,
        startAfterDocId?: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>> {
        let query = this.firestore
            .collection(`users/${uid}/${collectionPath}`)
            .orderBy(admin.firestore.FieldPath.documentId())
            .limit(pageSize);
        if (startAfterDocId !== undefined) {
            query = query.startAfter(startAfterDocId);
        }
        const snapshot = await query.get();
        return snapshot.docs.map((doc) => ({
            entityId: doc.id,
            data: doc.data() as Record<string, unknown>,
        }));
    }

    async listCollectionDocuments(
        uid: string,
        collectionPath: string,
    ): Promise<Array<{ entityId: string; data: Record<string, unknown> }>> {
        return collectAllReaderPages(this, uid, collectionPath);
    }
}

async function emitBaselineEntityEvent(
    store: InMemorySyncFeedFirestore,
    uid: string,
    collectionPath: string,
    entityId: string,
    sourceData: Record<string, unknown>,
): Promise<boolean> {
    const triggerEventId = `backfill:${collectionPath}:${entityId}`;
    const eventsBefore = store.syncEvents.length;
    await handleSyncEntityWrite(store, {
        uid,
        collectionPath,
        entityId,
        triggerEventId,
        after: sourceData,
    });
    return store.syncEvents.length > eventsBefore;
}

export async function handleBackfillSyncFeed(
    store: InMemorySyncFeedFirestore,
    reader: SyncFeedDocumentReader,
    uid: string,
    nowMillis: number = Date.now(),
): Promise<BackfillSyncFeedResult> {
    const meta = normalizeSyncFeedState(store.syncMeta);
    if (meta.feedInitialized) {
        return {
            status: 'already_initialized',
            eventsWritten: 0,
            nextSequence: meta.nextSequence,
        };
    }

    if (meta.nextSequence > 0) {
        store.syncMeta = {
            ...meta,
            feedInitialized: true,
            backfilledAtMillis: nowMillis,
            updatedAtMillis: nowMillis,
        };
        const drained = await drainDeferredSyncTriggers(store);
        return {
            status: 'initialized',
            eventsWritten: drained,
            nextSequence: store.syncMeta.nextSequence,
        };
    }

    let eventsWritten = 0;
    for (const collectionPath of BACKFILL_COLLECTION_ORDER) {
        if (!SYNC_FEED_ALLOWLIST.includes(collectionPath)) continue;
        const documents = await reader.listCollectionDocuments(uid, collectionPath);
        for (const document of documents) {
            const sourcePath = `users/${uid}/${collectionPath}/${document.entityId}`;
            store.documents.set(sourcePath, document.data);
            const wrote = await emitBaselineEntityEvent(
                store,
                uid,
                collectionPath,
                document.entityId,
                document.data,
            );
            if (wrote) eventsWritten += 1;
        }
    }

    store.syncMeta = {
        ...normalizeSyncFeedState(store.syncMeta),
        feedInitialized: true,
        backfilledAtMillis: nowMillis,
        updatedAtMillis: nowMillis,
    };

    // Writes that raced the scan were deferred by their triggers; replay them
    // after the baseline so sequences stay contiguous (ENC-638).
    eventsWritten += await drainDeferredSyncTriggers(store);

    return {
        status: 'initialized',
        eventsWritten,
        nextSequence: store.syncMeta.nextSequence,
    };
}

export async function persistBackfillResult(
    firestore: admin.firestore.Firestore,
    uid: string,
    store: InMemorySyncFeedFirestore,
): Promise<BackfillSyncFeedResult> {
    const meta = normalizeSyncFeedState(store.syncMeta);
    if (!meta.feedInitialized) {
        throw new Error('backfill store must be marked initialized before persistence');
    }

    const eventsWritten = await commitBackfillEventsChunk(
        firestore,
        uid,
        store.syncEvents,
        Date.now(),
    );
    await firestore.doc(`users/${uid}/sync_meta/state`).set(meta, { merge: true });
    return {
        status: 'initialized',
        eventsWritten,
        nextSequence: meta.nextSequence,
    };
}

const BACKFILL_WRITE_BATCH_LIMIT = 400;

async function commitBackfillEventsChunk(
    firestore: admin.firestore.Firestore,
    uid: string,
    events: SyncEventDocument[],
    processedAtMillis: number,
): Promise<number> {
    if (events.length === 0) return 0;
    let batch = firestore.batch();
    let operations = 0;
    let eventsWritten = 0;

    const flush = async () => {
        if (operations === 0) return;
        await batch.commit();
        batch = firestore.batch();
        operations = 0;
    };

    for (const event of events) {
        if (operations + 2 > BACKFILL_WRITE_BATCH_LIMIT) {
            await flush();
        }
        batch.set(
            firestore.doc(`users/${uid}/sync_events/${paddedSequence(event.sequence)}`),
            event,
        );
        batch.set(
            firestore.doc(`users/${uid}/sync_processed_events/${hashEventId(event.triggerEventId)}`),
            {
                triggerEventId: event.triggerEventId,
                sequence: event.sequence,
                processedAtMillis,
            },
        );
        operations += 2;
        eventsWritten += 1;
    }

    await flush();
    return eventsWritten;
}

export interface RunBackfillSyncFeedOptions {
    migrationOnly?: boolean;
    pageSize?: number;
    leaseTtlMs?: number;
    nowMs?: () => number;
    generateLeaseId?: () => string;
}

type LeaseAcquisitionOutcome =
    | { kind: 'short_circuit'; result: BackfillSyncFeedResult }
    | { kind: 'acquired'; initialMeta: SyncFeedState };

export async function runProductionBackfillSyncFeed(
    firestore: admin.firestore.Firestore,
    uid: string,
    options: RunBackfillSyncFeedOptions = {},
): Promise<BackfillSyncFeedResult> {
    const metaRef = firestore.doc(`users/${uid}/sync_meta/state`);
    const nowMs = options.nowMs ?? (() => Date.now());
    const generateLeaseId = options.generateLeaseId ?? (() => randomUUID());
    const pageSize = Math.max(1, options.pageSize ?? BACKFILL_PAGE_SIZE);
    const leaseTtlMs = Math.max(1, options.leaseTtlMs ?? BACKFILL_LEASE_TTL_MS);
    const leaseId = generateLeaseId();

    const acquisition = await firestore.runTransaction(
        async (tx): Promise<LeaseAcquisitionOutcome> => {
            const metaSnap = await tx.get(metaRef);
            const existingMeta = normalizeSyncFeedState(
                metaSnap.data() as Partial<SyncFeedState> | undefined,
            );
            const now = nowMs();

            if (existingMeta.feedInitialized) {
                return {
                    kind: 'short_circuit',
                    result: {
                        status: 'already_initialized',
                        eventsWritten: 0,
                        nextSequence: existingMeta.nextSequence,
                    },
                };
            }

            const activeLeaseExpires = existingMeta.backfillLeaseExpiresAtMillis;
            if (
                existingMeta.backfillInProgress === true &&
                typeof activeLeaseExpires === 'number' &&
                activeLeaseExpires > now
            ) {
                throw new HttpsError(
                    'aborted',
                    'Sync feed backfill is already in progress.',
                );
            }

            if (options.migrationOnly || existingMeta.nextSequence > 0) {
                const migratedMeta: SyncFeedState = {
                    ...existingMeta,
                    feedInitialized: true,
                    backfilledAtMillis: now,
                    updatedAtMillis: now,
                    backfillInProgress: false,
                    backfillLeaseId: null,
                    backfillLeaseExpiresAtMillis: null,
                };
                tx.set(metaRef, migratedMeta, { merge: true });
                return {
                    kind: 'short_circuit',
                    result: {
                        status: 'initialized',
                        eventsWritten: 0,
                        nextSequence: existingMeta.nextSequence,
                    },
                };
            }

            const leasedMeta: SyncFeedState = {
                ...existingMeta,
                backfillInProgress: true,
                backfillLeaseId: leaseId,
                backfillLeaseExpiresAtMillis: now + leaseTtlMs,
                updatedAtMillis: now,
            };
            tx.set(metaRef, leasedMeta, { merge: true });
            return { kind: 'acquired', initialMeta: leasedMeta };
        },
    );

    if (acquisition.kind === 'short_circuit') {
        // Replay writes deferred during an earlier lease (ENC-638) even when
        // this invocation finds the feed already initialized.
        const drained = await drainDeferredSyncTriggersFromFirestore(firestore, uid);
        if (drained === 0) {
            return acquisition.result;
        }
        const metaSnap = await metaRef.get();
        const meta: SyncFeedState = normalizeSyncFeedState(
            metaSnap.data() as Partial<SyncFeedState> | undefined,
        );
        return {
            ...acquisition.result,
            eventsWritten: acquisition.result.eventsWritten + drained,
            nextSequence: meta.nextSequence,
        };
    }

    const reader: SyncFeedDocumentReader = new FirestoreSyncFeedDocumentReader(firestore);
    const expectedBaseSequence = acquisition.initialMeta.nextSequence;
    let nextSequence = expectedBaseSequence;
    let eventsWritten = 0;

    try {
        for (const collectionPath of BACKFILL_COLLECTION_ORDER) {
            if (!SYNC_FEED_ALLOWLIST.includes(collectionPath)) continue;
            let lastDocId: string | undefined;
            while (true) {
                const page = await reader.listCollectionPage(
                    uid,
                    collectionPath,
                    pageSize,
                    lastDocId,
                );
                if (page.length === 0) break;

                const pageTimestamp = nowMs();
                const pageEvents = page.map((document) => {
                    nextSequence += 1;
                    return buildBaselineSyncEvent(
                        uid,
                        collectionPath,
                        document.entityId,
                        nextSequence,
                        document.data,
                        pageTimestamp,
                    );
                });
                eventsWritten += await commitBackfillEventsChunk(
                    firestore,
                    uid,
                    pageEvents,
                    pageTimestamp,
                );
                if (page.length < pageSize) break;
                lastDocId = page[page.length - 1].entityId;
            }
        }

        await firestore.runTransaction(async (tx) => {
            const snap = await tx.get(metaRef);
            const current = snap.data() as Partial<SyncFeedState> | undefined;
            if (current?.backfillLeaseId !== leaseId) {
                throw new HttpsError(
                    'aborted',
                    'Sync feed backfill lease was lost.',
                );
            }
            if ((current?.nextSequence ?? 0) !== expectedBaseSequence) {
                throw new HttpsError(
                    'aborted',
                    'Sync feed state changed concurrently during backfill.',
                );
            }
            const completedAt = nowMs();
            tx.set(
                metaRef,
                {
                    ...normalizeSyncFeedState(current),
                    nextSequence,
                    feedInitialized: true,
                    backfilledAtMillis: completedAt,
                    updatedAtMillis: completedAt,
                    backfillInProgress: false,
                    backfillLeaseId: null,
                    backfillLeaseExpiresAtMillis: null,
                },
                { merge: true },
            );
        });

        // Replay writes deferred during the lease (ENC-638) now that the
        // baseline is finalized; their sequences continue from nextSequence.
        const drained = await drainDeferredSyncTriggersFromFirestore(firestore, uid, pageSize);
        let finalNextSequence = nextSequence;
        if (drained > 0) {
            const metaSnap = await metaRef.get();
            const meta: SyncFeedState = normalizeSyncFeedState(
                metaSnap.data() as Partial<SyncFeedState> | undefined,
            );
            finalNextSequence = meta.nextSequence;
        }

        return {
            status: 'initialized',
            eventsWritten: eventsWritten + drained,
            nextSequence: finalNextSequence,
        };
    } catch (error) {
        try {
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(metaRef);
                const current = snap.data() as Partial<SyncFeedState> | undefined;
                if (current?.backfillLeaseId === leaseId) {
                    tx.set(
                        metaRef,
                        {
                            backfillInProgress: false,
                            backfillLeaseId: null,
                            backfillLeaseExpiresAtMillis: null,
                            updatedAtMillis: nowMs(),
                        },
                        { merge: true },
                    );
                }
            });
        } catch {
            // Preserve the original failure rather than masking it with cleanup errors.
        }
        throw error;
    }
}
