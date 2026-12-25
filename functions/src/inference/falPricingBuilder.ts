import { nonNegativeFiniteNumber } from './byokShared';
import {
    FalPricingBlob,
    FalPricingEntry,
    FalPricingKind,
    isPricingLockActive,
    PricingBlobStore,
    PricingMeta,
    PricingMetaStore,
    PRICING_BUILD_FAILURE_BACKOFF_MS,
    PRICING_BUILD_LOCK_STALE_MS,
    versionedPricingBlobPath,
} from './falPricingStore';
import {
    defaultSleep,
    fetchPricingBatchWithRetry,
    FAL_PRICING_BATCH_SIZE,
    ParsedFalPricingEntry,
    PRICING_DEFAULT_CONCURRENCY,
    PRICING_DEFAULT_MAX_RETRIES,
} from './falPricingFetch';

/**
 * ENC-1101: Global live Fal pricing builder, single-flight service,
 * and Provided-media pricing resolver.
 *
 * Mirrors the ENC-1082 OpenRouter catalog builder/service
 * (`openRouterCatalogBuilder.ts`): the priced population comes from
 * the live Fal catalog, pricing calls fan out in bounded batches
 * with per-call retry (see `falPricingFetch.ts`), and the merged
 * result is one JSON blob. Any batch failure after retries fails
 * the whole build, so a failed build never replaces a good blob.
 * Diagnostics ride in result objects (never logged beside a
 * returned error) so the outer handler logs once.
 *
 * Pricing reads happen only inside builds. The resolver serves
 * cache-only (`allowBuild: false`), exactly like the proxy's live
 * catalog resolver, so a user request never triggers a pricing call.
 */

const PRICING_ERROR_MESSAGE = 'Upstream provider error.';

/**
 * ENC-1101: overall build deadline budget, measured from build
 * entry. Cumulative per-batch retry sleeps (up to 4 retries x
 * 60s Retry-After each, sequential batches on 2 workers) can
 * exceed the 540s function timeout and get the instance
 * force-killed mid-build. 480s reserves ~60s of that timeout
 * for commit/lock release; the population crawl runs inside
 * this budget too.
 */
export const PRICING_BUILD_DEADLINE_MS = 480_000;

export interface FalPricingPopulationEntry {
    endpointId: string;
    kind: FalPricingKind;
}

export type FalPopulationResult =
    | { kind: 'ok'; population: FalPricingPopulationEntry[] }
    | { kind: 'error'; status: number; message: string; reason: string; retryAfter?: string; cause?: unknown };

export interface FalPricingBuildStats {
    totalPopulation: number;
    priced: number;
    skippedUnpriced: number;
    failedBatches: number;
    durationMs: number;
    builtAt: number;
}

export type PricingBuildResult =
    | { kind: 'ok'; blob: FalPricingBlob; stats: FalPricingBuildStats }
    | {
          kind: 'error';
          status: number;
          message: string;
          reason: string;
          retryAfter?: string;
          stats?: FalPricingBuildStats;
          cause?: unknown;
      };

export type PricingServeResult =
    | { kind: 'ok'; pricing: FalPricingBlob; builtAt: number; rebuilt: boolean; fromMemory: boolean }
    | { kind: 'error'; status: number; message: string; reason: string; retryAfter?: string; cause?: unknown };

export interface FalPricingBuilderDeps {
    upstreamFetch: typeof fetch;
    /** Server-held Fal key accessor; empty means pricing is not configured. */
    getApiKey: () => string | undefined;
    listPopulation: () => Promise<FalPopulationResult>;
    /** Clock for stats and the build deadline; defaults to Date.now. */
    nowMs?: () => number;
    sleep?: (ms: number) => Promise<void>;
    concurrency?: number;
    maxRetries?: number;
}

export interface FalPricingServiceDeps {
    metaStore: PricingMetaStore;
    blobStore: PricingBlobStore;
    readFreshnessFloorMs: () => Promise<number>;
    buildPricing: () => Promise<PricingBuildResult>;
    nowMs: () => number;
    onBuildCommitted?: (info: { stats: FalPricingBuildStats; blobBytes: number; blobPath: string }) => void;
    onBlobCorruption?: (info: { path: string; reason: string; cause?: unknown }) => void;
}

export interface FalPricingReader {
    /** Reads the global pricing blob (instance-cached keyed to meta.builtAt). Triggers a single-flight build when requested and past the freshness floor, or when no blob exists yet (unless `allowBuild` is false). */
    getPricing(options?: { refresh?: boolean; allowBuild?: boolean }): Promise<PricingServeResult>;
}

export interface FalPricingService extends FalPricingReader {
    /** Runs a single-flight rebuild unconditionally (used by the daily scheduler). */
    rebuildScheduled(): Promise<PricingBuildResult>;
}

/** Answers the Provided-branch unit cost (micro-USD) for one model and operation kind. */
export interface FalMediaPricingResolver {
    resolveUnitPriceMicroUsd(model: string, kind: FalPricingKind): Promise<number | undefined>;
}

function dedupePopulation(population: FalPricingPopulationEntry[]): FalPricingPopulationEntry[] {
    const seen = new Set<string>();
    const result: FalPricingPopulationEntry[] = [];
    for (const entry of population) {
        const endpointId = entry.endpointId.trim();
        if (!endpointId || seen.has(endpointId)) {
            continue;
        }
        seen.add(endpointId);
        result.push({ endpointId, kind: entry.kind });
    }
    return result;
}

/**
 * Lists the priced population, fans out pricing calls in batches
 * of at most 50 endpoint IDs with bounded concurrency and
 * per-call retry, and merges the result into one pricing blob.
 * Any batch that still fails after retries fails the whole build.
 * Endpoints absent from (or unparseable in) the pricing response
 * stay unpriced; the resolver fails closed for them per request.
 */
export async function buildMergedFalPricing(deps: FalPricingBuilderDeps): Promise<PricingBuildResult> {
    const nowMs = deps.nowMs ?? Date.now;
    const startMs = nowMs();
    const deadlineMs = startMs + PRICING_BUILD_DEADLINE_MS;
    const concurrency = Math.max(
        1,
        Math.floor(nonNegativeFiniteNumber(deps.concurrency) ?? PRICING_DEFAULT_CONCURRENCY),
    );
    // Retry sanitization has one owner (falPricingFetch); pass through.
    const maxRetries = deps.maxRetries ?? PRICING_DEFAULT_MAX_RETRIES;
    const sleep = deps.sleep ?? defaultSleep;

    const populationResult = await deps.listPopulation();
    if (populationResult.kind === 'error') {
        return populationResult;
    }
    const population = dedupePopulation(populationResult.population);

    const apiKey = deps.getApiKey()?.trim();
    const statsThrough = (priced: number, skippedUnpriced: number, failedBatches: number): FalPricingBuildStats => {
        const builtAt = nowMs();
        return {
            totalPopulation: population.length,
            priced,
            skippedUnpriced,
            failedBatches,
            durationMs: Math.max(0, builtAt - startMs),
            builtAt,
        };
    };
    if (!apiKey) {
        return {
            kind: 'error',
            status: 502,
            message: PRICING_ERROR_MESSAGE,
            reason: 'pricing_not_configured',
            stats: statsThrough(0, population.length, 0),
        };
    }

    const batches: string[][] = [];
    for (let i = 0; i < population.length; i += FAL_PRICING_BATCH_SIZE) {
        batches.push(population.slice(i, i + FAL_PRICING_BATCH_SIZE).map((entry) => entry.endpointId));
    }

    const parsedByEndpoint = new Map<string, ParsedFalPricingEntry>();
    let failedBatches = 0;
    let firstFailureStatus = 502;
    let firstFailureCause: unknown;
    let nextBatch = 0;

    const worker = async (): Promise<void> => {
        while (true) {
            const idx = nextBatch++;
            if (idx >= batches.length) {
                return;
            }
            const outcome = await fetchPricingBatchWithRetry(batches[idx], deps, apiKey, maxRetries, sleep, {
                deadlineMs,
                nowMs,
            });
            if (outcome.kind === 'ok') {
                for (const [endpointId, parsed] of outcome.entries) {
                    if (!parsedByEndpoint.has(endpointId)) {
                        parsedByEndpoint.set(endpointId, parsed);
                    }
                }
            } else {
                if (failedBatches === 0) {
                    firstFailureStatus = outcome.status;
                    firstFailureCause = outcome.cause;
                }
                failedBatches += 1;
            }
        }
    };

    await Promise.all(Array.from({ length: Math.min(concurrency, Math.max(batches.length, 1)) }, () => worker()));

    const entries: Record<string, FalPricingEntry> = {};
    let priced = 0;
    for (const entry of population) {
        const parsed = parsedByEndpoint.get(entry.endpointId);
        if (!parsed) {
            continue;
        }
        entries[entry.endpointId] = {
            kind: entry.kind,
            unitPriceMicroUsd: parsed.unitPriceMicroUsd,
            billingUnit: parsed.billingUnit,
            currency: parsed.currency,
        };
        priced += 1;
    }
    const stats = statsThrough(priced, population.length - priced, failedBatches);

    if (failedBatches > 0) {
        return {
            kind: 'error',
            status: firstFailureStatus,
            message: PRICING_ERROR_MESSAGE,
            reason: 'partial_fanout_failure',
            stats,
            ...(firstFailureCause !== undefined ? { cause: firstFailureCause } : {}),
        };
    }

    // An empty merge (empty population, or no endpoint priced) must
    // never replace a good blob: fail the build so the lock releases
    // with backoff and callers keep serving the previous blob.
    if (priced === 0) {
        return {
            kind: 'error',
            status: 502,
            message: PRICING_ERROR_MESSAGE,
            reason: 'empty_pricing',
            stats,
        };
    }

    return {
        kind: 'ok',
        blob: { builtAt: stats.builtAt, modelCount: priced, entries },
        stats,
    };
}

/**
 * Coordinates the versioned Storage blob, fenced Firestore build
 * lock, instance-local memory cache (keyed to `meta.builtAt`), and
 * freshness floor. Mirrors `createOpenRouterCatalogService`.
 */
/** Shallow copy handed to callers so the private memory cache cannot be mutated through a served blob. */
function copyPricingBlob(blob: FalPricingBlob): FalPricingBlob {
    return { ...blob, entries: { ...blob.entries } };
}

export function createFalPricingService(deps: FalPricingServiceDeps): FalPricingService {
    let memoryEntry: FalPricingBlob | undefined;

    const loadBlobForMeta = async (
        meta: PricingMeta,
    ): Promise<{ blob?: FalPricingBlob; fromMemory: boolean }> => {
        if (meta.builtAt <= 0 || !meta.blobPath) {
            return { blob: undefined, fromMemory: false };
        }
        if (
            memoryEntry &&
            memoryEntry.builtAt === meta.builtAt &&
            Object.keys(memoryEntry.entries).length > 0
        ) {
            return { blob: memoryEntry, fromMemory: true };
        }
        const readResult = await deps.blobStore.read(meta.blobPath);
        if (readResult.kind === 'corrupt') {
            deps.onBlobCorruption?.({ path: meta.blobPath, reason: readResult.reason, cause: readResult.cause });
            return { blob: undefined, fromMemory: false };
        }
        if (readResult.kind === 'missing') {
            return { blob: undefined, fromMemory: false };
        }
        if (readResult.blob.builtAt !== meta.builtAt || Object.keys(readResult.blob.entries).length === 0) {
            deps.onBlobCorruption?.({ path: meta.blobPath, reason: 'built_at_mismatch' });
            return { blob: undefined, fromMemory: false };
        }
        memoryEntry = readResult.blob;
        return { blob: readResult.blob, fromMemory: false };
    };

    const serveExisting = async (meta: PricingMeta | undefined): Promise<PricingServeResult | undefined> => {
        if (!meta || meta.builtAt <= 0) {
            return undefined;
        }
        const loaded = await loadBlobForMeta(meta);
        if (!loaded.blob) {
            return undefined;
        }
        return {
            kind: 'ok',
            pricing: copyPricingBlob(loaded.blob),
            builtAt: loaded.blob.builtAt,
            rebuilt: false,
            fromMemory: loaded.fromMemory,
        };
    };

    const runLockedBuild = async (token: string): Promise<PricingBuildResult> => {
        try {
            const result = await deps.buildPricing();
            if (result.kind !== 'ok') {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
                return result;
            }
            const nextBlobPath = versionedPricingBlobPath(result.blob.builtAt, token);
            const blobBytes = await deps.blobStore.write(nextBlobPath, result.blob);
            const commitResult = await deps.metaStore.commitBuild({
                token,
                builtAt: result.blob.builtAt,
                modelCount: result.blob.modelCount,
                blobPath: nextBlobPath,
            });
            if (!commitResult.committed) {
                await deps.blobStore.delete?.(nextBlobPath);
                return {
                    kind: 'error',
                    status: 409,
                    message: 'Pricing build lock was lost before commit.',
                    reason: 'lock_lost',
                    stats: result.stats,
                };
            }
            memoryEntry = result.blob;
            // Post-commit isolation: the build is already committed, so
            // cleanup or notification failures must never reclassify it.
            if (commitResult.previousBlobPath && commitResult.previousBlobPath !== nextBlobPath) {
                try {
                    await deps.blobStore.delete?.(commitResult.previousBlobPath);
                } catch {
                    // Superseded-blob cleanup is best-effort.
                }
            }
            try {
                deps.onBuildCommitted?.({ stats: result.stats, blobBytes, blobPath: nextBlobPath });
            } catch {
                // Notification failure must not mask the committed build.
            }
            return result;
        } catch (error) {
            try {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
            } catch {
                // Keep the original build failure as the returned cause.
            }
            return {
                kind: 'error',
                status: 502,
                message: PRICING_ERROR_MESSAGE,
                reason: 'build_threw',
                cause: error,
            };
        }
    };

    return {
        async getPricing(options?: { refresh?: boolean; allowBuild?: boolean }): Promise<PricingServeResult> {
            const refresh = options?.refresh === true;
            const allowBuild = options?.allowBuild !== false;
            const meta = await deps.metaStore.read();
            let minAgeMs: number | undefined;
            let expectedMissingBlobPath: string | undefined;

            if (meta && meta.builtAt > 0) {
                if (!refresh) {
                    const existing = await serveExisting(meta);
                    if (existing) return existing;
                    expectedMissingBlobPath = meta.blobPath || undefined;
                } else {
                    minAgeMs = await deps.readFreshnessFloorMs();
                    if (deps.nowMs() - meta.builtAt < minAgeMs) {
                        const existing = await serveExisting(meta);
                        if (existing) return existing;
                    }
                }
            }

            if (!allowBuild) {
                return {
                    kind: 'error',
                    status: 503,
                    message: 'Pricing cache is not currently available.',
                    reason: 'cache_unavailable',
                };
            }

            if (isPricingLockActive(meta, deps.nowMs(), PRICING_BUILD_LOCK_STALE_MS)) {
                return (
                    (await serveExisting(meta)) ?? {
                        kind: 'error',
                        status: 503,
                        message: 'Pricing is currently building. Please try again shortly.',
                        reason: 'build_in_progress',
                    }
                );
            }

            const lock = await deps.metaStore.tryAcquireBuildLock({
                nowMs: deps.nowMs(),
                staleAfterMs: PRICING_BUILD_LOCK_STALE_MS,
                failureBackoffMs: PRICING_BUILD_FAILURE_BACKOFF_MS,
                ...(refresh && minAgeMs !== undefined ? { minAgeMs } : {}),
                ...(expectedMissingBlobPath ? { expectedMissingBlobPath } : {}),
            });
            if (lock.kind === 'stale_meta' || lock.kind === 'fresh' || lock.kind === 'locked' || lock.kind === 'backoff') {
                return (
                    (await serveExisting(lock.meta)) ?? {
                        kind: 'error',
                        status: 503,
                        message:
                            lock.kind === 'backoff'
                                ? 'Pricing rebuild is temporarily backing off after a failure.'
                                : 'Pricing is currently building. Please try again shortly.',
                        reason:
                            lock.kind === 'fresh'
                                ? 'cache_missing_after_fresh'
                                : lock.kind === 'backoff'
                                    ? 'build_backoff'
                                    : lock.kind === 'stale_meta'
                                        ? 'stale_meta_retry'
                                        : 'build_in_progress',
                    }
                );
            }

            const buildResult = await runLockedBuild(lock.token);
            if (buildResult.kind === 'ok') {
                return {
                    kind: 'ok',
                    pricing: copyPricingBlob(buildResult.blob),
                    builtAt: buildResult.blob.builtAt,
                    rebuilt: true,
                    fromMemory: false,
                };
            }

            const existing = await serveExisting(meta);
            if (existing) return existing;
            return {
                kind: 'error',
                status: buildResult.status,
                message: buildResult.message,
                reason: buildResult.reason,
                ...(buildResult.retryAfter !== undefined ? { retryAfter: buildResult.retryAfter } : {}),
                ...(buildResult.cause !== undefined ? { cause: buildResult.cause } : {}),
            };
        },

        async rebuildScheduled(): Promise<PricingBuildResult> {
            const lock = await deps.metaStore.tryAcquireBuildLock({
                nowMs: deps.nowMs(),
                staleAfterMs: PRICING_BUILD_LOCK_STALE_MS,
            });
            if (lock.kind !== 'acquired') {
                return {
                    kind: 'error',
                    status: 409,
                    message: 'Pricing build already in progress.',
                    reason: 'build_in_progress',
                };
            }
            return runLockedBuild(lock.token);
        },
    };
}

/** Chargeable billing units by entry kind (lowercase spellings). */
const CHARGEABLE_BILLING_UNITS: Record<FalPricingKind, ReadonlySet<string>> = {
    image: new Set(['image', 'images', 'units']),
    video: new Set(['video', 'videos', 'units']),
};

/**
 * Pure charging rule over one cached entry: the entry kind must
 * match the operation, the currency must be USD (no conversion
 * rates are held, so anything else fails closed), the billing
 * unit must be chargeable for that kind (see
 * CHARGEABLE_BILLING_UNITS), and the stored price must be a
 * positive integer. Any miss returns undefined; callers must
 * reject with 400 before reserve/upstream.
 *
 * Mappable units (case-insensitive) are the per-output spellings
 * Fal actually returns: `image`, `images`, and `units` for image
 * models (per image; the caller multiplies by the validated
 * `num_images`), and `video`, `videos`, and `units` for video
 * models (per generated video). The first successful Fal pricing
 * build on 2026-12-25 wrote 1202 entries with billing-unit
 * histogram image|images 219, image|units 97, video|units 77,
 * video|videos 33 — and zero literal `image`/`video` units, which
 * remain accepted for compatibility with existing fixtures.
 * Everything else fails closed because the request cannot price
 * it: per-second, per-megapixel, GPU/compute, token, step, and
 * credit units. `generations` is deliberately not mapped:
 * per-generation vs per-image billing is ambiguous, so it never
 * estimates a price either.
 */
export function unitPriceMicroUsdForEntry(
    entry: FalPricingEntry | undefined,
    kind: FalPricingKind,
): number | undefined {
    if (!entry || entry.kind !== kind) {
        return undefined;
    }
    if (entry.currency.toUpperCase() !== 'USD') {
        return undefined;
    }
    const normalizedUnit = entry.billingUnit.toLowerCase();
    if (!CHARGEABLE_BILLING_UNITS[kind].has(normalizedUnit)) {
        return undefined;
    }
    if (!Number.isInteger(entry.unitPriceMicroUsd) || entry.unitPriceMicroUsd <= 0) {
        return undefined;
    }
    return entry.unitPriceMicroUsd;
}

/**
 * Resolver over the global pricing reader. Reads cache-only
 * (`allowBuild: false`): pricing API calls happen only in builds,
 * never per user request. No blob at all (cold start) resolves to
 * undefined, so the caller fails closed.
 */
export function createFalPricingResolver(reader: FalPricingReader): FalMediaPricingResolver {
    return {
        async resolveUnitPriceMicroUsd(model: string, kind: FalPricingKind): Promise<number | undefined> {
            let resolution: PricingServeResult | undefined;
            try {
                resolution = await reader.getPricing({ refresh: false, allowBuild: false });
            } catch {
                return undefined;
            }
            if (resolution?.kind !== 'ok') {
                return undefined;
            }
            return unitPriceMicroUsdForEntry(resolution.pricing.entries[model], kind);
        },
    };
}
