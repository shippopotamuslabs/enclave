import * as logger from 'firebase-functions/logger';
import { CallableRequest, HttpsError, onCall } from 'firebase-functions/v2/https';
import { CORE_FUNCTIONS_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    CHECK_ENTITLEMENT_RATE_LIMIT,
    requireGuardedCallerV2,
} from '../security/callableGuard';
import {
    EntitlementDocs,
    EntitlementVerdict,
    getEntitlementDocs,
    resolveEntitlementVerdict,
} from './assertEntitled';

export const checkEntitlementCallOptions = {
    region: 'us-central1',
    serviceAccount: CORE_FUNCTIONS_SERVICE_ACCOUNT,
};

export interface CheckEntitlementResponse extends EntitlementVerdict {
    checkedAtMillis: number;
}

export interface CheckEntitlementFailureLog {
    fn: 'checkEntitlement';
    uid: string;
    code: string;
}

export interface CheckEntitlementDeps {
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
    logFailure: (entry: CheckEntitlementFailureLog) => void;
}

function defaultCheckEntitlementDeps(): CheckEntitlementDeps {
    return {
        getEntitlementDocs,
        nowMs: () => Date.now(),
        logFailure: (entry) => logger.error('checkEntitlement failed', entry),
    };
}

function errorCodeOf(error: unknown): string {
    if (typeof error === 'object' && error !== null && 'code' in error) {
        const raw = (error as { code?: unknown }).code;
        if (raw !== undefined && raw !== null && String(raw).length > 0) {
            return String(raw);
        }
    }
    return 'internal';
}

export async function runCheckEntitlement(
    req: CallableRequest<unknown>,
    deps: CheckEntitlementDeps,
): Promise<CheckEntitlementResponse> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to check entitlement.',
        rateLimitPolicy: CHECK_ENTITLEMENT_RATE_LIMIT,
    });
    const nowMs = deps.nowMs();
    try {
        const docs = await deps.getEntitlementDocs(uid);
        return {
            ...resolveEntitlementVerdict(docs, nowMs),
            checkedAtMillis: nowMs,
        };
    } catch (error) {
        if (error instanceof HttpsError) {
            throw error;
        }
        deps.logFailure({ fn: 'checkEntitlement', uid, code: errorCodeOf(error) });
        throw new HttpsError('internal', 'Unable to check entitlement.');
    }
}

export const checkEntitlement = onCall<unknown>(
    checkEntitlementCallOptions,
    (req) => runCheckEntitlement(req, defaultCheckEntitlementDeps()),
);
