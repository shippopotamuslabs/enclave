import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    CallableRateLimitPolicy,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    httpErrorCode,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { DiscoveredModel } from './byokModelDiscovery';
import { nonNegativeFiniteNumber, parseRequestJson, runByokGate } from './byokShared';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import {
    buildMergedOpenRouterCatalog,
    CatalogServeResult,
    createOpenRouterCatalogService,
    fetchOpenRouterLiveModels,
    normalizeOpenRouterLiveModels,
    OpenRouterCatalogReader,
    OpenRouterCatalogService,
} from './openRouterCatalogBuilder';
import {
    createFirestoreCatalogMetaStore,
    createRemoteConfigFreshnessFloorReader,
    createStorageCatalogBlobStore,
} from './openRouterCatalogStore';
import { secretValue } from './providedPipeline';
import { CatalogModel, CatalogResolution } from './providedRoster';

export { normalizeOpenRouterLiveModels };

/**
 * ENC-1042 / ENC-1072 / ENC-1082: Global merged OpenRouter catalog endpoint.
 *
 * Auth + entitlement + rate-limit gated via `runByokGate`. Reads from the
 * single global day-cache Storage blob coordinated by `OpenRouterCatalogService`
 * (instance-cached keyed to `meta.builtAt`). Returns `{models, builtAt}`.
 *
 * Passing `{refresh: true}` requests a single-flight rebuild gated by a strict
 * per-user refresh rate limit, failure backoff, and the Remote Config freshness
 * floor (15–30 minutes). Inference metering reads cache-only and falls back
 * to a single `/models` call on cache miss so chat inference never executes
 * the ~489-call endpoint fan-out inline.
 */

export const CATALOG_REFRESH_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'providedLiveCatalogRefresh',
    windowMs: 60 * 60 * 1000,
    maxRequests: 4,
    errorMessage: 'Catalog refresh rate limit exceeded. Please try again later.',
});

const INTERNAL_RETRY_AFTER_SECONDS = '30';

// Regular OpenRouter key the rankings endpoint requires. The management
// key gets 403 there. Absence degrades trending only.
export const openRouterApiKey = defineSecret('OPENROUTER_API_KEY');

export interface ProvidedLiveCatalogDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    catalogService: OpenRouterCatalogReader;
    nowMs: () => number;
}

function positiveIntOrZero(value: number | undefined): number {
    return value !== undefined && Number.isFinite(value) && value > 0 ? Math.floor(value) : 0;
}

/**
 * Builds the metering `CatalogModel` for a live model (ENC-1044).
 * Returns undefined when prompt or completion pricing is missing or
 * invalid — pricing absence fails closed. The ENC-1306
 * `requiresDataCollection` flag rides along only when the merged
 * catalog computed it from endpoint data; list-only discoveries
 * carry no flag and stay unflagged.
 */
export function catalogModelFromLiveModel(
    model: DiscoveredModel & { requiresDataCollection?: boolean },
): CatalogModel | undefined {
    const prompt = nonNegativeFiniteNumber(model.promptUsdPerMillion);
    const completion = nonNegativeFiniteNumber(model.completionUsdPerMillion);
    if (!model.id || prompt === undefined || completion === undefined) {
        return undefined;
    }
    if (model.modality !== undefined && !model.modality.includes('text')) {
        return undefined;
    }
    const cacheRead = nonNegativeFiniteNumber(model.cacheReadUsdPerMillion);
    return {
        modelId: model.id,
        upstreamId: model.id,
        displayName: model.name && model.name.length > 0 ? model.name : model.id,
        enabled: true,
        ...(model.requiresDataCollection === true ? { requiresDataCollection: true } : {}),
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

/** Live-model resolver the inference proxy consults after a roster miss. */
export interface ProvidedLiveModelResolver {
    resolveLiveCatalogModel(uid: string, modelId: string): Promise<CatalogResolution>;
}

/**
 * Resolver over the global merged catalog reader (ENC-1044 / ENC-1082).
 * Reads cache-only (`allowBuild: false`) and falls back to a single
 * `/models` fetch when the merged cache is unavailable so chat inference
 * never triggers the full endpoint fan-out inline.
 */
export function createProvidedLiveModelResolver(
    catalogService: OpenRouterCatalogReader,
    fallbackFetch: typeof fetch = fetch,
): ProvidedLiveModelResolver {
    const resolveFromList = (
        models: (DiscoveredModel & { requiresDataCollection?: boolean })[],
        modelId: string,
    ): CatalogResolution => {
        const live = models.find((model) => model.id === modelId);
        if (!live) {
            return { kind: 'not_found' };
        }
        const model = catalogModelFromLiveModel(live);
        return model ? { kind: 'found', model } : { kind: 'not_found' };
    };

    return {
        async resolveLiveCatalogModel(_uid: string, modelId: string): Promise<CatalogResolution> {
            let resolution: CatalogServeResult | undefined;
            try {
                resolution = await catalogService.getCatalog({ refresh: false, allowBuild: false });
            } catch {
                resolution = undefined;
            }
            if (resolution?.kind === 'ok') {
                return resolveFromList(resolution.models, modelId);
            }
            const fallback = await fetchOpenRouterLiveModels({ upstreamFetch: fallbackFetch });
            if (fallback.kind !== 'ok') {
                return { kind: 'unavailable' };
            }
            return resolveFromList(fallback.models, modelId);
        },
    };
}

function mapCatalogErrorCode(reason: string): string {
    switch (reason) {
        case 'build_in_progress':
        case 'cache_missing_after_fresh':
        case 'build_backoff':
        case 'cache_unavailable':
        case 'stale_meta_retry':
            return 'unavailable';
        case 'lock_lost':
            return 'conflict';
        default:
            return 'upstream_error';
    }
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
    const body = parseRequestJson(req);
    const refresh = body?.refresh === true;
    if (refresh) {
        try {
            await deps.rateLimiter.assertAndRecord(uid, CATALOG_REFRESH_RATE_LIMIT, deps.nowMs());
        } catch (error) {
            if (httpErrorCode(error) === 'resource-exhausted') {
                sendError(res, 429, 'rate_limited', CATALOG_REFRESH_RATE_LIMIT.errorMessage ?? 'Rate limit exceeded.');
                return;
            }
            logger.error('provided live catalog: refresh rate limit failed unexpectedly', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
    }
    try {
        const result = await deps.catalogService.getCatalog({ refresh });
        if (result.kind === 'error') {
            logger.warn('provided live catalog: failed', {
                uid,
                refresh,
                status: result.status,
                reason: result.reason,
            });
            const code = mapCatalogErrorCode(result.reason);
            if (result.retryAfter !== undefined) {
                res.setHeader?.('Retry-After', result.retryAfter);
            } else if (result.status === 503) {
                res.setHeader?.('Retry-After', INTERNAL_RETRY_AFTER_SECONDS);
            }
            sendError(res, result.status, code, result.message);
            return;
        }
        res.status(200).json({
            models: result.models,
            builtAt: result.builtAt,
            trendingModelIds: result.trendingModelIds,
        });
    } catch (error) {
        if (res.headersSent) {
            return;
        }
        logger.error('provided live catalog: unexpected error', {
            uid,
            message: error instanceof Error ? error.message : String(error),
        });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

export async function handleRebuildOpenRouterCatalog(
    catalogService: Pick<OpenRouterCatalogService, 'rebuildScheduled'>,
): Promise<void> {
    const result = await catalogService.rebuildScheduled();
    if (result.kind === 'error') {
        if (result.reason === 'build_in_progress') {
            logger.info('openrouter catalog scheduled build: skipped (already in progress)');
            return;
        }
        const message = `OpenRouter catalog rebuild failed (${result.reason}, status=${result.status}).`;
        throw result.cause !== undefined
            ? Object.assign(new Error(message), { cause: result.cause })
            : new Error(message);
    }
}

let defaultCatalogService: OpenRouterCatalogService | undefined;

/** Process-wide global merged catalog service shared by HTTP, scheduler, and proxy. */
export function getDefaultOpenRouterCatalogService(): OpenRouterCatalogService {
    defaultCatalogService ??= createOpenRouterCatalogService({
        metaStore: createFirestoreCatalogMetaStore(() => admin.firestore()),
        blobStore: createStorageCatalogBlobStore(() => admin.storage().bucket()),
        readFreshnessFloorMs: createRemoteConfigFreshnessFloorReader(
            undefined,
            undefined,
            (error) => {
                logger.warn('openrouter catalog: freshness floor fallback to default', {
                    message: error instanceof Error ? error.message : String(error),
                });
            },
        ),
        buildCatalog: () =>
            buildMergedOpenRouterCatalog({
                upstreamFetch: fetch,
                apiKey: secretValue(openRouterApiKey),
                nowMs: () => Date.now(),
            }),
        nowMs: () => Date.now(),
        onBuildCommitted: ({ stats, blobBytes, blobPath, trendingCause }) => {
            logger.info('openrouter catalog build complete', {
                ...stats,
                blobBytes,
                blobPath,
                ...(trendingCause !== undefined
                    ? { trendingError: trendingCause instanceof Error ? trendingCause.message : String(trendingCause) }
                    : {}),
            });
        },
        onBlobCorruption: ({ path, reason }) => {
            logger.warn('openrouter catalog blob corrupt; rebuilding', { path, reason });
        },
    });
    return defaultCatalogService;
}

let defaultProvidedLiveModelResolver: ProvidedLiveModelResolver | undefined;

/** Memoized live-model resolver backed by the global merged catalog reader. */
export function getDefaultProvidedLiveModelResolver(): ProvidedLiveModelResolver {
    defaultProvidedLiveModelResolver ??= createProvidedLiveModelResolver(
        getDefaultOpenRouterCatalogService(),
    );
    return defaultProvidedLiveModelResolver;
}

function defaultProvidedLiveCatalogDeps(): ProvidedLiveCatalogDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        catalogService: getDefaultOpenRouterCatalogService(),
        nowMs: () => Date.now(),
    };
}

export const providedLiveCatalogOptions = {
    region: 'us-central1',
    invoker: 'public' as const,
    serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    timeoutSeconds: 300,
    memory: '512MiB' as const,
    secrets: [openRouterApiKey],
};

export const providedLiveCatalog = onRequest(
    providedLiveCatalogOptions,
    async (req, res) => {
        await handleProvidedLiveCatalogRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedLiveCatalogDeps(),
        );
    },
);

export const rebuildOpenRouterCatalogOptions = {
    schedule: 'every 24 hours',
    region: 'us-central1',
    serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    timeoutSeconds: 300,
    memory: '512MiB' as const,
    secrets: [openRouterApiKey],
};

export const rebuildOpenRouterCatalog = onSchedule(
    rebuildOpenRouterCatalogOptions,
    async () => {
        await handleRebuildOpenRouterCatalog(getDefaultOpenRouterCatalogService());
    },
);
