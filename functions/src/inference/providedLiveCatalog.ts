import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { onSchedule } from 'firebase-functions/v2/scheduler';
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
import { DiscoveredModel } from './byokModelDiscovery';
import { nonNegativeFiniteNumber, parseRequestJson, runByokGate } from './byokShared';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import {
    buildMergedOpenRouterCatalog,
    CatalogServeResult,
    createOpenRouterCatalogService,
    normalizeOpenRouterLiveModels,
    OpenRouterCatalogService,
} from './openRouterCatalogBuilder';
import {
    createFirestoreCatalogMetaStore,
    createRemoteConfigFreshnessFloorReader,
    createStorageCatalogBlobStore,
} from './openRouterCatalogStore';
import { CatalogModel, CatalogResolution } from './providedRoster';

export { normalizeOpenRouterLiveModels };

/**
 * ENC-1042 / ENC-1072 / ENC-1082: Global merged OpenRouter catalog endpoint.
 *
 * Auth + entitlement + rate-limit gated via `runByokGate`. Reads from the
 * single global day-cache Storage blob coordinated by `OpenRouterCatalogService`
 * (instance-cached keyed to `meta.builtAt`). Returns `{models, builtAt}`.
 *
 * Passing `{refresh: true}` in the JSON body requests a single-flight rebuild
 * subject to the Remote Config freshness floor (15–30 minutes). Inference
 * metering keeps using `getDefaultProvidedLiveModelResolver()` over the same
 * service; per-user key resolution remains solely on `inferenceProxy`.
 */

export interface ProvidedLiveCatalogDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    catalogService: OpenRouterCatalogService;
    nowMs: () => number;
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

/** Live-model resolver the inference proxy consults after a roster miss. */
export interface ProvidedLiveModelResolver {
    resolveLiveCatalogModel(uid: string, modelId: string): Promise<CatalogResolution>;
}

/**
 * Resolver over the global merged catalog service (ENC-1044 / ENC-1082):
 * a read failure is `unavailable` (502 path), a model absent or unpriced
 * is `not_found` (`model_not_in_catalog`).
 */
export function createProvidedLiveModelResolver(
    catalogService: OpenRouterCatalogService,
): ProvidedLiveModelResolver {
    return {
        async resolveLiveCatalogModel(_uid: string, modelId: string): Promise<CatalogResolution> {
            let resolution: CatalogServeResult;
            try {
                resolution = await catalogService.getCatalog({ refresh: false });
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
    const body = parseRequestJson(req);
    const refresh = body?.refresh === true;
    try {
        const result = await deps.catalogService.getCatalog({ refresh });
        if (result.kind === 'error') {
            logger.warn('provided live catalog: failed', {
                uid,
                refresh,
                status: result.status,
                reason: result.reason,
            });
            if (result.retryAfter !== undefined) {
                res.setHeader?.('Retry-After', result.retryAfter);
            }
            sendError(res, result.status, 'upstream_error', result.message);
            return;
        }
        res.status(200).json({
            models: result.models,
            builtAt: result.builtAt,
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

let defaultCatalogService: OpenRouterCatalogService | undefined;

/** Process-wide global merged catalog service shared by HTTP, scheduler, and proxy. */
export function getDefaultOpenRouterCatalogService(): OpenRouterCatalogService {
    if (defaultCatalogService) {
        return defaultCatalogService;
    }
    let metaStore: ReturnType<typeof createFirestoreCatalogMetaStore> | undefined;
    let blobStore: ReturnType<typeof createStorageCatalogBlobStore> | undefined;
    const getMetaStore = () => (metaStore ??= createFirestoreCatalogMetaStore(admin.firestore()));
    const getBlobStore = () => (blobStore ??= createStorageCatalogBlobStore(admin.storage().bucket()));
    defaultCatalogService = createOpenRouterCatalogService({
        metaStore: {
            read: () => getMetaStore().read(),
            tryAcquireBuildLock: (params) => getMetaStore().tryAcquireBuildLock(params),
            commitBuild: (params) => getMetaStore().commitBuild(params),
            releaseBuildLock: (token) => getMetaStore().releaseBuildLock(token),
        },
        blobStore: {
            read: (path) => getBlobStore().read(path),
            write: (path, blob) => getBlobStore().write(path, blob),
            delete: (path) => getBlobStore().delete?.(path) ?? Promise.resolve(),
        },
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
                nowMs: () => Date.now(),
            }),
        nowMs: () => Date.now(),
        onBuildCommitted: ({ stats, blobBytes, blobPath }) => {
            logger.info('openrouter catalog build complete', {
                ...stats,
                blobBytes,
                blobPath,
            });
        },
        onBlobCorruption: ({ path, reason }) => {
            logger.warn('openrouter catalog blob corrupt; rebuilding', { path, reason });
        },
    });
    return defaultCatalogService;
}

let defaultProvidedLiveModelResolver: ProvidedLiveModelResolver | undefined;

/** Memoized live-model resolver backed by the global merged catalog service. */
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
    timeoutSeconds: 180,
    memory: '512MiB' as const,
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
};

export const rebuildOpenRouterCatalog = onSchedule(
    rebuildOpenRouterCatalogOptions,
    async () => {
        const result = await getDefaultOpenRouterCatalogService().rebuildScheduled();
        if (result.kind === 'error') {
            if (result.reason === 'build_in_progress') {
                logger.info('openrouter catalog scheduled build: skipped (already in progress)');
                return;
            }
            logger.error('openrouter catalog scheduled build failed', {
                status: result.status,
                reason: result.reason,
                stats: result.stats,
            });
            throw new Error(`OpenRouter catalog rebuild failed (${result.reason}).`);
        }
    },
);
