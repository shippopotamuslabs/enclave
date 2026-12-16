import { expect } from 'chai';
import 'mocha';
import * as fs from 'fs';
import * as path from 'path';
import * as admin from 'firebase-admin';
import * as functions from 'firebase-functions/v1';
import {
    BACKFILL_COLLECTION_ORDER,
    BACKFILL_LEASE_TTL_MS,
    buildSyncFeedStatus,
    deferSyncEntityWrite,
    drainDeferredSyncTriggers,
    handleBackfillSyncFeed,
    handleSyncEntityWrite,
    InMemorySyncFeedDocumentReader,
    InMemorySyncFeedFirestore,
    normalizeSyncFeedState,
    runProductionBackfillSyncFeed,
    SYNC_FEED_ALLOWLIST,
} from './syncEventFeed';

describe('sync event feed (pure handlers)', () => {
    it('SCN-FUNC-001 allowlist contains utility_models', () => {
        expect(SYNC_FEED_ALLOWLIST).to.include('utility_models');
    });

    it('SCN-FUNC-001b allowlist contains message_inference_telemetry', () => {
        expect(SYNC_FEED_ALLOWLIST).to.include('message_inference_telemetry');
    });

    it('SCN-FUNC-001c allowlist contains live_voice_providers', () => {
        expect(SYNC_FEED_ALLOWLIST).to.include('live_voice_providers');
    });

    it('upsert trigger writes a monotonic sync event', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta.nextSequence = 0;
        store.documents.set('users/alice/chats/chat-1', {
            updated_at: 1700000001000,
            _sync_device_id: 'device-a',
            _sync_client_mutation_id: 'mutation-1',
        });

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-1',
            after: store.documents.get('users/alice/chats/chat-1'),
        });

        expect(store.syncEvents[0].sequence).to.equal(1);
        expect(store.syncEvents[0].operation).to.equal('upsert');
        expect(store.syncEvents[0].collectionPath).to.equal('chats');
        expect(store.syncEvents[0].entityId).to.equal('chat-1');
        expect(store.syncEvents[0].deviceId).to.equal('device-a');
        expect(store.syncEvents[0].clientMutationId).to.equal('mutation-1');
        expect(store.syncMeta.nextSequence).to.equal(1);
    });

    it('SCN-FUNC-002 duplicate trigger event ID writes no duplicate event', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncEvents.push(syncEvent({ sequence: 1, triggerEventId: 'event-1' }));
        store.processedEvents.set('hash-event-1', 1);
        store.syncMeta.nextSequence = 1;

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-1',
        });

        expect(store.syncEvents).to.have.length(1);
        expect(store.syncMeta.nextSequence).to.equal(1);
    });

    it('SCN-FUNC-003 stale delete after recreate does not emit destructive delete', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.documents.set('users/alice/messages/message-1', { updated_at: 1700000002000 });

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'messages',
            entityId: 'message-1',
            triggerEventId: 'event-delete',
            before: { updated_at: 1700000001000 },
            after: null,
        });

        expect(store.syncEvents[0].operation).to.equal('upsert');
        expect(store.syncEvents[0].sourceUpdatedAt).to.equal(1700000002000);
        expect(store.syncEvents[0].sourceExists).to.equal(true);
    });

    it('SCN-FUNC-004 non-allowlisted collection is ignored', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta.nextSequence = 4;

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'sync_events',
            entityId: '00000000000000000004',
            triggerEventId: 'event-sync-event',
        });

        expect(store.syncEvents).to.have.length(0);
        expect(store.syncMeta.nextSequence).to.equal(4);
    });

    it('upsert sequencing uses current source metadata instead of stale trigger data', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.documents.set('users/alice/chats/chat-1', {
            updated_at: 1700000002000,
            _sync_device_id: 'device-current',
            _sync_client_mutation_id: 'mutation-current',
        });

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-stale-upsert',
            after: {
                updated_at: 1700000001000,
                _sync_device_id: 'device-stale',
                _sync_client_mutation_id: 'mutation-stale',
            },
        });

        expect(store.syncEvents[0].sourceUpdatedAt).to.equal(1700000002000);
        expect(store.syncEvents[0].deviceId).to.equal('device-current');
        expect(store.syncEvents[0].clientMutationId).to.equal('mutation-current');
    });

    it('SCN-PURGE-002 chat purge emits remote delete events for other devices', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta.nextSequence = 11;

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-delete-chat-1',
            before: {},
            after: null,
        });

        expect(store.syncEvents[0].sequence).to.equal(12);
        expect(store.syncEvents[0].operation).to.equal('delete');
        expect(store.syncEvents[0].collectionPath).to.equal('chats');
        expect(store.syncEvents[0].entityId).to.equal('chat-1');
    });

    it('SCN-BACKFILL-001 backfill emits dependency-ordered baseline events', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta = normalizeSyncFeedState({ feedInitialized: false, nextSequence: 0 });
        store.documents.set('users/alice/chats/chat-1', { updated_at: 1700000001000 });
        store.documents.set('users/alice/messages/message-1', {
            updated_at: 1700000001000,
            chat_id: 'chat-1',
        });
        store.documents.set('users/alice/message_files/file-1', {
            updated_at: 1700000001000,
            message_id: 'message-1',
            chat_id: 'chat-1',
        });

        const result = await handleBackfillSyncFeed(
            store,
            new InMemorySyncFeedDocumentReader(store),
            'alice',
            1700000002000,
        );

        expect(result.status).to.equal('initialized');
        expect(result.eventsWritten).to.equal(3);
        expect(store.syncEvents[0].collectionPath).to.equal('chats');
        expect(store.syncEvents[1].collectionPath).to.equal('messages');
        expect(store.syncEvents[2].collectionPath).to.equal('message_files');
        expect(store.syncMeta.feedInitialized).to.equal(true);
        expect(store.syncMeta.backfilledAtMillis).to.equal(1700000002000);
    });

    it('SCN-BACKFILL-003 migration marks feed initialized when events already exist', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta = normalizeSyncFeedState({
            feedInitialized: false,
            nextSequence: 79,
        });
        store.syncEvents.push(syncEvent({ sequence: 1, triggerEventId: 'evt-1' }));

        const result = await handleBackfillSyncFeed(
            store,
            new InMemorySyncFeedDocumentReader(store),
            'alice',
            1700000002000,
        );

        expect(result.status).to.equal('initialized');
        expect(result.eventsWritten).to.equal(0);
        expect(result.nextSequence).to.equal(79);
        expect(store.syncMeta.feedInitialized).to.equal(true);
        expect(store.syncEvents).to.have.length(1);
    });

    it('SCN-BACKFILL-002 backfill is idempotent after feedInitialized is true', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta = normalizeSyncFeedState({
            feedInitialized: true,
            nextSequence: 8,
        });
        store.documents.set('users/alice/chats/chat-1', { updated_at: 1700000001000 });

        const result = await handleBackfillSyncFeed(
            store,
            new InMemorySyncFeedDocumentReader(store),
            'alice',
        );

        expect(result.status).to.equal('already_initialized');
        expect(result.eventsWritten).to.equal(0);
        expect(result.nextSequence).to.equal(8);
        expect(store.syncEvents).to.have.length(0);
    });

    it('buildSyncFeedStatus normalizes feed metadata defaults', () => {
        const status = buildSyncFeedStatus(normalizeSyncFeedState({ nextSequence: 12 }));
        expect(status.nextSequence).to.equal(12);
        expect(status.feedInitialized).to.equal(false);
        expect(status.feedEpoch).to.equal(1);
        expect(status.oldestRetainedSequence).to.equal(1);
        expect(status.schemaVersion).to.equal(1);
    });

    it('BACKFILL_COLLECTION_ORDER only contains allowlisted collections', () => {
        for (const collectionPath of BACKFILL_COLLECTION_ORDER) {
            expect(SYNC_FEED_ALLOWLIST).to.include(collectionPath);
        }
    });

    it('BACKFILL_COLLECTION_ORDER matches Kotlin FirestoreSyncCollectionOrder.reconciliationOrder', () => {
        const kotlinOrderPath = path.resolve(
            __dirname,
            '../../core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/remote/firestore/FirestoreSyncCollectionOrder.kt',
        );
        const kotlinSource = fs.readFileSync(kotlinOrderPath, 'utf8');
        const listMatch = kotlinSource.match(/listOf\(([\s\S]*?)\)/);
        expect(listMatch, 'Could not find listOf(...) in FirestoreSyncCollectionOrder.kt').to.not.equal(null);
        const kotlinOrder = Array.from(listMatch![1].matchAll(/"([^"]+)"/g)).map((m) => m[1]);

        expect(BACKFILL_COLLECTION_ORDER).to.deep.equal(kotlinOrder);
        expect(BACKFILL_COLLECTION_ORDER.indexOf('api_keys')).to.equal(
            BACKFILL_COLLECTION_ORDER.indexOf('api_credentials') + 1,
        );
    });

    it('SCN-MUT-001 function without idempotency creates duplicate sequences and fails', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.syncMeta.nextSequence = 0;

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-dup',
        });
        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-dup',
        });

        expect(store.syncEvents).to.have.length(1);
        expect(store.syncEvents[0].triggerEventId).to.equal('event-dup');
        expect(store.syncMeta.nextSequence).to.equal(1);
    });
});

describe('sync event feed entitlement exclusion', () => {
    it('entitlement writes emit zero sync events', async () => {
        const store = new InMemorySyncFeedFirestore();

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'entitlement',
            entityId: 'stripe',
            triggerEventId: 'event-entitlement-stripe',
            after: { active: true },
        });

        expect(store.syncEvents).to.have.length(0);
        expect(store.syncMeta.nextSequence).to.equal(0);
    });

    it('allowlisted write emits exactly one sync event (entitlement control)', async () => {
        const store = new InMemorySyncFeedFirestore();

        await handleSyncEntityWrite(store, {
            uid: 'alice',
            collectionPath: 'chats',
            entityId: 'chat-1',
            triggerEventId: 'event-control',
            after: { updated_at: 1700000001000 },
        });

        expect(store.syncEvents).to.have.length(1);
        expect(store.syncMeta.nextSequence).to.equal(1);
    });
});

interface FakePaginatedFirestoreState {
    docs: Map<string, Record<string, unknown>>;
    maxSingleQueryLimitSeen: number;
    queryCount: number;
    batchCommitCount: number;
    throwOnCollection?: string;
    onBeforeFinalize?: () => void;
}

function createFakePaginatedFirestore(
    state: FakePaginatedFirestoreState,
): admin.firestore.Firestore {
    const applyWrite = (path: string, data: Record<string, unknown>, merge?: boolean) => {
        const prev = merge ? (state.docs.get(path) ?? {}) : {};
        state.docs.set(path, { ...prev, ...data });
    };

    const buildQuery = (
        collectionPath: string,
        limitCount?: number,
        afterDocId?: string,
    ): unknown => ({
        orderBy: () => buildQuery(collectionPath, limitCount, afterDocId),
        limit: (n: number) => buildQuery(collectionPath, n, afterDocId),
        startAfter: (docId: string) => buildQuery(collectionPath, limitCount, docId),
        get: async () => {
            state.queryCount += 1;
            if (state.throwOnCollection && collectionPath.endsWith(`/${state.throwOnCollection}`)) {
                throw new Error('simulated firestore scan failure');
            }
            if (limitCount !== undefined) {
                state.maxSingleQueryLimitSeen = Math.max(state.maxSingleQueryLimitSeen, limitCount);
            }
            const prefix = `${collectionPath}/`;
            const entries = Array.from(state.docs.entries())
                .filter(([path]) => path.startsWith(prefix))
                .map(([path, data]) => ({
                    id: path.substring(prefix.length),
                    data,
                }))
                .filter((entry) => !entry.id.includes('/'))
                .sort((a, b) => a.id.localeCompare(b.id));
            const filtered =
                afterDocId === undefined
                    ? entries
                    : entries.filter((entry) => entry.id.localeCompare(afterDocId) > 0);
            const sliced =
                limitCount === undefined ? filtered : filtered.slice(0, limitCount);
            return {
                docs: sliced.map((entry) => ({
                    id: entry.id,
                    data: () => entry.data,
                })),
            };
        },
    });

    return {
        doc: (path: string) => ({
            path,
            get: async () => {
                const d = state.docs.get(path);
                return { exists: d !== undefined, data: () => d };
            },
            set: async (data: Record<string, unknown>, opts?: { merge?: boolean }) => {
                applyWrite(path, data, opts?.merge);
            },
        }),
        collection: (collectionPath: string) => buildQuery(collectionPath),
        batch: () => {
            const ops: Array<{
                path: string;
                data: Record<string, unknown>;
                merge?: boolean;
            }> = [];
            return {
                set: (
                    ref: { path: string },
                    data: Record<string, unknown>,
                    opts?: { merge?: boolean },
                ) => {
                    ops.push({ path: ref.path, data, merge: opts?.merge });
                },
                commit: async () => {
                    state.batchCommitCount += 1;
                    for (const op of ops) {
                        applyWrite(op.path, op.data, op.merge);
                    }
                },
            };
        },
        runTransaction: async <T>(fn: (tx: unknown) => Promise<T>): Promise<T> => {
            const pending: Array<{
                path: string;
                data?: Record<string, unknown>;
                merge?: boolean;
                deleted?: boolean;
            }> = [];
            const tx = {
                get: async (ref: { path: string }) => {
                    if (
                        state.onBeforeFinalize &&
                        ref.path.endsWith('/sync_meta/state') &&
                        state.batchCommitCount > 0
                    ) {
                        state.onBeforeFinalize();
                    }
                    const d = state.docs.get(ref.path);
                    return { exists: d !== undefined, data: () => d };
                },
                set: (
                    ref: { path: string },
                    data: Record<string, unknown>,
                    opts?: { merge?: boolean },
                ) => {
                    pending.push({ path: ref.path, data, merge: opts?.merge });
                },
                delete: (ref: { path: string }) => {
                    pending.push({ path: ref.path, deleted: true });
                },
            };
            const result = await fn(tx);
            for (const op of pending) {
                if (op.deleted) {
                    state.docs.delete(op.path);
                } else if (op.data) {
                    applyWrite(op.path, op.data, op.merge);
                }
            }
            return result;
        },
    } as unknown as admin.firestore.Firestore;
}

describe('runProductionBackfillSyncFeed lease & pagination (ENC-355)', () => {
    it('rejects concurrent backfill while lease is active', async () => {
        const state: FakePaginatedFirestoreState = {
            docs: new Map([
                [
                    'users/alice/sync_meta/state',
                    {
                        nextSequence: 0,
                        schemaVersion: 1,
                        feedInitialized: false,
                        backfillInProgress: true,
                        backfillLeaseId: 'lease-other',
                        backfillLeaseExpiresAtMillis: 1_700_000_500_000,
                        updatedAtMillis: 1_700_000_000_000,
                    },
                ],
            ]),
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
        };
        const firestore = createFakePaginatedFirestore(state);

        let caught: unknown;
        try {
            await runProductionBackfillSyncFeed(firestore, 'alice', {
                nowMs: () => 1_700_000_100_000,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('aborted');
    });

    it('takes over expired lease and streams paginated batches without full unpaged .get()', async () => {
        const docs = new Map<string, Record<string, unknown>>();
        docs.set('users/alice/sync_meta/state', {
            nextSequence: 0,
            schemaVersion: 1,
            feedInitialized: false,
            backfillInProgress: true,
            backfillLeaseId: 'stale-lease',
            backfillLeaseExpiresAtMillis: 1_700_000_000_000 - BACKFILL_LEASE_TTL_MS,
            updatedAtMillis: 1_700_000_000_000 - BACKFILL_LEASE_TTL_MS,
        });
        for (let i = 1; i <= 5; i++) {
            docs.set(`users/alice/chats/chat-${i}`, { updated_at: 1000 + i });
        }
        docs.set('users/alice/messages/msg-1', { updated_at: 2001 });

        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
        };
        const firestore = createFakePaginatedFirestore(state);

        const result = await runProductionBackfillSyncFeed(firestore, 'alice', {
            pageSize: 2,
            nowMs: () => 1_700_000_000_000,
            generateLeaseId: () => 'fresh-lease',
        });

        expect(result).to.deep.equal({
            status: 'initialized',
            eventsWritten: 6,
            nextSequence: 6,
        });
        expect(state.maxSingleQueryLimitSeen).to.equal(2);
        expect(state.batchCommitCount).to.be.greaterThan(2);
        const finalMeta = docs.get('users/alice/sync_meta/state');
        expect(finalMeta?.feedInitialized).to.equal(true);
        expect(finalMeta?.backfillInProgress).to.equal(false);
        expect(finalMeta?.backfillLeaseId).to.equal(null);
    });

    it('releases lease when streaming scan throws mid-backfill', async () => {
        const docs = new Map<string, Record<string, unknown>>();
        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
            throwOnCollection: 'messages',
        };
        const firestore = createFakePaginatedFirestore(state);

        let caught: unknown;
        try {
            await runProductionBackfillSyncFeed(firestore, 'alice', {
                pageSize: 2,
                nowMs: () => 1_700_000_000_000,
                generateLeaseId: () => 'lease-fail',
            });
        } catch (error) {
            caught = error;
        }
        expect((caught as Error).message).to.equal('simulated firestore scan failure');
        const meta = docs.get('users/alice/sync_meta/state');
        expect(meta?.feedInitialized).to.equal(false);
        expect(meta?.backfillInProgress).to.equal(false);
        expect(meta?.backfillLeaseId).to.equal(null);
    });

    it('aborts finalization cleanly if lease ownership changed before completion', async () => {
        const docs = new Map<string, Record<string, unknown>>();
        docs.set('users/alice/chats/chat-1', { updated_at: 1001 });
        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
            onBeforeFinalize: () => {
                const meta = docs.get('users/alice/sync_meta/state') ?? {};
                docs.set('users/alice/sync_meta/state', {
                    ...meta,
                    backfillLeaseId: 'hijacked-lease',
                });
            },
        };
        const firestore = createFakePaginatedFirestore(state);

        let caught: unknown;
        try {
            await runProductionBackfillSyncFeed(firestore, 'alice', {
                pageSize: 2,
                nowMs: () => 1_700_000_000_000,
                generateLeaseId: () => 'lease-lost',
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('aborted');
        expect(docs.get('users/alice/sync_meta/state')?.feedInitialized).to.equal(false);
    });

    it('rejects migrationOnly shortcut while an active backfill lease is held', async () => {
        const docs = new Map<string, Record<string, unknown>>([
            [
                'users/alice/sync_meta/state',
                {
                    nextSequence: 3,
                    schemaVersion: 1,
                    feedInitialized: false,
                    backfillInProgress: true,
                    backfillLeaseId: 'lease-active',
                    backfillLeaseExpiresAtMillis: 1_700_000_500_000,
                    updatedAtMillis: 1_700_000_000_000,
                },
            ],
        ]);
        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
        };
        const firestore = createFakePaginatedFirestore(state);

        let caught: unknown;
        try {
            await runProductionBackfillSyncFeed(firestore, 'alice', {
                migrationOnly: true,
                nowMs: () => 1_700_000_100_000,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('aborted');
        expect(docs.get('users/alice/sync_meta/state')?.backfillLeaseId).to.equal('lease-active');
        expect(docs.get('users/alice/sync_meta/state')?.feedInitialized).to.equal(false);
    });

    it('aborts finalization if nextSequence mutated concurrently during backfill', async () => {
        const docs = new Map<string, Record<string, unknown>>();
        docs.set('users/alice/chats/chat-1', { updated_at: 1001 });
        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
            onBeforeFinalize: () => {
                const meta = docs.get('users/alice/sync_meta/state') ?? {};
                docs.set('users/alice/sync_meta/state', {
                    ...meta,
                    nextSequence: 99,
                });
            },
        };
        const firestore = createFakePaginatedFirestore(state);

        let caught: unknown;
        try {
            await runProductionBackfillSyncFeed(firestore, 'alice', {
                pageSize: 2,
                nowMs: () => 1_700_000_000_000,
                generateLeaseId: () => 'lease-cas',
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(functions.https.HttpsError);
        expect((caught as functions.https.HttpsError).code).to.equal('aborted');
        expect(docs.get('users/alice/sync_meta/state')?.nextSequence).to.equal(99);
    });

    it('InMemorySyncFeedDocumentReader supports paginated listCollectionPage', async () => {
        const store = new InMemorySyncFeedFirestore();
        store.documents.set('users/alice/chats/chat-c', { updated_at: 3 });
        store.documents.set('users/alice/chats/chat-a', { updated_at: 1 });
        store.documents.set('users/alice/chats/chat-b', { updated_at: 2 });
        const reader = new InMemorySyncFeedDocumentReader(store);

        const page1 = await reader.listCollectionPage('alice', 'chats', 2);
        expect(page1.map((d) => d.entityId)).to.deep.equal(['chat-a', 'chat-b']);

        const page2 = await reader.listCollectionPage('alice', 'chats', 2, 'chat-b');
        expect(page2.map((d) => d.entityId)).to.deep.equal(['chat-c']);
    });
});

function syncEvent(overrides: Partial<ReturnType<typeof baseSyncEvent>>): ReturnType<typeof baseSyncEvent> {
    return {
        ...baseSyncEvent(),
        ...overrides,
    };
}

function baseSyncEvent() {
    return {
        sequence: 1,
        schemaVersion: 1 as const,
        operation: 'upsert' as const,
        collectionPath: 'chats',
        entityType: 'chat',
        entityId: 'chat-1',
        entityPath: 'users/alice/chats/chat-1',
        sourceExists: true,
        sourceUpdatedAt: 1700000001000,
        sourceDeleted: false,
        deviceId: null,
        clientMutationId: null,
        triggerEventId: 'event-1',
        emittedAtMillis: 1700000001001,
    };
}

describe("sync feed deferred triggers during backfill (ENC-638)", () => {
    it("defers idempotently and drains in arrival order exactly once", async () => {
        const store = new InMemorySyncFeedFirestore();
        store.documents.set("users/alice/chats/chat-1", { updated_at: 100 });
        store.documents.set("users/alice/chats/chat-2", { updated_at: 200 });
        const first = {
            uid: "alice",
            collectionPath: "chats",
            entityId: "chat-1",
            triggerEventId: "evt-1",
            before: null,
            after: { updated_at: 100 },
            deferredAtMillis: 1000,
        };
        expect(deferSyncEntityWrite(store, first)).to.equal(true);
        expect(deferSyncEntityWrite(store, first)).to.equal(false);
        expect(deferSyncEntityWrite(store, {
            uid: "alice",
            collectionPath: "chats",
            entityId: "chat-2",
            triggerEventId: "evt-2",
            before: null,
            after: { updated_at: 200 },
            deferredAtMillis: 2000,
        })).to.equal(true);

        const drained = await drainDeferredSyncTriggers(store);

        expect(drained).to.equal(2);
        expect(store.syncEvents.map((e) => e.entityId)).to.deep.equal(["chat-1", "chat-2"]);
        expect(store.syncEvents.map((e) => e.sequence)).to.deep.equal([1, 2]);
        expect(store.deferredTriggers.size).to.equal(0);
        expect(await drainDeferredSyncTriggers(store)).to.equal(0);
    });

    it("pure backfill replays deferred writes after the baseline", async () => {
        const store = new InMemorySyncFeedFirestore();
        store.documents.set("users/alice/chats/chat-1", { updated_at: 100 });
        // chat-2 was written after the chats scan reached chat-1; its trigger
        // deferred instead of throwing so the event is not lost.
        store.documents.set("users/alice/chats/chat-2", { updated_at: 200 });
        deferSyncEntityWrite(store, {
            uid: "alice",
            collectionPath: "chats",
            entityId: "chat-2",
            triggerEventId: "evt-raced",
            before: null,
            after: { updated_at: 200 },
            deferredAtMillis: 1500,
        });
        const reader = new InMemorySyncFeedDocumentReader(store);
        // Reader without chat-2 simulates the scan having already passed it.
        const scannedReader = {
            listCollectionPage: async (
                uid: string,
                collectionPath: string,
                pageSize?: number,
                startAfterDocId?: string,
            ) => {
                const page = await reader.listCollectionPage(uid, collectionPath, pageSize, startAfterDocId);
                return page.filter((d) => d.entityId !== "chat-2");
            },
            listCollectionDocuments: async (uid: string, collectionPath: string) => {
                const docs = await reader.listCollectionDocuments(uid, collectionPath);
                return docs.filter((d) => d.entityId !== "chat-2");
            },
        };

        const result = await handleBackfillSyncFeed(store, scannedReader, "alice", 1_700_000_000_000);

        expect(result.eventsWritten).to.equal(2);
        expect(store.syncEvents.map((e) => e.entityId)).to.deep.equal(["chat-1", "chat-2"]);
        expect(store.syncEvents.map((e) => e.sequence)).to.deep.equal([1, 2]);
        expect(store.syncMeta.feedInitialized).to.equal(true);
        expect(store.syncMeta.nextSequence).to.equal(2);
    });

    it("production backfill drains deferred triggers written during the lease", async () => {
        const docs = new Map<string, Record<string, unknown>>();
        docs.set("users/alice/sync_meta/state", {
            nextSequence: 0,
            schemaVersion: 1,
            feedInitialized: false,
            updatedAtMillis: 1_700_000_000_000,
        });
        docs.set("users/alice/chats/chat-1", { updated_at: 100 });
        docs.set("users/alice/chats/chat-2", { updated_at: 200 });
        // chat-3 was created after the chats scan passed it; its trigger found
        // the lease active and parked this deferred document instead of throwing.
        docs.set("users/alice/chats/chat-3", { updated_at: 300 });
        docs.set("users/alice/sync_deferred_triggers/hash-evt-raced", {
            uid: "alice",
            collectionPath: "chats",
            entityId: "chat-3",
            triggerEventId: "evt-raced",
            before: null,
            after: { updated_at: 300 },
            deferredAtMillis: 1_700_000_000_500,
        });
        const state: FakePaginatedFirestoreState = {
            docs,
            maxSingleQueryLimitSeen: 0,
            queryCount: 0,
            batchCommitCount: 0,
        };
        const firestore = createFakePaginatedFirestore(state);

        const result = await runProductionBackfillSyncFeed(firestore, "alice", {
            nowMs: () => 1_700_000_001_000,
            generateLeaseId: () => "lease-drain",
        });

        expect(result.eventsWritten).to.equal(4);
        expect(result.nextSequence).to.equal(4);
        expect(docs.has("users/alice/sync_deferred_triggers/hash-evt-raced")).to.equal(false);
        const drainedEvent = docs.get("users/alice/sync_events/00000000000000000004");
        expect(drainedEvent?.entityId).to.equal("chat-3");
        expect(docs.get("users/alice/sync_meta/state")?.nextSequence).to.equal(4);
        expect(docs.get("users/alice/sync_meta/state")?.feedInitialized).to.equal(true);
    });
});
