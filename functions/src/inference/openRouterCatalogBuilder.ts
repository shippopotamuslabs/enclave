import {
    DiscoveredModel,
    normalizeProviderModels,
    perMillionField,
    UPSTREAM_ERROR_MESSAGE,
    upstreamErrorMessage,
} from './byokModelDiscovery';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';
import { BYOK_PROVIDER_MATRIX } from './byokProviderMatrix';
import {
    CATALOG_BUILD_FAILURE_BACKOFF_MS,
    CATALOG_BUILD_LOCK_STALE_MS,
    CatalogBlobStore,
    CatalogMeta,
    CatalogMetaStore,
    isLockActive,
    versionedCatalogBlobPath,
} from './openRouterCatalogStore';

/**
 * ENC-1082: Global merged OpenRouter catalog builder & single-flight service.
 *
 * Fetches `GET /api/v1/models`, fans out per-model
 * `GET /api/v1/models/{author}/{slug}/endpoints` calls with bounded
 * concurrency and per-call retry, and merges them into one JSON blob.
 *
 * Diagnostics are returned in result objects (never logged alongside a
 * returned error) so the outer HTTP or scheduled handler logs once.
 */

export const CATALOG_DEFAULT_CONCURRENCY = 12;
export const CATALOG_DEFAULT_MAX_RETRIES = 2;
export const OPENROUTER_RANKINGS_DAILY_URL = 'https://openrouter.ai/api/v1/datasets/rankings-daily';
export const OPENROUTER_TRENDING_WINDOW_DAYS = 7;
export const OPENROUTER_TRENDING_LIMIT = 10;
const CATALOG_UPSTREAM_TIMEOUT_MS = 30_000;
const CATALOG_RETRY_BASE_MS = 250;
const CATALOG_RETRY_MAX_MS = 5_000;
const ISO_DAY_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const NON_NEGATIVE_INT_REGEX = /^\d+$/;
const DAY_MS = 24 * 60 * 60 * 1000;

export interface OpenRouterEndpointPricing {
    promptUsdPerMillion?: number;
    completionUsdPerMillion?: number;
    cacheReadUsdPerMillion?: number;
    cacheWriteUsdPerMillion?: number;
    discount?: number;
}

export interface OpenRouterModelEndpoint {
    name: string;
    providerName: string;
    tag: string;
    quantization?: string;
    /** OpenRouter endpoint status (0 = online, negative = degraded/down); omitted when absent. */
    status?: number;
    contextLength?: number;
    maxCompletionTokens?: number;
    pricing: OpenRouterEndpointPricing;
    uptimeLast30m?: number;
    uptimeLast1d?: number;
}

export interface MergedCatalogModel extends DiscoveredModel {
    endpoints: OpenRouterModelEndpoint[];
    /**
     * ENC-1306: true when every endpoint requires data collection, so
     * the model only serves under `data_collection: allow`. Computed
     * here, in the catalog builder, on every build; absent on blobs
     * built before ENC-1306 (read as false).
     */
    requiresDataCollection?: boolean;
}

export interface MergedCatalogBlob {
    builtAt: number;
    modelCount: number;
    models: MergedCatalogModel[];
    /**
     * ENC-1331: weekly top model slugs aggregated from OpenRouter's
     * `GET /api/v1/datasets/rankings-daily` over the trailing 7 UTC days.
     * Absent on blobs built before ENC-1331 (read as empty array).
     */
    trendingModelIds?: string[];
}

export interface CatalogBuildStats {
    totalModels: number;
    succeeded: number;
    notFound: number;
    failed: number;
    totalEndpoints: number;
    downModels: number;
    durationMs: number;
    builtAt: number;
}

export type CatalogBuildResult =
    | { kind: 'ok'; blob: MergedCatalogBlob; stats: CatalogBuildStats }
    | {
          kind: 'error';
          status: number;
          message: string;
          reason: string;
          retryAfter?: string;
          stats?: CatalogBuildStats;
          cause?: unknown;
      };

export type LiveModelsFetchResult =
    | { kind: 'ok'; models: DiscoveredModel[] }
    | { kind: 'error'; status: number; message: string; reason: string; retryAfter?: string; cause?: unknown };

export type CatalogServeResult =
    | {
          kind: 'ok';
          models: MergedCatalogModel[];
          builtAt: number;
          rebuilt: boolean;
          fromMemory: boolean;
          trendingModelIds?: string[];
      }
    | { kind: 'error'; status: number; message: string; reason: string; retryAfter?: string; cause?: unknown };

export interface CatalogBuilderDeps {
    upstreamFetch: typeof fetch;
    nowMs: () => number;
    sleep?: (ms: number) => Promise<void>;
    concurrency?: number;
    maxRetries?: number;
    /** Optional bearer key if a non-management OpenRouter key is configured. */
    apiKey?: string;
}

export interface CatalogServiceDeps {
    metaStore: CatalogMetaStore;
    blobStore: CatalogBlobStore;
    readFreshnessFloorMs: () => Promise<number>;
    buildCatalog: () => Promise<CatalogBuildResult>;
    nowMs: () => number;
    onBuildCommitted?: (info: { stats: CatalogBuildStats; blobBytes: number; blobPath: string }) => void;
    onBlobCorruption?: (info: { path: string; reason: string; cause?: unknown }) => void;
}

function defaultSleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

function positiveFiniteOrUndefined(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : undefined;
}

function finiteOrUndefined(value: unknown): number | undefined {
    return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

async function cancelBodySafely(response: Response): Promise<void> {
    try {
        await response.body?.cancel();
    } catch {
        // Response body cancellation is best-effort connection cleanup.
    }
}

function requestHeaders(apiKey: string | undefined): Record<string, string> | undefined {
    return apiKey && apiKey.trim().length > 0
        ? { Authorization: `Bearer ${apiKey.trim()}` }
        : undefined;
}

function isRetryableNetworkError(error: unknown): boolean {
    return error instanceof Error;
}

/**
 * Single owner of OpenRouter `/models` normalization: the shared
 * `normalizeProviderModels('openrouter', ...)` shape plus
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
        const maxOutput = positiveFiniteOrUndefined(topProvider?.max_completion_tokens);
        if (maxOutput !== undefined && !maxOutputById.has(row.id)) {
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

export function normalizeOpenRouterEndpoints(payload: unknown): OpenRouterModelEndpoint[] | undefined {
    if (!isRecord(payload) || !isRecord(payload.data) || !Array.isArray(payload.data.endpoints)) {
        return undefined;
    }
    const endpoints: OpenRouterModelEndpoint[] = [];
    for (const raw of payload.data.endpoints) {
        if (!isRecord(raw)) {
            continue;
        }
        const providerName = nonEmptyString(raw.provider_name);
        const tag = nonEmptyString(raw.tag) ?? providerName?.toLowerCase().replace(/\s+/g, '-');
        if (!providerName || !tag) {
            continue;
        }
        const name = nonEmptyString(raw.name) ?? providerName;
        const quantization = nonEmptyString(raw.quantization);
        const status = finiteOrUndefined(raw.status);
        const contextLength = positiveFiniteOrUndefined(raw.context_length);
        const maxCompletionTokens = positiveFiniteOrUndefined(raw.max_completion_tokens);
        const uptimeLast30m = finiteOrUndefined(raw.uptime_last_30m);
        const uptimeLast1d = finiteOrUndefined(raw.uptime_last_1d);

        const pricing: OpenRouterEndpointPricing = {};
        const prompt = perMillionField(raw.pricing, 'prompt');
        const completion = perMillionField(raw.pricing, 'completion');
        const cacheRead = perMillionField(raw.pricing, 'input_cache_read');
        const cacheWrite = perMillionField(raw.pricing, 'input_cache_write');
        const discount = isRecord(raw.pricing) ? nonNegativeFiniteNumber(raw.pricing.discount) : undefined;
        if (prompt !== undefined) pricing.promptUsdPerMillion = prompt;
        if (completion !== undefined) pricing.completionUsdPerMillion = completion;
        if (cacheRead !== undefined) pricing.cacheReadUsdPerMillion = cacheRead;
        if (cacheWrite !== undefined) pricing.cacheWriteUsdPerMillion = cacheWrite;
        if (discount !== undefined) pricing.discount = discount;

        const endpoint: OpenRouterModelEndpoint = { name, providerName, tag, pricing };
        if (status !== undefined) endpoint.status = status;
        if (quantization !== undefined && quantization !== 'unknown') endpoint.quantization = quantization;
        if (contextLength !== undefined) endpoint.contextLength = contextLength;
        if (maxCompletionTokens !== undefined) endpoint.maxCompletionTokens = maxCompletionTokens;
        if (uptimeLast30m !== undefined) endpoint.uptimeLast30m = uptimeLast30m;
        if (uptimeLast1d !== undefined) endpoint.uptimeLast1d = uptimeLast1d;
        endpoints.push(endpoint);
    }
    return endpoints;
}

/**
 * ENC-1306: an endpoint requires data collection when it cannot serve
 * under `data_collection: deny`. OpenRouter's public endpoints payload
 * carries no data-policy field, so the classifying live signal is the
 * endpoint's own pricing: free endpoints (prompt and completion both
 * exactly zero) are the ones published under the Free model training
 * policy that 404s under deny (ENC-1305). Missing pricing on either
 * side does not classify, so it never requires collection here.
 */
export function endpointRequiresDataCollection(endpoint: OpenRouterModelEndpoint): boolean {
    return (
        endpoint.pricing.promptUsdPerMillion === 0 &&
        endpoint.pricing.completionUsdPerMillion === 0
    );
}

/** True when a model has endpoints and none can serve under `data_collection: deny`. */
export function modelRequiresDataCollection(
    endpoints: readonly OpenRouterModelEndpoint[],
): boolean {
    return endpoints.length > 0 && endpoints.every(endpointRequiresDataCollection);
}

/** True when a model has endpoint data and every endpoint carries a known negative (down) status. */
export function isModelAllProvidersDown(model: MergedCatalogModel): boolean {
    return (
        model.endpoints.length > 0 &&
        model.endpoints.every((ep) => ep.status !== undefined && ep.status < 0)
    );
}

/**
 * Shared OpenRouter `/models` fetch boundary used by both the catalog
 * builder and `providedLiveCatalog`. Never logs returned errors.
 */
export async function fetchOpenRouterLiveModels(params: {
    upstreamFetch: typeof fetch;
    apiKey?: string;
}): Promise<LiveModelsFetchResult> {
    const url = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models`;
    const headers = requestHeaders(params.apiKey);
    let upstream: Response;
    try {
        upstream = await params.upstreamFetch(url, {
            method: 'GET',
            ...(headers ? { headers } : {}),
            redirect: 'manual',
            signal: AbortSignal.timeout(CATALOG_UPSTREAM_TIMEOUT_MS),
        });
    } catch (error) {
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE, reason: 'models_fetch_failed', cause: error };
    }
    if (upstream.status < 200 || upstream.status >= 300) {
        let bodyText: string;
        try {
            bodyText = await upstream.text();
        } catch (error) {
            return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE, reason: 'models_error_body_failed', cause: error };
        }
        const retryAfter = upstream.headers.get('retry-after') ?? undefined;
        return {
            kind: 'error',
            status: upstream.status,
            message: upstreamErrorMessage(bodyText),
            reason: 'models_upstream_error',
            ...(retryAfter !== undefined ? { retryAfter } : {}),
        };
    }
    let payload: unknown;
    try {
        payload = await upstream.json();
    } catch (error) {
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE, reason: 'models_invalid_json', cause: error };
    }
    const models = normalizeOpenRouterLiveModels(payload);
    if (!isRecord(payload) || !Array.isArray(payload.data) || models.length === 0) {
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE, reason: 'models_malformed_payload' };
    }
    return { kind: 'ok', models };
}

export function encodeModelPath(modelId: string): string | undefined {
    const trimmed = modelId.trim();
    if (!trimmed || trimmed.includes('?') || trimmed.includes('#') || trimmed.includes('..')) {
        return undefined;
    }
    const parts = trimmed.split('/').filter((segment) => segment.length > 0);
    if (parts.length === 0) {
        return undefined;
    }
    // Keep ':' literal for suffixes like ':free' per RFC 3986 path segments.
    return parts.map((segment) => encodeURIComponent(segment).replace(/%3A/gi, ':')).join('/');
}

function retryDelayMs(attempt: number, retryAfterHeader: string | null): number {
    if (retryAfterHeader) {
        const seconds = Number.parseFloat(retryAfterHeader);
        if (Number.isFinite(seconds) && seconds > 0) {
            return Math.min(Math.round(seconds * 1000), CATALOG_RETRY_MAX_MS);
        }
    }
    return Math.min(CATALOG_RETRY_BASE_MS * Math.pow(2, attempt), CATALOG_RETRY_MAX_MS);
}

type EndpointFetchOutcome =
    | { kind: 'ok'; endpoints: OpenRouterModelEndpoint[] }
    | { kind: 'not_found' }
    | { kind: 'error'; status: number; cause?: unknown };

async function fetchModelEndpointsWithRetry(
    modelId: string,
    deps: CatalogBuilderDeps,
    maxRetries: number,
    sleep: (ms: number) => Promise<void>,
): Promise<EndpointFetchOutcome> {
    const encoded = encodeModelPath(modelId);
    if (!encoded) {
        return { kind: 'not_found' };
    }
    const url = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models/${encoded}/endpoints`;
    const headers = requestHeaders(deps.apiKey);

    for (let attempt = 0; attempt <= maxRetries; attempt++) {
        let upstream: Response;
        try {
            upstream = await deps.upstreamFetch(url, {
                method: 'GET',
                ...(headers ? { headers } : {}),
                redirect: 'manual',
                signal: AbortSignal.timeout(CATALOG_UPSTREAM_TIMEOUT_MS),
            });
        } catch (error) {
            if (isRetryableNetworkError(error) && attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', status: 502, cause: error };
        }

        if (upstream.status === 404) {
            await cancelBodySafely(upstream);
            return { kind: 'not_found' };
        }

        if (upstream.status === 429 || upstream.status >= 500) {
            const retryAfter = upstream.headers.get('retry-after');
            await cancelBodySafely(upstream);
            if (attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, retryAfter));
                continue;
            }
            return { kind: 'error', status: upstream.status };
        }

        if (upstream.status < 200 || upstream.status >= 300) {
            await cancelBodySafely(upstream);
            return { kind: 'error', status: upstream.status };
        }

        let payload: unknown;
        try {
            payload = await upstream.json();
        } catch (error) {
            if (error instanceof SyntaxError && attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', status: 502, cause: error };
        }
        const endpoints = normalizeOpenRouterEndpoints(payload);
        if (endpoints === undefined) {
            return { kind: 'error', status: 502 };
        }
        return { kind: 'ok', endpoints };
    }
    return { kind: 'error', status: 502 };
}

function dedupeModelsById(models: DiscoveredModel[]): DiscoveredModel[] {
    const seen = new Set<string>();
    const result: DiscoveredModel[] = [];
    for (const model of models) {
        if (seen.has(model.id)) {
            continue;
        }
        seen.add(model.id);
        result.push(model);
    }
    return result;
}

function parseUtcDayMs(raw: unknown): number | undefined {
    if (typeof raw !== 'string' || !ISO_DAY_REGEX.test(raw)) {
        return undefined;
    }
    const [year, month, day] = raw.split('-').map((part) => Number.parseInt(part, 10));
    const ms = Date.UTC(year, month - 1, day);
    const check = new Date(ms);
    if (
        check.getUTCFullYear() !== year ||
        check.getUTCMonth() !== month - 1 ||
        check.getUTCDate() !== day
    ) {
        return undefined;
    }
    return ms;
}

/**
 * ENC-1331: aggregates OpenRouter `rankings-daily` rows across the trailing
 * 7 UTC days (anchored to `meta.end_date` or the latest valid row date) by
 * summing `BigInt(total_tokens)` per `model_permaslug`, excluding `"other"`.
 */
export function aggregateWeeklyTrendingModelIds(
    payload: unknown,
    limit: number = OPENROUTER_TRENDING_LIMIT,
    windowDays: number = OPENROUTER_TRENDING_WINDOW_DAYS,
): string[] {
    if (!isRecord(payload) || !Array.isArray(payload.data) || limit <= 0 || windowDays <= 0) {
        return [];
    }
    let anchorDayMs = isRecord(payload.meta) ? parseUtcDayMs(payload.meta.end_date) : undefined;
    if (anchorDayMs === undefined) {
        for (const row of payload.data) {
            if (!isRecord(row)) continue;
            const dayMs = parseUtcDayMs(row.date);
            if (dayMs !== undefined && (anchorDayMs === undefined || dayMs > anchorDayMs)) {
                anchorDayMs = dayMs;
            }
        }
    }
    if (anchorDayMs === undefined) {
        return [];
    }
    const minDayMs = anchorDayMs - (windowDays - 1) * DAY_MS;
    const totals = new Map<string, bigint>();
    for (const row of payload.data) {
        if (!isRecord(row)) continue;
        const dayMs = parseUtcDayMs(row.date);
        if (dayMs === undefined || dayMs < minDayMs || dayMs > anchorDayMs) continue;
        const slug = nonEmptyString(row.model_permaslug);
        if (!slug || slug.toLowerCase() === 'other') continue;
        const rawTokens = row.total_tokens;
        if (typeof rawTokens !== 'string' || !NON_NEGATIVE_INT_REGEX.test(rawTokens)) continue;
        const tokens = BigInt(rawTokens);
        totals.set(slug, (totals.get(slug) ?? BigInt(0)) + tokens);
    }
    return [...totals.entries()]
        .sort((a, b) => (b[1] > a[1] ? 1 : b[1] < a[1] ? -1 : a[0].localeCompare(b[0])))
        .slice(0, limit)
        .map(([slug]) => slug);
}

/**
 * Best-effort fetch of weekly trending model slugs from OpenRouter Data API.
 * Always resolves to `[]` when unauthorized, rate-limited, or unavailable so
 * catalog builds never fail due to rankings unavailability.
 */
export async function fetchWeeklyTrendingModelIds(params: {
    upstreamFetch: typeof fetch;
    apiKey?: string;
}): Promise<string[]> {
    const headers = requestHeaders(params.apiKey);
    let upstream: Response;
    try {
        upstream = await params.upstreamFetch(OPENROUTER_RANKINGS_DAILY_URL, {
            method: 'GET',
            ...(headers ? { headers } : {}),
            redirect: 'manual',
            signal: AbortSignal.timeout(CATALOG_UPSTREAM_TIMEOUT_MS),
        });
    } catch {
        return [];
    }
    if (upstream.status < 200 || upstream.status >= 300) {
        await cancelBodySafely(upstream);
        return [];
    }
    try {
        const payload: unknown = await upstream.json();
        return aggregateWeeklyTrendingModelIds(payload);
    } catch {
        return [];
    }
}

/**
 * Fetches `/models`, fans out `/models/{id}/endpoints` in bounded parallel
 * batches with per-call retry, and returns a single merged catalog blob.
 * Any model whose endpoint fetch fails after retries fails the whole build.
 */
export async function buildMergedOpenRouterCatalog(
    deps: CatalogBuilderDeps,
): Promise<CatalogBuildResult> {
    const startMs = deps.nowMs();
    const concurrency = Math.max(1, Math.floor(deps.concurrency ?? CATALOG_DEFAULT_CONCURRENCY));
    const maxRetries = Math.max(0, Math.floor(deps.maxRetries ?? CATALOG_DEFAULT_MAX_RETRIES));
    const sleep = deps.sleep ?? defaultSleep;

    const listResult = await fetchOpenRouterLiveModels({
        upstreamFetch: deps.upstreamFetch,
        apiKey: deps.apiKey,
    });
    if (listResult.kind === 'error') {
        return listResult;
    }

    const baseModels = dedupeModelsById(listResult.models);
    const merged: MergedCatalogModel[] = new Array(baseModels.length);
    let nextIndex = 0;
    let succeeded = 0;
    let notFound = 0;
    let failed = 0;
    let totalEndpoints = 0;
    let downModels = 0;
    let firstFailureStatus = 502;
    let firstFailureCause: unknown;

    const worker = async (): Promise<void> => {
        while (true) {
            const idx = nextIndex++;
            if (idx >= baseModels.length) {
                return;
            }
            const model = baseModels[idx];
            const outcome = await fetchModelEndpointsWithRetry(model.id, deps, maxRetries, sleep);
            if (outcome.kind === 'ok') {
                const entry: MergedCatalogModel = {
                    ...model,
                    endpoints: outcome.endpoints,
                    requiresDataCollection: modelRequiresDataCollection(outcome.endpoints),
                };
                merged[idx] = entry;
                succeeded += 1;
                totalEndpoints += outcome.endpoints.length;
                if (isModelAllProvidersDown(entry)) {
                    downModels += 1;
                }
            } else if (outcome.kind === 'not_found') {
                merged[idx] = { ...model, endpoints: [], requiresDataCollection: false };
                notFound += 1;
            } else {
                if (failed === 0) {
                    firstFailureStatus = outcome.status;
                    firstFailureCause = outcome.cause;
                }
                failed += 1;
            }
        }
    };

    const trendingPromise = fetchWeeklyTrendingModelIds({
        upstreamFetch: deps.upstreamFetch,
        apiKey: deps.apiKey,
    });
    await Promise.all(Array.from({ length: Math.min(concurrency, baseModels.length) }, () => worker()));
    const trendingModelIds = await trendingPromise;

    const builtAt = deps.nowMs();
    const stats: CatalogBuildStats = {
        totalModels: baseModels.length,
        succeeded,
        notFound,
        failed,
        totalEndpoints,
        downModels,
        durationMs: Math.max(0, builtAt - startMs),
        builtAt,
    };

    if (failed > 0) {
        return {
            kind: 'error',
            status: firstFailureStatus,
            message: UPSTREAM_ERROR_MESSAGE,
            reason: 'partial_fanout_failure',
            stats,
            ...(firstFailureCause !== undefined ? { cause: firstFailureCause } : {}),
        };
    }

    return {
        kind: 'ok',
        blob: { builtAt, modelCount: merged.length, models: merged, trendingModelIds },
        stats,
    };
}

export interface OpenRouterCatalogReader {
    /** Reads the global blob (instance-cached keyed to meta.builtAt). Triggers single-flight build when requested and past the freshness floor, or when no blob exists yet (unless `allowBuild` is false). */
    getCatalog(options?: { refresh?: boolean; allowBuild?: boolean }): Promise<CatalogServeResult>;
}

export interface OpenRouterCatalogService extends OpenRouterCatalogReader {
    /** Runs a single-flight rebuild unconditionally (used by the daily scheduler). */
    rebuildScheduled(): Promise<CatalogBuildResult>;
}

/**
 * Coordinates the versioned Storage blob, fenced Firestore build lock,
 * instance-local memory cache (keyed to `meta.builtAt`), and freshness floor.
 */
export function createOpenRouterCatalogService(deps: CatalogServiceDeps): OpenRouterCatalogService {
    let memoryEntry: MergedCatalogBlob | undefined;

    const loadBlobForMeta = async (
        meta: CatalogMeta,
    ): Promise<{ blob?: MergedCatalogBlob; fromMemory: boolean }> => {
        if (meta.builtAt <= 0 || !meta.blobPath) {
            return { blob: undefined, fromMemory: false };
        }
        if (memoryEntry && memoryEntry.builtAt === meta.builtAt && memoryEntry.models.length > 0) {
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
        if (readResult.blob.builtAt !== meta.builtAt || readResult.blob.models.length === 0) {
            deps.onBlobCorruption?.({ path: meta.blobPath, reason: 'built_at_mismatch' });
            return { blob: undefined, fromMemory: false };
        }
        memoryEntry = readResult.blob;
        return { blob: readResult.blob, fromMemory: false };
    };

    const serveExisting = async (meta: CatalogMeta | undefined): Promise<CatalogServeResult | undefined> => {
        if (!meta || meta.builtAt <= 0) {
            return undefined;
        }
        const loaded = await loadBlobForMeta(meta);
        if (!loaded.blob) {
            return undefined;
        }
        return {
            kind: 'ok',
            models: [...loaded.blob.models],
            builtAt: loaded.blob.builtAt,
            rebuilt: false,
            fromMemory: loaded.fromMemory,
            trendingModelIds: [...(loaded.blob.trendingModelIds ?? [])],
        };
    };

    const runLockedBuild = async (token: string): Promise<CatalogBuildResult> => {
        try {
            const result = await deps.buildCatalog();
            if (result.kind !== 'ok') {
                await deps.metaStore.releaseBuildLock(token, deps.nowMs());
                return result;
            }
            const nextBlobPath = versionedCatalogBlobPath(result.blob.builtAt, token);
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
                    message: 'Catalog build lock was lost before commit.',
                    reason: 'lock_lost',
                    stats: result.stats,
                };
            }
            memoryEntry = result.blob;
            if (commitResult.previousBlobPath && commitResult.previousBlobPath !== nextBlobPath) {
                await deps.blobStore.delete?.(commitResult.previousBlobPath);
            }
            deps.onBuildCommitted?.({ stats: result.stats, blobBytes, blobPath: nextBlobPath });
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
                message: UPSTREAM_ERROR_MESSAGE,
                reason: 'build_threw',
                cause: error,
            };
        }
    };

    return {
        async getCatalog(options?: { refresh?: boolean; allowBuild?: boolean }): Promise<CatalogServeResult> {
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
                    message: 'Catalog cache is not currently available.',
                    reason: 'cache_unavailable',
                };
            }

            if (isLockActive(meta, deps.nowMs(), CATALOG_BUILD_LOCK_STALE_MS)) {
                return (
                    (await serveExisting(meta)) ?? {
                        kind: 'error',
                        status: 503,
                        message: 'Catalog is currently building. Please try again shortly.',
                        reason: 'build_in_progress',
                    }
                );
            }

            const lock = await deps.metaStore.tryAcquireBuildLock({
                nowMs: deps.nowMs(),
                staleAfterMs: CATALOG_BUILD_LOCK_STALE_MS,
                failureBackoffMs: CATALOG_BUILD_FAILURE_BACKOFF_MS,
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
                                ? 'Catalog rebuild is temporarily backing off after a failure.'
                                : 'Catalog is currently building. Please try again shortly.',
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
                    models: [...buildResult.blob.models],
                    builtAt: buildResult.blob.builtAt,
                    rebuilt: true,
                    fromMemory: false,
                    trendingModelIds: [...(buildResult.blob.trendingModelIds ?? [])],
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

        async rebuildScheduled(): Promise<CatalogBuildResult> {
            const lock = await deps.metaStore.tryAcquireBuildLock({
                nowMs: deps.nowMs(),
                staleAfterMs: CATALOG_BUILD_LOCK_STALE_MS,
            });
            if (lock.kind !== 'acquired') {
                return {
                    kind: 'error',
                    status: 409,
                    message: 'Catalog build already in progress.',
                    reason: 'build_in_progress',
                };
            }
            return runLockedBuild(lock.token);
        },
    };
}
