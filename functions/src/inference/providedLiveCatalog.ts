import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    httpErrorCode,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import {
    DiscoveredModel,
    normalizeProviderModels,
    UPSTREAM_ERROR_MESSAGE,
    upstreamErrorMessage,
} from './byokModelDiscovery';
import { isRecord, runByokGate } from './byokShared';
import { BYOK_PROVIDER_MATRIX, byokAuthHeader } from './byokProviderMatrix';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import {
    getDefaultUpstreamKeyResolver,
    UpstreamKeyResolver,
} from './upstreamKeyResolver';

/**
 * ENC-1042: live OpenRouter catalog for the Provided surface.
 *
 * Auth + entitlement gated like `byokModelDiscovery` (the shared
 * `runByokGate` 401/403/429 mapping), but the key is never the
 * client's: the caller's provisioned OpenRouter key resolves
 * server-side through the same `UpstreamKeyResolver` the inference
 * proxy's Provided branch uses, and any client-supplied key in the
 * body is ignored. The server fetches the live models list, maps it
 * through the shared OpenRouter normalization, caches it in-process,
 * and returns `{models}`. The curated roster lives in Remote Config
 * (`providedRoster.ts`); metering acceptance is a separate ticket.
 *
 * Normalization extension beyond `normalizeProviderModels` is limited
 * to fields evidenced in the live payload (curl of
 * `https://openrouter.ai/api/v1/models`, 2026-12-23, 489 rows):
 * `top_provider.max_completion_tokens` (present on 489 rows,
 * non-null on 483) maps to the existing `maxOutputTokens` field.
 * The live payload carries no data-retention field and no
 * infra-provider field (`data_retention`/`retention` occur zero
 * times), so none are mapped here.
 */

/** 5 minutes: bounds upstream load to one fetch per instance per
 * window while keeping new-model/pricing changes fresh within
 * minutes. Mirrors the catalog's daily churn, not per-request spend. */
export const LIVE_CATALOG_CACHE_TTL_MS = 5 * 60 * 1000;

// Bounds one upstream fetch; mirrors byokModelDiscovery's 30s.
const LIVE_CATALOG_UPSTREAM_TIMEOUT_MS = 30_000;

export interface LiveCatalogCache {
    read(nowMs: number): DiscoveredModel[] | undefined;
    write(models: DiscoveredModel[], nowMs: number): void;
}

export function createInMemoryLiveCatalogCache(): LiveCatalogCache {
    let entry: { models: DiscoveredModel[]; expiresAtMs: number } | undefined;
    return {
        read(nowMs: number): DiscoveredModel[] | undefined {
            if (entry && nowMs < entry.expiresAtMs) {
                // Shallow copy: callers must not mutate the stored catalog.
                return [...entry.models];
            }
            entry = undefined;
            return undefined;
        },
        write(models: DiscoveredModel[], nowMs: number): void {
            entry = { models: [...models], expiresAtMs: nowMs + LIVE_CATALOG_CACHE_TTL_MS };
        },
    };
}

export interface ProvidedLiveCatalogDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    upstreamKey: UpstreamKeyResolver;
    upstreamFetch: typeof fetch;
    cache: LiveCatalogCache;
    nowMs: () => number;
}

/**
 * Maps the live OpenRouter payload to the Provided catalog list:
 * the shared `normalizeProviderModels('openrouter', …)` shape plus
 * `maxOutputTokens` from `top_provider.max_completion_tokens`.
 */
export function normalizeOpenRouterLiveModels(payload: unknown): DiscoveredModel[] {
    const models = normalizeProviderModels('openrouter', payload);
    if (models.length === 0 || !isRecord(payload) || !Array.isArray(payload.data)) {
        return models;
    }
    const maxOutputById = new Map<string, number>();
    for (const row of payload.data) {
        if (!isRecord(row) || typeof row.id !== 'string') {
            continue;
        }
        const topProvider = isRecord(row.top_provider) ? row.top_provider : undefined;
        const maxOutput = topProvider?.max_completion_tokens;
        // First-wins: a later duplicate id never overwrites the first value.
        if (
            typeof maxOutput === 'number' &&
            Number.isFinite(maxOutput) &&
            maxOutput > 0 &&
            !maxOutputById.has(row.id)
        ) {
            maxOutputById.set(row.id, maxOutput);
        }
    }
    for (const model of models) {
        const maxOutput = maxOutputById.get(model.id);
        if (maxOutput !== undefined) {
            model.maxOutputTokens = maxOutput;
        }
    }
    return models;
}

type LiveFetchOutcome =
    | { kind: 'ok'; models: DiscoveredModel[] }
    | { kind: 'error'; status: number; message: string; retryAfter?: string };

/**
 * In-flight dedupe (ENC-1042): concurrent cold-cache requests sharing
 * one cache trigger exactly one upstream fetch and all observe the
 * same outcome. Keyed by `deps.cache`, not the deps object, because
 * the production composition builds a fresh deps object per request
 * while the cache is the process singleton.
 */
const inFlightByCache = new WeakMap<
    LiveCatalogCache,
    { promise: Promise<LiveFetchOutcome>; rawKey: string }
>();

/**
 * Own-key retry dedupe (ENC-1042 R4 #5): concurrent waiters that
 * share the same key retry after a shared 401/403 with one upstream
 * fetch per key; distinct keys fetch separately. Keyed by cache like
 * `inFlightByCache`, then by the raw key (transient, in-process only).
 */
const retryInFlightByCache = new WeakMap<
    LiveCatalogCache,
    Map<string, Promise<LiveFetchOutcome>>
>();

function fetchLiveModelsRetryShared(
    deps: ProvidedLiveCatalogDeps,
    rawKey: string,
    uid: string,
): Promise<LiveFetchOutcome> {
    let byKey = retryInFlightByCache.get(deps.cache);
    if (byKey === undefined) {
        byKey = new Map();
        retryInFlightByCache.set(deps.cache, byKey);
    }
    const existing = byKey.get(rawKey);
    if (existing !== undefined) {
        return existing;
    }
    const pending = fetchLiveModels(deps, rawKey, uid).finally(() => {
        if (byKey.get(rawKey) === pending) {
            byKey.delete(rawKey);
        }
    });
    byKey.set(rawKey, pending);
    return pending;
}

async function fetchLiveModels(
    deps: ProvidedLiveCatalogDeps,
    rawKey: string,
    uid: string,
): Promise<LiveFetchOutcome> {
    const url = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models`;
    let upstream: Response;
    try {
        upstream = await deps.upstreamFetch(url, {
            method: 'GET',
            headers: { ...byokAuthHeader('openrouter', rawKey) },
            redirect: 'manual',
            signal: AbortSignal.timeout(LIVE_CATALOG_UPSTREAM_TIMEOUT_MS),
        });
    } catch {
        logger.warn('provided live catalog: upstream fetch failed', { uid });
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    if (upstream.status < 200 || upstream.status >= 300) {
        let bodyText: string;
        try {
            bodyText = await upstream.text();
        } catch {
            return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
        }
        logger.warn('provided live catalog: upstream error', { uid, status: upstream.status });
        const retryAfter = upstream.headers.get('retry-after') ?? undefined;
        return {
            kind: 'error',
            status: upstream.status,
            message: upstreamErrorMessage(bodyText),
            ...(retryAfter !== undefined ? { retryAfter } : {}),
        };
    }
    let payload: unknown;
    try {
        payload = await upstream.json();
    } catch {
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    const models = normalizeOpenRouterLiveModels(payload);
    if (!isRecord(payload) || !Array.isArray(payload.data) || models.length === 0) {
        logger.warn('provided live catalog: malformed upstream payload', { uid });
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    deps.cache.write(models, deps.nowMs());
    return { kind: 'ok', models };
}

async function fetchLiveModelsShared(
    deps: ProvidedLiveCatalogDeps,
    rawKey: string,
    uid: string,
): Promise<{ outcome: LiveFetchOutcome; originatorKey: string }> {
    const existing = inFlightByCache.get(deps.cache);
    if (existing) {
        return { outcome: await existing.promise, originatorKey: existing.rawKey };
    }
    const pending = fetchLiveModels(deps, rawKey, uid).finally(() => {
        inFlightByCache.delete(deps.cache);
    });
    inFlightByCache.set(deps.cache, { promise: pending, rawKey });
    return { outcome: await pending, originatorKey: rawKey };
}

export async function handleProvidedLiveCatalogRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedLiveCatalogDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    let uid: string | undefined;
    try {
        uid = await runByokGate(req, res, deps, {
            unauthenticated: 'User must be logged in to fetch the model catalog.',
            rateLimited: 'Model catalog rate limit exceeded. Please try again later.',
        });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('provided live catalog: gate failed unexpectedly');
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (uid === undefined) {
        return;
    }
    try {
        // Resolve the caller's key before consulting the cache so an
        // entitled caller without a provisioned key gets the same
        // 403 on every instance, warm or cold.
        let rawKey: string;
        try {
            rawKey = (await deps.upstreamKey(uid)).rawKey;
        } catch (error) {
            // KeyNotProvisionedError carries code 'key_not_provisioned',
            // so the code check alone covers it.
            if (httpErrorCode(error) === 'key_not_provisioned') {
                sendError(res, 403, 'key_not_provisioned', 'Inference key not provisioned.');
                return;
            }
            throw error;
        }
        const cached = deps.cache.read(deps.nowMs());
        if (cached !== undefined) {
            res.status(200).json({ models: cached });
            return;
        }
        const shared = await fetchLiveModelsShared(deps, rawKey, uid);
        let outcome = shared.outcome;
        // A waiter with its own key must not inherit the originator's
        // revoked-key 401/403: retry once with its own key. Other
        // shared failures stay shared.
        if (
            outcome.kind === 'error' &&
            (outcome.status === 401 || outcome.status === 403) &&
            rawKey !== shared.originatorKey
        ) {
            outcome = await fetchLiveModelsRetryShared(deps, rawKey, uid);
        }
        if (outcome.kind === 'error') {
            if (outcome.retryAfter !== undefined) {
                res.setHeader?.('Retry-After', outcome.retryAfter);
            }
            sendError(res, outcome.status, 'upstream_error', outcome.message);
            return;
        }
        res.status(200).json({ models: outcome.models });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('provided live catalog: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

let defaultCache: LiveCatalogCache | undefined;

function defaultProvidedLiveCatalogDeps(): ProvidedLiveCatalogDeps {
    defaultCache ??= createInMemoryLiveCatalogCache();
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        upstreamKey: getDefaultUpstreamKeyResolver(),
        upstreamFetch: fetch,
        cache: defaultCache,
        nowMs: () => Date.now(),
    };
}

export const providedLiveCatalog = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    },
    async (req, res) => {
        await handleProvidedLiveCatalogRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedLiveCatalogDeps(),
        );
    },
);
