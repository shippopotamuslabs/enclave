import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { HttpsError as HttpsErrorV2 } from 'firebase-functions/v2/https';

export interface CallableRateLimitPolicy {
    bucket: string;
    windowMs: number;
    maxRequests: number;
    errorMessage?: string;
}

export interface CallableRateLimiter {
    assertAndRecord(
        uid: string,
        policy: CallableRateLimitPolicy,
        nowMs?: number,
    ): Promise<void>;
    /** Records `count` additional attempts in one transaction, when supported. */
    recordAttempts?(
        uid: string,
        policy: CallableRateLimitPolicy,
        count: number,
        nowMs?: number,
    ): Promise<void>;
}

const CLOCK_SKEW_TOLERANCE_MS = 60_000;
const RATE_LIMIT_WINDOW_MS = 60 * 60 * 1000;
export const CALLABLE_RATE_LIMITS_COLLECTION = 'callable_rate_limits';

export const GEMMA_DOWNLOAD_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'resolveGemmaDownloadUrl',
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

export const OTEL_PROXY_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'otelProxy',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 600,
    errorMessage: 'Telemetry upload rate limit exceeded. Please try again later.',
});

export const KEY_PROVISIONING_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'keyProvisioning',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 10,
    errorMessage: 'Key provisioning rate limit exceeded. Please try again later.',
});

export const INFERENCE_PROXY_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'inferenceProxy',
    windowMs: 60_000,
    maxRequests: 60,
    errorMessage: 'Inference rate limit exceeded. Please try again later.',
});

export const FAL_MODEL_CATALOG_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'falModelCatalog',
    windowMs: 60_000,
    maxRequests: 30,
    errorMessage: 'Model catalog rate limit exceeded. Please try again later.',
});

export const CAC_GATEWAY_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'cacGateway',
    windowMs: 60_000,
    maxRequests: 300,
    errorMessage: 'CAC gateway rate limit exceeded. Please try again later.',
});

export const CHECK_ENTITLEMENT_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'checkEntitlement',
    windowMs: 60_000,
    maxRequests: 60,
    errorMessage: 'Entitlement check rate limit exceeded. Please try again later.',
});

export const SHARE_UPLOAD_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'uploadSharedChat',
    windowMs: RATE_LIMIT_WINDOW_MS,
    maxRequests: 20,
    errorMessage: 'Share rate limit exceeded. Please try again later.',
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
function assertAppCheckIfEnforcedCore(app: unknown, env: NodeJS.ProcessEnv): void {
    if (env.ENFORCE_APP_CHECK === 'true' && !app) {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'App Check token required.',
        );
    }
}

export function assertAppCheckIfEnforced(
    context: functions.https.CallableContext,
    env: NodeJS.ProcessEnv = process.env,
): void {
    assertAppCheckIfEnforcedCore(context.app, env);
}

export interface GuardedCallableOptions {
    unauthenticatedMessage: string;
    rateLimitPolicy?: CallableRateLimitPolicy;
    beforeRateLimit?: (
        uid: string,
        context: functions.https.CallableContext,
    ) => Promise<void>;
}

interface GuardedCallerRequestLike {
    auth?: { uid: string } | null;
    app?: unknown;
}

interface GuardedCallerCoreOptions<C> {
    unauthenticatedMessage: string;
    rateLimitPolicy?: CallableRateLimitPolicy;
    beforeRateLimit?: (uid: string, context: C) => Promise<void>;
    env?: NodeJS.ProcessEnv;
}

async function requireGuardedCallerCore<C extends GuardedCallerRequestLike>(
    context: C,
    options: GuardedCallerCoreOptions<C>,
): Promise<string> {
    assertAppCheckIfEnforcedCore(context.app, options.env ?? process.env);
    if (!context.auth?.uid) {
        throw new functions.https.HttpsError(
            'unauthenticated',
            options.unauthenticatedMessage,
        );
    }
    const uid = context.auth.uid;
    if (options.beforeRateLimit) {
        await options.beforeRateLimit(uid, context);
    }
    if (options.rateLimitPolicy) {
        await enforceCallableRateLimit(uid, options.rateLimitPolicy);
    }
    return uid;
}

/**
 * Centralized callable guard: enforces optional App Check, authenticated uid,
 * optional authorization/entitlement hook, and optional per-uid sliding-window rate limit.
 */
export async function requireGuardedCaller(
    context: functions.https.CallableContext,
    options: GuardedCallableOptions,
): Promise<string> {
    return requireGuardedCallerCore(context, options);
}

/** Structural Gen2 callable request shape (auth/app only); avoids a v2 type import here. */
export interface GuardedCallableV2Request {
    auth?: {
        uid: string;
        token?: { admin?: unknown } & Record<string, unknown>;
    } | null;
    app?: unknown;
}

export interface GuardedCallableV2Options {
    unauthenticatedMessage: string;
    rateLimitPolicy?: CallableRateLimitPolicy;
    beforeRateLimit?: (
        uid: string,
        req: GuardedCallableV2Request,
    ) => Promise<void>;
    env?: NodeJS.ProcessEnv;
}

/** Gen2 counterpart of {@link requireGuardedCaller} with identical check order. */
export async function requireGuardedCallerV2(
    req: GuardedCallableV2Request,
    options: GuardedCallableV2Options,
): Promise<string> {
    try {
        return await requireGuardedCallerCore(req, options);
    } catch (error) {
        // Shared core/rate limiter throw v1 HttpsError; Gen 2 dispatches only on its own class — rethrow as v2 (same code/message/details) instead of surfacing 'internal'.
        if (error instanceof functions.https.HttpsError) {
            throw new HttpsErrorV2(error.code as never, error.message, error.details);
        }
        throw error;
    }
}

export function pruneRateLimitWindow(
    timestamps: unknown,
    windowMs: number,
    nowMs: number,
): number[] {
    if (!Array.isArray(timestamps)) return [];
    return timestamps.filter(
        (ts): ts is number =>
            typeof ts === 'number' &&
            Number.isFinite(ts) &&
            ts <= nowMs + CLOCK_SKEW_TOLERANCE_MS &&
            nowMs - ts < windowMs,
    );
}

/**
 * Pure sliding-window quota enforcement: prunes stale timestamps, throws
 * `resource-exhausted` at `policy.maxRequests`, and returns updated window timestamps.
 */
export function recordRateLimitAttempts(
    timestamps: unknown,
    policy: CallableRateLimitPolicy,
    nowMs: number,
    count: number,
): number[] {
    const recent = pruneRateLimitWindow(timestamps, policy.windowMs, nowMs);
    if (count <= 0) return recent;
    if (recent.length + count > policy.maxRequests) {
        throw new functions.https.HttpsError(
            'resource-exhausted',
            policy.errorMessage ?? 'Rate limit exceeded. Please try again later.',
        );
    }
    return [...recent, ...Array.from({ length: count }, () => nowMs)];
}

export function recordRateLimitAttempt(
    timestamps: unknown,
    policy: CallableRateLimitPolicy,
    nowMs: number,
): number[] {
    return recordRateLimitAttempts(timestamps, policy, nowMs, 1);
}

export class InMemoryCallableRateLimiter implements CallableRateLimiter {
    private readonly windows = new Map<string, number[]>();

    async assertAndRecord(
        uid: string,
        policy: CallableRateLimitPolicy,
        nowMs: number = Date.now(),
    ): Promise<void> {
        const key = `${uid}:${policy.bucket}`;
        const updated = recordRateLimitAttempt(this.windows.get(key), policy, nowMs);
        this.windows.set(key, updated);
    }

    async recordAttempts(
        uid: string,
        policy: CallableRateLimitPolicy,
        count: number,
        nowMs: number = Date.now(),
    ): Promise<void> {
        if (count <= 0) return;
        const key = `${uid}:${policy.bucket}`;
        const updated = recordRateLimitAttempts(this.windows.get(key), policy, nowMs, count);
        this.windows.set(key, updated);
    }
}

export function createFirestoreCallableRateLimiter(
    firestore: admin.firestore.Firestore,
    collectionName: string = CALLABLE_RATE_LIMITS_COLLECTION,
): CallableRateLimiter {
    return {
        async assertAndRecord(
            uid: string,
            policy: CallableRateLimitPolicy,
            nowMs: number = Date.now(),
        ): Promise<void> {
            const rateLimitRef = firestore.collection(collectionName).doc(uid);
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(rateLimitRef);
                const data = snap.exists
                    ? (snap.data() as { buckets?: Record<string, unknown> } | undefined)
                    : undefined;
                const existingBuckets = data?.buckets ?? {};
                const updated = recordRateLimitAttempt(
                    existingBuckets[policy.bucket],
                    policy,
                    nowMs,
                );
                tx.set(
                    rateLimitRef,
                    {
                        buckets: {
                            ...existingBuckets,
                            [policy.bucket]: updated,
                        },
                        updatedAt: nowMs,
                    },
                    { merge: true },
                );
            });
        },
        async recordAttempts(
            uid: string,
            policy: CallableRateLimitPolicy,
            count: number,
            nowMs: number = Date.now(),
        ): Promise<void> {
            if (count <= 0) return;
            const rateLimitRef = firestore.collection(collectionName).doc(uid);
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(rateLimitRef);
                const data = snap.exists
                    ? (snap.data() as { buckets?: Record<string, unknown> } | undefined)
                    : undefined;
                const existingBuckets = data?.buckets ?? {};
                const updated = recordRateLimitAttempts(
                    existingBuckets[policy.bucket],
                    policy,
                    nowMs,
                    count,
                );
                tx.set(
                    rateLimitRef,
                    {
                        buckets: {
                            ...existingBuckets,
                            [policy.bucket]: updated,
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

/** Records `count` extra attempts; one transaction when the limiter supports it. */
export async function recordCallableRateLimitAttempts(
    uid: string,
    policy: CallableRateLimitPolicy,
    count: number,
    nowMs: number = Date.now(),
): Promise<void> {
    if (count <= 0) return;
    const limiter = callableRateLimiterFactory();
    if (limiter.recordAttempts) {
        await limiter.recordAttempts(uid, policy, count, nowMs);
        return;
    }
    for (let i = 0; i < count; i += 1) {
        await limiter.assertAndRecord(uid, policy, nowMs);
    }
}
