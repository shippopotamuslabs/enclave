import { expect } from 'chai';
import 'mocha';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import {
    InMemoryCallableRateLimiter,
    resetCallableRateLimiterFactory,
    setCallableRateLimiterFactory,
} from './security/callableGuard';
import { expectHttpsError, makeCallableRequest } from './sharedChatTestHelpers';
import {
    backfillSyncFeedCallable,
    backfillSyncFeedCallOptions,
    BackfillSyncFeedCallableDeps,
    BackfillSyncFeedRequest,
    runBackfillSyncFeedCallable,
} from './syncBackfillCallable';
import { BackfillSyncFeedResult } from './syncEventFeed';

const FAKE_RESULT: BackfillSyncFeedResult = {
    status: 'initialized',
    eventsWritten: 3,
    nextSequence: 42,
};

interface RecordedBackfill {
    uid: string;
    migrationOnly: boolean;
}

function makeDeps(
    overrides: Partial<BackfillSyncFeedCallableDeps> = {},
): { deps: BackfillSyncFeedCallableDeps; calls: RecordedBackfill[] } {
    const calls: RecordedBackfill[] = [];
    const deps: BackfillSyncFeedCallableDeps = {
        assertEntitled: async () => {},
        runBackfill: async (uid, options) => {
            calls.push({ uid, migrationOnly: options.migrationOnly });
            return FAKE_RESULT;
        },
        ...overrides,
    };
    return { deps, calls };
}

describe('backfillSyncFeedCallable boundary (Gen 2, ENC-1036 slice 3)', () => {
    beforeEach(() => {
        const limiter = new InMemoryCallableRateLimiter();
        setCallableRateLimiterFactory(() => limiter);
    });

    afterEach(() => {
        resetCallableRateLimiterFactory();
    });

    it('pins the core service account and region in the callable options', () => {
        expect(CORE_FUNCTIONS_SERVICE_ACCOUNT).to.equal(
            'enclave-functions-core@enclave-497101.iam.gserviceaccount.com',
        );
        expect(backfillSyncFeedCallOptions.serviceAccount).to.equal(
            CORE_FUNCTIONS_SERVICE_ACCOUNT,
        );
        expect(backfillSyncFeedCallOptions.region).to.equal('us-central1');
        expect(backfillSyncFeedCallable).to.be.a('function');
    });

    it('rejects unauthenticated callers', async () => {
        const { deps, calls } = makeDeps();
        await expectHttpsError(
            () =>
                runBackfillSyncFeedCallable(
                    makeCallableRequest<BackfillSyncFeedRequest>(null, {}),
                    deps,
                ),
            'unauthenticated',
            'User must be logged in.',
        );
        expect(calls).to.have.length(0);
    });

    it('passes migrationOnly=true through to the backfill seam for entitled callers', async () => {
        const entitledFor: string[] = [];
        const { deps, calls } = makeDeps({
            assertEntitled: async (uid) => {
                entitledFor.push(uid);
            },
        });
        const result = await runBackfillSyncFeedCallable(
            makeCallableRequest<BackfillSyncFeedRequest>('alice', { migrationOnly: true }),
            deps,
        );
        expect(result).to.deep.equal(FAKE_RESULT);
        expect(entitledFor).to.deep.equal(['alice']);
        expect(calls).to.deep.equal([{ uid: 'alice', migrationOnly: true }]);
    });

    it('passes migrationOnly=false when the flag is absent or not exactly true', async () => {
        const { deps, calls } = makeDeps();
        await runBackfillSyncFeedCallable(
            makeCallableRequest<BackfillSyncFeedRequest>('alice', {}),
            deps,
        );
        await runBackfillSyncFeedCallable(
            makeCallableRequest<BackfillSyncFeedRequest>('alice', { migrationOnly: false }),
            deps,
        );
        await runBackfillSyncFeedCallable(
            makeCallableRequest<BackfillSyncFeedRequest>('alice', { migrationOnly: 'yes' }),
            deps,
        );
        expect(calls).to.deep.equal([
            { uid: 'alice', migrationOnly: false },
            { uid: 'alice', migrationOnly: false },
            { uid: 'alice', migrationOnly: false },
        ]);
    });

    it('propagates an entitlement failure and never runs the backfill', async () => {
        const { deps, calls } = makeDeps({
            assertEntitled: async () => {
                const err = new Error('Enclave subscription required.') as Error & {
                    code?: string;
                };
                err.code = 'permission-denied';
                throw err;
            },
        });
        await expectHttpsError(
            () =>
                runBackfillSyncFeedCallable(
                    makeCallableRequest<BackfillSyncFeedRequest>('alice', {}),
                    deps,
                ),
            'permission-denied',
            'Enclave subscription required.',
        );
        expect(calls).to.have.length(0);
    });
});
