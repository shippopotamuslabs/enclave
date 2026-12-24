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
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import {
    DiscoveredModel,
    normalizeProviderModels,
    UPSTREAM_ERROR_MESSAGE,
    upstreamErrorMessage,
} from './byokModelDiscovery';
import { isRecord, nonNegativeFiniteNumber, runByokGate } from './byokShared';
import { BYOK_PROVIDER_MATRIX } from './byokProviderMatrix';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import { CatalogModel, CatalogResolution } from './providedRoster';

/**
 * ENC-1042 / ENC-1072: live OpenRouter catalog for the Provided surface.
 *
 * Auth + entitlement gated like `byokModelDiscovery` (the shared
 * `runByokGate` 401/403/429 mapping). OpenRouter's `GET /api/v1/models`
 * endpoint is public and free, so the server fetches it anonymously with
 * no per-user key (and any client-supplied key in the body is ignored),
 * maps it through the shared OpenRouter normalization, caches it
 * in-process, and returns `{models}`. Per-user key resolution remains
 * solely on the inference proxy for metered inference. The curated
 * roster lives in Remote Config (`providedRoster.ts`); metering
 * acceptance is ENC-1044 (the same cache/fetch seam resolves
 * non-curated models for the proxy).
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

export interface ProvidedLiveCatalogDeps extends LiveCatalogFetchDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
}

/**
 * Maps the live OpenRouter payload to the Provided catalog list:
 * the shared `normalizeProviderModels('openrouter', …)` shape plus
 * `maxOutputTokens` from `top_provider.max_completion_tokens`.
 * The shared normalization also carries `cacheReadUsdPerMillion`
 * from `pricing.input_cache_read` (ENC-1044).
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

/**
 * In-flight dedupe (ENC-1042): concurrent cold-cache requests sharing
 * one cache trigger exactly one upstream fetch and all observe the
 * same outcome. Keyed by `deps.cache`, not the deps object, because
 * the production composition builds a fresh deps object per request
 * while the cache is the process singleton.
 */
const inFlightByCache = new WeakMap<LiveCatalogCache, Promise<LiveCatalogResolution>>();

async function fetchLiveModels(
    deps: LiveCatalogFetchDeps,
    originatorUid: string,
): Promise<LiveCatalogResolution> {
    const url = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models`;
    let upstream: Response;
    try {
        upstream = await deps.upstreamFetch(url, {
            method: 'GET',
            redirect: 'manual',
            signal: AbortSignal.timeout(LIVE_CATALOG_UPSTREAM_TIMEOUT_MS),
        });
    } catch {
        logger.warn('provided live catalog: upstream fetch failed', { uid: originatorUid });
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    if (upstream.status < 200 || upstream.status >= 300) {
        let bodyText: string;
        try {
            bodyText = await upstream.text();
        } catch {
            return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
        }
        logger.warn('provided live catalog: upstream error', {
            uid: originatorUid,
            status: upstream.status,
        });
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
        logger.warn('provided live catalog: malformed upstream payload', { uid: originatorUid });
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    deps.cache.write(models, deps.nowMs());
    return { kind: 'ok', models };
}

function fetchLiveModelsShared(
    deps: LiveCatalogFetchDeps,
    originatorUid: string,
): Promise<LiveCatalogResolution> {
    const existing = inFlightByCache.get(deps.cache);
    if (existing) {
        return existing;
    }
    const pending = fetchLiveModels(deps, originatorUid).finally(() => {
        inFlightByCache.delete(deps.cache);
    });
    inFlightByCache.set(deps.cache, pending);
    return pending;
}

/** Deps the shared live-catalog fetch seam needs (ENC-1044). */
export interface LiveCatalogFetchDeps {
    upstreamFetch: typeof fetch;
    cache: LiveCatalogCache;
    nowMs: () => number;
}

export type LiveCatalogResolution =
    | { kind: 'ok'; models: DiscoveredModel[] }
    | { kind: 'error'; status: number; message: string; retryAfter?: string };

/**
 * The one live-catalog fetch seam (ENC-1044 / ENC-1072): reads the
 * shared cache and on a miss fetches the public OpenRouter models list
 * anonymously through the deduped path above. The HTTP handler and the
 * inference proxy's metering fallback both go through here — no second
 * fetch mechanism and no second cache.
 */
export async function resolveLiveCatalogModels(
    deps: LiveCatalogFetchDeps,
    uid: string,
): Promise<LiveCatalogResolution> {
    const cached = deps.cache.read(deps.nowMs());
    if (cached !== undefined) {
        return { kind: 'ok', models: cached };
    }
    return fetchLiveModelsShared(deps, uid);
}

function positiveIntOrZero(value: number | undefined): number {
    return value !== undefined && Number.isFinite(value) && value > 0 ? Math.floor(value) : 0;
}

/**
 * Builds the metering `CatalogModel` for a live model (ENC-1044).
 * Returns undefined when prompt or completion pricing is missing or
 * invalid — pricing absence fails closed: the proxy rejects the model
 * as not in catalog before any reservation or upstream call.
 */
export function catalogModelFromLiveModel(model: DiscoveredModel): CatalogModel | undefined {
    const prompt = nonNegativeFiniteNumber(model.promptUsdPerMillion);
    const completion = nonNegativeFiniteNumber(model.completionUsdPerMillion);
    if (!model.id || prompt === undefined || completion === undefined) {
        return undefined;
    }
    // ENC-1044 text gate (proxy path only, not BYOK discovery): a
    // model whose published modality is present and does not include
    // text (image/audio-only) never enters token-priced settle.
    // Absent modality keeps current acceptance.
    if (model.modality !== undefined && !model.modality.includes('text')) {
        return undefined;
    }
    const cacheRead = nonNegativeFiniteNumber(model.cacheReadUsdPerMillion);
    return {
        modelId: model.id,
        upstreamId: model.id,
        displayName: model.name && model.name.length > 0 ? model.name : model.id,
        enabled: true,
        contextLength: positiveIntOrZero(model.contextWindowTokens),
        maxOutputTokens: positiveIntOrZero(model.maxOutputTokens),
        capabilities: {
            vision: model.isMultimodal ?? false,
            reasoning: false,
            tools: false,
        },
        pricing: {
            promptUsdPerMillion: prompt,
            completionUsdPerMillion: completion,
            ...(cacheRead !== undefined ? { cacheReadUsdPerMillion: cacheRead } : {}),
        },
    };
}

/** Live-model resolver the inference proxy consults after a roster miss.
 * Typed with the neutral `CatalogResolution` (ENC-1044); it never
 * yields `disabled`. */
export interface ProvidedLiveModelResolver {
    resolveLiveCatalogModel(uid: string, modelId: string): Promise<CatalogResolution>;
}

/**
 * Resolver over the shared fetch seam (ENC-1044): a fetch failure is
 * `unavailable` (the proxy maps it to its 502 path), a model absent
 * from the live catalog — or present without usable pricing — is
 * `not_found` (the proxy maps it to `model_not_in_catalog`).
 */
export function createProvidedLiveModelResolver(
    deps: LiveCatalogFetchDeps,
): ProvidedLiveModelResolver {
    return {
        async resolveLiveCatalogModel(uid: string, modelId: string): Promise<CatalogResolution> {
            let resolution: LiveCatalogResolution;
            try {
                resolution = await resolveLiveCatalogModels(deps, uid);
            } catch {
                return { kind: 'unavailable' };
            }
            if (resolution.kind !== 'ok') {
                return { kind: 'unavailable' };
            }
            const live = resolution.models.find((model) => model.id === modelId);
            if (!live) {
                return { kind: 'not_found' };
            }
            const model = catalogModelFromLiveModel(live);
            return model ? { kind: 'found', model } : { kind: 'not_found' };
        },
    };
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
        const resolution = await resolveLiveCatalogModels(deps, uid);
        if (resolution.kind === 'error') {
            if (resolution.retryAfter !== undefined) {
                res.setHeader?.('Retry-After', resolution.retryAfter);
            }
            sendError(res, resolution.status, 'upstream_error', resolution.message);
            return;
        }
        res.status(200).json({ models: resolution.models });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('provided live catalog: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

let defaultCache: LiveCatalogCache | undefined;

/**
 * The process-wide live catalog cache (ENC-1044): the HTTP catalog
 * endpoint and the inference proxy's metering fallback share this
 * one instance — never a second cache.
 */
export function getDefaultLiveCatalogCache(): LiveCatalogCache {
    defaultCache ??= createInMemoryLiveCatalogCache();
    return defaultCache;
}

let defaultProvidedLiveModelResolver: ProvidedLiveModelResolver | undefined;

/**
 * Memoized live-model resolver beside the cache getter, mirroring
 * `getDefaultProvidedRosterSource` (ENC-1044): production wiring
 * must not rebuild the resolver (and its deps) on every request.
 */
export function getDefaultProvidedLiveModelResolver(): ProvidedLiveModelResolver {
    defaultProvidedLiveModelResolver ??= createProvidedLiveModelResolver({
        upstreamFetch: fetch,
        cache: getDefaultLiveCatalogCache(),
        nowMs: () => Date.now(),
    });
    return defaultProvidedLiveModelResolver;
}

function defaultProvidedLiveCatalogDeps(): ProvidedLiveCatalogDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        upstreamFetch: fetch,
        cache: getDefaultLiveCatalogCache(),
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
