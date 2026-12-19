import * as admin from 'firebase-admin';
import { CallableRequest, onCall } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from './coreFunctionsRuntime';
import { assertUserEntitled } from './entitlement/assertEntitled';
import {
    BACKFILL_SYNC_FEED_RATE_LIMIT,
    requireGuardedCallerV2,
} from './security/callableGuard';
import {
    BackfillSyncFeedResult,
    runProductionBackfillSyncFeed,
} from './syncEventFeed';

export const backfillSyncFeedCallOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
};

export interface BackfillSyncFeedRequest {
    migrationOnly?: unknown;
}

export interface BackfillSyncFeedCallableDeps {
    assertEntitled: (uid: string) => Promise<void>;
    runBackfill: (
        uid: string,
        options: { migrationOnly: boolean },
    ) => Promise<BackfillSyncFeedResult>;
}

function defaultBackfillSyncFeedCallableDeps(): BackfillSyncFeedCallableDeps {
    return {
        assertEntitled: assertUserEntitled,
        runBackfill: (uid, options) =>
            runProductionBackfillSyncFeed(admin.firestore(), uid, options),
    };
}

export async function runBackfillSyncFeedCallable(
    req: CallableRequest<BackfillSyncFeedRequest>,
    deps: BackfillSyncFeedCallableDeps,
): Promise<BackfillSyncFeedResult> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in.',
        beforeRateLimit: (callerUid) => deps.assertEntitled(callerUid),
        rateLimitPolicy: BACKFILL_SYNC_FEED_RATE_LIMIT,
    });
    const migrationOnly = req.data?.migrationOnly === true;
    return deps.runBackfill(uid, { migrationOnly });
}

export const backfillSyncFeedCallable = onCall<BackfillSyncFeedRequest>(
    backfillSyncFeedCallOptions,
    (req) => runBackfillSyncFeedCallable(req, defaultBackfillSyncFeedCallableDeps()),
);
