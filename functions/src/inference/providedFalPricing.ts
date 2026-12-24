import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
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
import { runByokGate } from './byokShared';
import {
    falCatalogUpstreamCauseSnippet,
    fetchAllFalModelDescriptors,
    FalModelDescriptor,
} from './falModelCatalog';
import {
    buildMergedFalPricing,
    createFalPricingResolver,
    createFalPricingService,
    FalMediaPricingResolver,
    FalPopulationResult,
    FalPricingPopulationEntry,
    FalPricingReader,
    FalPricingService,
} from './falPricingBuilder';
import {
    createFirestorePricingMetaStore,
    createStoragePricingBlobStore,
} from './falPricingStore';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import { createRemoteConfigFreshnessFloorReader } from './openRouterCatalogStore';
import { FAL_API_KEY_SECRET } from './falMediaShared';
import { secretValue } from './providedPipeline';

/**
 * ENC-1101: live Fal pricing cache wiring (ENC-1082 mechanics).
 *
 * Mirrors `providedLiveCatalog.ts`: one global pricing blob served
 * cache-only to the Provided-media resolver, a gated manual
 * refresh endpoint with the same freshness-floor + single-flight
 * semantics as the OpenRouter catalog cache, and a daily scheduled
 * rebuild. The freshness floor reuses the catalog cache pinning
 * unchanged: Remote Config parameter
 * `provided_catalog_freshness_floor_minutes`, default 30 minutes,
 * clamped to 15..30 (`createRemoteConfigFreshnessFloorReader`).
 *
 * This module imports the `falMediaShared` leaf (for the shared
 * `FAL_API_KEY` secret) and `falModelCatalog.ts` (for the catalog
 * fetch path). The leaf keeps the module graph acyclic, so
 * `providedMedia.ts` statically imports the default resolver
 * from here.
 */

export const PRICING_REFRESH_RATE_LIMIT: CallableRateLimitPolicy = Object.freeze({
    bucket: 'providedFalPricingRefresh',
    windowMs: 60 * 60 * 1000,
    maxRequests: 4,
    errorMessage: 'Pricing refresh rate limit exceeded. Please try again later.',
});

const INTERNAL_RETRY_AFTER_SECONDS = '30';

export interface ProvidedFalPricingDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    pricingService: FalPricingReader;
    nowMs: () => number;
}

/**
 * Maps catalog descriptors to the priced population. Kind comes
 * from the descriptor capability flags: video-capable models
 * (including the rare both-capable case) price as `video`,
 * image-only models price as `image`, and models that are
 * neither (audio/TTS and similar) are excluded — they have no
 * Provided-media operation to charge.
 */
export function pricingPopulationFromDescriptors(descriptors: FalModelDescriptor[]): FalPricingPopulationEntry[] {
    const population: FalPricingPopulationEntry[] = [];
    for (const descriptor of descriptors) {
        if (descriptor.isVideoGenerationCapable) {
            population.push({ endpointId: descriptor.id, kind: 'video' });
        } else if (descriptor.isImageGenerationCapable) {
            population.push({ endpointId: descriptor.id, kind: 'image' });
        }
    }
    return population;
}

/**
 * Bounded string form of a pricing-build failure cause for logs
 * (ENC-1101): catalog upstream errors carry a typed
 * `{ status, body }` cause whose snippet the producer already
 * bounded (see `falCatalogUpstreamCauseSnippet`); other failures
 * may be plain errors. Anything else yields no snippet.
 */
function pricingFailureCauseSnippet(cause: unknown): string | undefined {
    const upstreamSnippet = falCatalogUpstreamCauseSnippet(cause);
    if (upstreamSnippet !== undefined) {
        return upstreamSnippet;
    }
    if (cause instanceof Error && cause.message.length > 0) {
        return cause.message.slice(0, 1_000);
    }
    return undefined;
}

function mapPricingErrorCode(reason: string): string {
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

/**
 * Manual refresh endpoint handler. Auth + entitlement + the
 * shared gate run first, then the dedicated refresh rate limit
 * (every call to this endpoint is a refresh request). The
 * service checks the meta doc first: inside the freshness floor
 * it re-serves the current cache and builds nothing; outside the
 * floor the first caller rebuilds single-flight and concurrent
 * callers get the current cache.
 */
export async function handleProvidedFalPricingRefreshRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedFalPricingDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    let uid: string | undefined;
    try {
        uid = await runByokGate(req, res, deps, {
            unauthenticated: 'User must be logged in to refresh Fal pricing.',
            rateLimited: 'Pricing refresh rate limit exceeded. Please try again later.',
        });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('fal pricing refresh: gate failed unexpectedly');
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (uid === undefined) {
        return;
    }
    try {
        await deps.rateLimiter.assertAndRecord(uid, PRICING_REFRESH_RATE_LIMIT, deps.nowMs());
    } catch (error) {
        if (httpErrorCode(error) === 'resource-exhausted') {
            sendError(res, 429, 'rate_limited', PRICING_REFRESH_RATE_LIMIT.errorMessage ?? 'Rate limit exceeded.');
            return;
        }
        logger.error('fal pricing refresh: refresh rate limit failed unexpectedly', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    try {
        const result = await deps.pricingService.getPricing({ refresh: true });
        if (result.kind === 'error') {
            const causeSnippet = pricingFailureCauseSnippet(result.cause);
            logger.warn('fal pricing refresh: failed', {
                uid,
                status: result.status,
                reason: result.reason,
                ...(causeSnippet !== undefined ? { causeSnippet } : {}),
            });
            const code = mapPricingErrorCode(result.reason);
            if (result.retryAfter !== undefined) {
                res.setHeader?.('Retry-After', result.retryAfter);
            } else if (result.status === 503) {
                res.setHeader?.('Retry-After', INTERNAL_RETRY_AFTER_SECONDS);
            }
            sendError(res, result.status, code, result.message);
            return;
        }
        res.status(200).json({
            builtAt: result.builtAt,
            pricedModelCount: result.pricing.modelCount,
            rebuilt: result.rebuilt,
        });
    } catch (error) {
        if (res.headersSent) {
            return;
        }
        logger.error('fal pricing refresh: unexpected error', {
            uid,
            message: error instanceof Error ? error.message : String(error),
        });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

export async function handleRebuildFalPricing(
    pricingService: Pick<FalPricingService, 'rebuildScheduled'>,
): Promise<void> {
    const result = await pricingService.rebuildScheduled();
    if (result.kind === 'error') {
        if (result.reason === 'build_in_progress') {
            logger.info('fal pricing scheduled build: skipped (already in progress)');
            return;
        }
        const causeSnippet = pricingFailureCauseSnippet(result.cause);
        const message =
            `Fal pricing rebuild failed (${result.reason}, status=${result.status}).` +
            (causeSnippet !== undefined ? ` Cause: ${causeSnippet}` : '');
        throw result.cause !== undefined
            ? Object.assign(new Error(message), { cause: result.cause })
            : new Error(message);
    }
}

async function listLiveFalPopulation(): Promise<FalPopulationResult> {
    const fetched = await fetchAllFalModelDescriptors({
        upstreamFetch: fetch,
        apiKey: secretValue(FAL_API_KEY_SECRET),
    });
    if (fetched.kind === 'error') {
        return fetched;
    }
    if (fetched.skippedCount > 0) {
        logger.warn('fal catalog population: skipped entries without derivable descriptors', {
            skippedCount: fetched.skippedCount,
        });
    }
    const population = pricingPopulationFromDescriptors(fetched.descriptors);
    return { kind: 'ok', population };
}

let defaultPricingService: FalPricingService | undefined;

/** Process-wide global Fal pricing service shared by refresh, scheduler, and resolver. */
export function getDefaultFalPricingService(): FalPricingService {
    defaultPricingService ??= createFalPricingService({
        metaStore: createFirestorePricingMetaStore(() => admin.firestore()),
        blobStore: createStoragePricingBlobStore(() => admin.storage().bucket()),
        readFreshnessFloorMs: createRemoteConfigFreshnessFloorReader(
            undefined,
            undefined,
            (error) => {
                logger.warn('fal pricing: freshness floor fallback to default', {
                    message: error instanceof Error ? error.message : String(error),
                });
            },
        ),
        buildPricing: () =>
            buildMergedFalPricing({
                upstreamFetch: fetch,
                getApiKey: () => secretValue(FAL_API_KEY_SECRET),
                listPopulation: listLiveFalPopulation,
                nowMs: () => Date.now(),
            }),
        nowMs: () => Date.now(),
        onBuildCommitted: ({ stats, blobBytes, blobPath }) => {
            logger.info('fal pricing build complete', {
                ...stats,
                blobBytes,
                blobPath,
            });
        },
        onBlobCorruption: ({ path, reason }) => {
            logger.warn('fal pricing blob corrupt; rebuilding', { path, reason });
        },
    });
    return defaultPricingService;
}

let defaultPricingResolver: FalMediaPricingResolver | undefined;

/** Memoized pricing resolver backed by the global pricing service. */
export function getDefaultFalPricingResolver(): FalMediaPricingResolver {
    defaultPricingResolver ??= createFalPricingResolver(getDefaultFalPricingService());
    return defaultPricingResolver;
}

function defaultProvidedFalPricingDeps(): ProvidedFalPricingDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        pricingService: getDefaultFalPricingService(),
        nowMs: () => Date.now(),
    };
}

// 540s (was 300s): headroom for rate-limit backoff inside the
// build — batch retries now honor Retry-After up to 60s each
// (ENC-1101 live 429s, 2026-12-25), so a build can legitimately
// spend minutes backing off before it succeeds.
export const refreshFalPricingOptions = {
    region: 'us-central1',
    invoker: 'public' as const,
    serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    secrets: [FAL_API_KEY_SECRET],
    timeoutSeconds: 540,
    memory: '512MiB' as const,
};

export const refreshFalPricing = onRequest(
    refreshFalPricingOptions,
    async (req, res) => {
        await handleProvidedFalPricingRefreshRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedFalPricingDeps(),
        );
    },
);

// 540s (was 300s): same rate-limit backoff headroom as the
// refresh endpoint above (ENC-1101, live 429s 2026-12-25).
export const rebuildFalPricingOptions = {
    schedule: 'every 24 hours',
    region: 'us-central1',
    serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    secrets: [FAL_API_KEY_SECRET],
    timeoutSeconds: 540,
    memory: '512MiB' as const,
};

export const rebuildFalPricing = onSchedule(
    rebuildFalPricingOptions,
    async () => {
        await handleRebuildFalPricing(getDefaultFalPricingService());
    },
);
