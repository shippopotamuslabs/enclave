import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import {
    assertUserEntitled,
    ENTITLEMENT_REQUIRED_MESSAGE,
    EntitlementDocs,
    getEntitlementDocs,
} from '../entitlement/assertEntitled';
import {
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyGateRejection,
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    httpErrorCode,
    parseBearerToken,
    rejectGateRejection,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { resolveAllowance } from './plans';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';
import {
    computeRemainingMicroUsd,
    UsageLedgerRepository,
    usdToMicro,
} from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';

/**
 * ENC-1155: user-authed monthly Provided-usage summary for the Android
 * usage sheet. Unlike `usageLedgerApi` (Google OIDC caller-assertion for
 * the CAC client, uid taken from the body), this endpoint takes the uid
 * only from a revocation-checked Firebase ID token — the same verifier
 * `inferenceProxy` uses — so a caller can only ever read its own ledger
 * summary. Entitlement is asserted with the proxy's gate (`assertUser-
 * Entitled`), the call shares the proxy rate-limit bucket, and the
 * allowance/period come from `resolveAllowance` over entitlement docs.
 * The Tokens/Compute split is the ledger summary's settled micro-USD
 * per kind (`settledTokensMicroUsd` / `settledComputeMicroUsd`), the
 * distinction `usageLedger.ts` already maintains; token counts are not
 * aggregated in the summary and are not invented here.
 */
export interface ProvidedUsageDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    repo: Pick<UsageLedgerRepository, 'getSummary'>;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
}

export async function handleProvidedUsageRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedUsageDeps,
): Promise<void> {
    if (req.method !== 'GET') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    // This endpoint keeps its hand-rolled verify -> entitle ->
    // rate-limit sequence (not runHttpProxyGate): the gate rethrows
    // unexpected entitlement/rate-limit errors bare, losing the
    // stage and uid this endpoint's distinct 500 log lines carry.
    // Refusals still go through rejectGateRejection, so they log
    // reason/authErrorCode exactly like the other proxies (ENC-1327).
    const reject = (gate: HttpProxyGateRejection): void =>
        rejectGateRejection(
            res,
            gate,
            {
                unauthenticated: 'User must be logged in to view usage.',
                'permission-denied': ENTITLEMENT_REQUIRED_MESSAGE,
                'resource-exhausted': 'Usage check rate limit exceeded. Please try again later.',
            },
            { log: (fields) => logger.warn('provided usage: gate rejected', fields) },
        );
    const authorization = req.headers.authorization;
    const idToken = parseBearerToken(Array.isArray(authorization) ? authorization[0] : authorization);
    if (idToken === null) {
        reject({ ok: false, code: 'unauthenticated', reason: 'missing_bearer' });
        return;
    }
    let uid: string;
    try {
        uid = (await deps.verifyIdToken(idToken)).uid;
    } catch (error) {
        const authErrorCode = httpErrorCode(error);
        reject({
            ok: false,
            code: 'unauthenticated',
            reason: 'verify_failed',
            ...(typeof authErrorCode === 'string' && authErrorCode.length > 0
                ? { authErrorCode }
                : {}),
        });
        return;
    }
    try {
        await deps.assertEntitled(uid);
    } catch (error) {
        if (httpErrorCode(error) === 'permission-denied') {
            reject({ ok: false, code: 'permission-denied' });
        } else {
            logger.error('provided usage: entitlement assert failed', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
        }
        return;
    }
    const nowMs = deps.nowMs();
    try {
        await deps.rateLimiter.assertAndRecord(uid, nowMs);
    } catch (error) {
        if (httpErrorCode(error) === 'resource-exhausted') {
            reject({ ok: false, code: 'resource-exhausted' });
        } else {
            logger.error('provided usage: rate limit failed', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
        }
        return;
    }
    try {
        const docs = await deps.getEntitlementDocs(uid);
        const resolved = resolveAllowance(docs, nowMs);
        if (!resolved) {
            // Entitled but no finite allowance period (e.g. a Stripe doc
            // without expiry): fail closed like the proxy's meter.
            logger.warn('provided usage: allowance unresolved', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        const summary = await deps.repo.getSummary(uid, resolved.periodKey);
        const settledTokensMicroUsd = summary?.settledTokensMicroUsd ?? 0;
        const settledComputeMicroUsd = summary?.settledComputeMicroUsd ?? 0;
        const reservedTokensMicroUsd = summary?.reservedTokensMicroUsd ?? 0;
        const reservedComputeMicroUsd = summary?.reservedComputeMicroUsd ?? 0;
        const allowanceMicroUsd = usdToMicro(resolved.allowanceUsd);
        const remainingMicroUsd = computeRemainingMicroUsd({
            allowanceMicroUsd,
            settledTokensMicroUsd,
            settledComputeMicroUsd,
            reservedTokensMicroUsd,
            reservedComputeMicroUsd,
        });
        res.status(200).json({
            ok: true,
            periodKey: resolved.periodKey,
            planKey: resolved.planKey,
            allowanceMicroUsd,
            settledTokensMicroUsd,
            settledComputeMicroUsd,
            reservedTokensMicroUsd,
            reservedComputeMicroUsd,
            remainingMicroUsd,
            periodEndMillis: resolved.periodEndMillis,
        });
    } catch (error) {
        logger.error('provided usage: summary failed', { uid });
        void error;
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

function defaultProvidedUsageDeps(): ProvidedUsageDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: (uid) => assertUserEntitled(uid),
        rateLimiter: {
            assertAndRecord: (uid, nowMs) =>
                enforceCallableRateLimit(uid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        repo: createFirestoreUsageLedgerRepository(admin.firestore()),
        getEntitlementDocs,
        nowMs: () => Date.now(),
    };
}

// Same dedicated identity as the ledger API: this endpoint only reads
// the caller's usage summary + entitlement docs. The SA also requires
// roles/firebaseauth.viewer (granted 2026-12-22, alongside the proxy SA)
// because verifyIdTokenRevocationChecked performs an authenticated
// Firebase Auth lookup; roles/datastore.user alone made every
// revocation check fail closed.
export const providedUsage = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
    },
    async (req, res) => {
        await handleProvidedUsageRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedUsageDeps(),
        );
    },
);
