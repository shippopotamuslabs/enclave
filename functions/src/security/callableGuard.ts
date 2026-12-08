import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';

export interface CallableRateLimitPolicy {
    bucket: string;
    windowMs: number;
    maxRequests: number;
}

export interface CallableRateLimiter {
    assertAndRecord(
        uid: string,
        policy: CallableRateLimitPolicy,
        nowMs?: number,
    ): Promise<void>;
}

const CLOCK_SKEW_TOLERANCE_MS = 60_000;
const RATE_LIMIT_WINDOW_MS = 60 * 60 * 1000;

export const MODEL_DOWNLOAD_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'mintModelDownloadUrl',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 60,
});

export const BACKFILL_SYNC_FEED_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'backfillSyncFeed',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 10,
});

export const CHECKOUT_SESSION_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'createCheckoutSession',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 15,
});

export const PORTAL_SESSION_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'createPortalSession',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 15,
});

export const DELETE_ACCOUNT_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'deleteUserAccount',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 5,
});

export const REBUILD_ROLLUPS_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'rebuildProviderDailyRollups',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 10,
});

/**
 * Enforces Firebase App Check when explicitly enabled via `ENFORCE_APP_CHECK=true`.
 *
 * Enclave is distributed exclusively via manual sideloading (never Google Play), so
 * Play Integrity attestation cannot be required by default on sideloaded APKs. Keep
 * App Check opt-in here and rely on Firebase Auth, server-side entitlement checks,
 * and per-uid rate limits as primary abuse controls unless an attestation provider
 * for sideloaded builds is configured.
 */
export function assertAppCheckIfEnforced(
    context: functions.https.CallableContext,
    env: NodeJS.ProcessEnv = process.env,
): void {
    if (env.ENFORCE_APP_CHECK === 'true' && !context.app) {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'App Check token required.',
        );
    }
}

function pruneWindow(timestamps: unknown, windowMs: number, nowMs: number): number[] {
    if (!Array.isArray(timestamps)) return [];
    return timestamps.filter(
        (ts): ts is number =>
            typeof ts === 'number' &&
            Number.isFinite(ts) &&
            ts <= nowMs + CLOCK_SKEW_TOLERANCE_MS &&
            nowMs - ts < windowMs,
    );
}

export class InMemoryCallableRateLimiter implements CallableRateLimiter {
    private readonly windows = new Map<string, number[]>();

    async assertAndRecord(
        uid: string,
        policy: CallableRateLimitPolicy,
        nowMs: number = Date.now(),
    ): Promise<void> {
        const key = `${uid}:${policy.bucket}`;
        const recent = pruneWindow(this.windows.get(key), policy.windowMs, nowMs);
        if (recent.length >= policy.maxRequests) {
            throw new functions.https.HttpsError(
                'resource-exhausted',
                'Rate limit exceeded. Please try again later.',
            );
        }
        this.windows.set(key, [...recent, nowMs]);
    }
}

export function createFirestoreCallableRateLimiter(
    firestore: admin.firestore.Firestore,
): CallableRateLimiter {
    return {
        async assertAndRecord(
            uid: string,
            policy: CallableRateLimitPolicy,
            nowMs: number = Date.now(),
        ): Promise<void> {
            const rateLimitRef = firestore.collection('callable_rate_limits').doc(uid);
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(rateLimitRef);
                const data = snap.exists
                    ? (snap.data() as { buckets?: Record<string, unknown> } | undefined)
                    : undefined;
                const existingBuckets = data?.buckets ?? {};
                const recent = pruneWindow(
                    existingBuckets[policy.bucket],
                    policy.windowMs,
                    nowMs,
                );
                if (recent.length >= policy.maxRequests) {
                    throw new functions.https.HttpsError(
                        'resource-exhausted',
                        'Rate limit exceeded. Please try again later.',
                    );
                }
                tx.set(
                    rateLimitRef,
                    {
                        buckets: {
                            ...existingBuckets,
                            [policy.bucket]: [...recent, nowMs],
                        },
                        updatedAt: nowMs,
                    },
                    { merge: true },
                );
            });
        },
    };
}

type CallableRateLimiterFactory = () => CallableRateLimiter;

let callableRateLimiterFactory: CallableRateLimiterFactory = () =>
    createFirestoreCallableRateLimiter(admin.firestore());

/** Test seam: swap the rate limiter used by production callables. */
export function setCallableRateLimiterFactory(factory: CallableRateLimiterFactory): void {
    callableRateLimiterFactory = factory;
}

export function resetCallableRateLimiterFactory(): void {
    callableRateLimiterFactory = () =>
        createFirestoreCallableRateLimiter(admin.firestore());
}

export async function enforceCallableRateLimit(
    uid: string,
    policy: CallableRateLimitPolicy,
    nowMs: number = Date.now(),
): Promise<void> {
    await callableRateLimiterFactory().assertAndRecord(uid, policy, nowMs);
}
