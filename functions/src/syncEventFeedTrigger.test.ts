import { expect } from 'chai';
import 'mocha';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    handleSyncEntityWrite,
    InMemorySyncFeedFirestore,
} from './syncEventFeed';
import {
    buildSyncEntityWriteTriggerInput,
    handleSyncEntityWriteTrigger,
    handleSyncEntityWriteTriggerOptions,
    SyncEntityWriteEventLike,
    SyncEntityWriteSnapshotLike,
} from './syncEventFeedTrigger';

function existingSnapshot(data: Record<string, unknown>): SyncEntityWriteSnapshotLike {
    return { exists: true, data: () => data };
}

function missingSnapshot(): SyncEntityWriteSnapshotLike {
    return { exists: false, data: () => undefined };
}

function makeEvent(overrides: Partial<SyncEntityWriteEventLike>): SyncEntityWriteEventLike {
    return {
        id: 'evt-slice7',
        params: { uid: 'alice', collectionPath: 'chats', entityId: 'chat-1' },
        data: {
            before: existingSnapshot({ updated_at: 1700000001000 }),
            after: existingSnapshot({ updated_at: 1700000002000 }),
        },
        ...overrides,
    };
}

describe('handleSyncEntityWriteTrigger wrapper (Gen 2, ENC-1036 slice 7)', () => {
    it('pins the core service account, region, and document path in the options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(handleSyncEntityWriteTriggerOptions.serviceAccount).to.equal(
            CORE_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(handleSyncEntityWriteTriggerOptions.region).to.equal('us-central1');
        expect(handleSyncEntityWriteTriggerOptions.document).to.equal(
            'users/{uid}/{collectionPath}/{entityId}',
        );
        expect(handleSyncEntityWriteTrigger).to.be.a('function');
    });

    it('maps a create edge (before absent) to a null before with params and event id', async () => {
        const input = buildSyncEntityWriteTriggerInput(
            makeEvent({ data: { before: undefined, after: existingSnapshot({ updated_at: 5 }) } }),
        );

        expect(input).to.not.equal(null);
        expect(input!.uid).to.equal('alice');
        expect(input!.collectionPath).to.equal('chats');
        expect(input!.entityId).to.equal('chat-1');
        expect(input!.triggerEventId).to.equal('evt-slice7');
        expect(input!.before).to.equal(null);
        expect(input!.after).to.deep.equal({ updated_at: 5 });

        const store = new InMemorySyncFeedFirestore();
        await handleSyncEntityWrite(store, input!);
        expect(store.syncEvents).to.have.lengthOf(1);
        expect(store.syncEvents[0].operation).to.equal('upsert');
        expect(store.syncEvents[0].triggerEventId).to.equal('evt-slice7');
    });

    it('maps an update edge (both snapshots) to before and after data reaching the core', async () => {
        const input = buildSyncEntityWriteTriggerInput(makeEvent({}));

        expect(input).to.not.equal(null);
        expect(input!.before).to.deep.equal({ updated_at: 1700000001000 });
        expect(input!.after).to.deep.equal({ updated_at: 1700000002000 });
        expect(input!.triggerEventId).to.equal('evt-slice7');

        const store = new InMemorySyncFeedFirestore();
        await handleSyncEntityWrite(store, input!);
        expect(store.syncEvents).to.have.lengthOf(1);
        expect(store.syncEvents[0].operation).to.equal('upsert');
        expect(store.syncEvents[0].sourceUpdatedAt).to.equal(1700000002000);
    });

    it('maps a delete edge (after absent) to a null after with params and event id', async () => {
        const input = buildSyncEntityWriteTriggerInput(
            makeEvent({
                data: { before: existingSnapshot({ updated_at: 7 }), after: undefined },
            }),
        );

        expect(input).to.not.equal(null);
        expect(input!.uid).to.equal('alice');
        expect(input!.collectionPath).to.equal('chats');
        expect(input!.entityId).to.equal('chat-1');
        expect(input!.triggerEventId).to.equal('evt-slice7');
        expect(input!.before).to.deep.equal({ updated_at: 7 });
        expect(input!.after).to.equal(null);

        const store = new InMemorySyncFeedFirestore();
        await handleSyncEntityWrite(store, input!);
        expect(store.syncEvents).to.have.lengthOf(1);
        expect(store.syncEvents[0].operation).to.equal('delete');
        expect(store.syncEvents[0].sourceDeleted).to.equal(true);
    });

    it('maps non-existent snapshots to null on both edges', () => {
        const input = buildSyncEntityWriteTriggerInput(
            makeEvent({ data: { before: missingSnapshot(), after: missingSnapshot() } }),
        );

        expect(input).to.not.equal(null);
        expect(input!.before).to.equal(null);
        expect(input!.after).to.equal(null);
    });

    it('returns null for a collection outside the sync allowlist', () => {
        const input = buildSyncEntityWriteTriggerInput(
            makeEvent({
                params: { uid: 'alice', collectionPath: 'sync_events', entityId: 'evt-1' },
            }),
        );

        expect(input).to.equal(null);
    });
});
