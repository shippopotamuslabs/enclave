import { Bucket } from '@google-cloud/storage';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import {
    DiscoveredModel,
    normalizeProviderModels,
    UPSTREAM_ERROR_MESSAGE,
    upstreamErrorMessage,
} from './byokModelDiscovery';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';
import { BYOK_PROVIDER_MATRIX } from './byokProviderMatrix';

/**
 * ENC-1082: Global merged OpenRouter catalog builder & day-cache store.
 *
 * Fetches `GET /api/v1/models`, fans out per-model
 * `GET /api/v1/models/{author}/{slug}/endpoints` calls with bounded
 * concurrency and per-call retry, and merges them into one JSON blob
 * stored in Cloud Storage with a small Firestore meta document holding
 * `builtAt`, `modelCount`, and a single-flight `buildInProgress` lock.
 *
 * Function instances cache the parsed blob in memory keyed to
 * `meta.builtAt`, so each instance downloads the blob at most once per
 * build. Partial fan-out failures never replace an existing blob.
 */

export const CATALOG_META_COLLECTION = 'server_cache';
export const CATALOG_META_DOC_ID = 'openrouter_catalog_meta';
export const CATALOG_BLOB_PATH = 'server_cache/openrouter_catalog.json';

export const CATALOG_FRESHNESS_FLOOR_RC_PARAM = 'provided_catalog_freshness_floor_minutes';
export const DEFAULT_FRESHNESS_FLOOR_MINUTES = 30;
export const MIN_FRESHNESS_FLOOR_MINUTES = 15;
export const MAX_FRESHNESS_FLOOR_MINUTES = 30;

export const CATALOG_BUILD_LOCK_STALE_MS = 10 * 60 * 1000;
export const CATALOG_DEFAULT_CONCURRENCY = 12;
export const CATALOG_DEFAULT_MAX_RETRIES = 2;
const CATALOG_UPSTREAM_TIMEOUT_MS = 30_000;
const CATALOG_RETRY_BASE_MS = 250;
const CATALOG_RETRY_MAX_MS = 5_000;
const FLOOR_CACHE_TTL_MS = 5 * 60 * 1000;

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
    /** OpenRouter endpoint status (0 = online, negative values = degraded/down). */
    status: number;
    contextLength?: number;
    maxCompletionTokens?: number;
    pricing: OpenRouterEndpointPricing;
    uptimeLast30m?: number;
}

export interface MergedCatalogModel extends DiscoveredModel {
    endpoints: OpenRouterModelEndpoint[];
}

export interface MergedCatalogBlob {
    builtAt: number;
    modelCount: number;
    models: MergedCatalogModel[];
}

export interface CatalogMeta {
    builtAt: number;
    modelCount: number;
    blobPath: string;
    buildInProgress: boolean;
    buildStartedAt: number | null;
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
    | { kind: 'error'; status: number; message: string; retryAfter?: string; stats?: CatalogBuildStats };

export type CatalogServeResult =
    | { kind: 'ok'; models: MergedCatalogModel[]; builtAt: number; rebuilt: boolean; fromMemory: boolean }
    | { kind: 'error'; status: number; message: string; retryAfter?: string };

export interface CatalogMetaStore {
    read(): Promise<CatalogMeta | undefined>;
    tryAcquireBuildLock(nowMs: number, staleAfterMs: number): Promise<boolean>;
    commitBuild(meta: { builtAt: number; modelCount: number; blobPath: string }): Promise<void>;
    releaseBuildLock(): Promise<void>;
}

export interface CatalogBlobStore {
    read(path: string): Promise<MergedCatalogBlob | undefined>;
    write(path: string, blob: MergedCatalogBlob): Promise<number>;
}

export interface CatalogBuilderDeps {
    upstreamFetch: typeof fetch;
    nowMs: () => number;
    sleep?: (ms: number) => Promise<void>;
    concurrency?: number;
    maxRetries?: number;
    /** Optional bearer key if a non-management OpenRouter key is configured. */
    apiKey?: string;
}

export interface CatalogServiceDeps extends CatalogBuilderDeps {
    metaStore: CatalogMetaStore;
    blobStore: CatalogBlobStore;
    readFreshnessFloorMs: () => Promise<number>;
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

function perMillionField(pricing: unknown, key: string): number | undefined {
    if (!isRecord(pricing)) {
        return undefined;
    }
    const raw = pricing[key];
    const parsed = typeof raw === 'string' ? Number.parseFloat(raw) : typeof raw === 'number' ? raw : NaN;
    return Number.isFinite(parsed) && parsed >= 0 ? parsed * 1_000_000 : undefined;
}

function nonEmptyString(value: unknown): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

/**
 * Maps the live OpenRouter `/models` payload to normalized models:
 * the shared `normalizeProviderModels('openrouter', ...)` shape plus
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
        const status = finiteOrUndefined(raw.status) ?? 0;
        const contextLength = positiveFiniteOrUndefined(raw.context_length);
        const maxCompletionTokens = positiveFiniteOrUndefined(raw.max_completion_tokens);
        const uptimeLast30m = finiteOrUndefined(raw.uptime_last_30m);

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

        const endpoint: OpenRouterModelEndpoint = { name, providerName, tag, status, pricing };
        if (quantization !== undefined && quantization !== 'unknown') endpoint.quantization = quantization;
        if (contextLength !== undefined) endpoint.contextLength = contextLength;
        if (maxCompletionTokens !== undefined) endpoint.maxCompletionTokens = maxCompletionTokens;
        if (uptimeLast30m !== undefined) endpoint.uptimeLast30m = uptimeLast30m;
        endpoints.push(endpoint);
    }
    return endpoints;
}

/** True when a model has endpoint data and every endpoint is offline (status < 0). */
export function isModelAllProvidersDown(model: MergedCatalogModel): boolean {
    return model.endpoints.length > 0 && model.endpoints.every((ep) => ep.status < 0);
}

function encodeModelPath(modelId: string): string | undefined {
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

function requestHeaders(apiKey: string | undefined): Record<string, string> | undefined {
    return apiKey && apiKey.trim().length > 0
        ? { Authorization: `Bearer ${apiKey.trim()}` }
        : undefined;
}

type EndpointFetchOutcome =
    | { kind: 'ok'; endpoints: OpenRouterModelEndpoint[] }
    | { kind: 'not_found' }
    | { kind: 'error'; status: number };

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
        } catch {
            if (attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', status: 502 };
        }

        if (upstream.status === 404) {
            return { kind: 'not_found' };
        }

        if (upstream.status === 429 || upstream.status >= 500) {
            if (attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, upstream.headers.get('retry-after')));
                continue;
            }
            return { kind: 'error', status: upstream.status };
        }

        if (upstream.status < 200 || upstream.status >= 300) {
            return { kind: 'error', status: upstream.status };
        }

        let payload: unknown;
        try {
            payload = await upstream.json();
        } catch {
            if (attempt < maxRetries) {
                await sleep(retryDelayMs(attempt, null));
                continue;
            }
            return { kind: 'error', status: 502 };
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

/**
 * Fetches `/models`, fans out `/models/{id}/endpoints` in bounded parallel
 * batches with per-call retry, and returns a single merged catalog blob.
 * Any model whose endpoint fetch fails after retries fails the whole build
 * so callers never replace a good blob with a half-built catalog.
 */
export async function buildMergedOpenRouterCatalog(
    deps: CatalogBuilderDeps,
): Promise<CatalogBuildResult> {
    const startMs = deps.nowMs();
    const concurrency = Math.max(1, Math.floor(deps.concurrency ?? CATALOG_DEFAULT_CONCURRENCY));
    const maxRetries = Math.max(0, Math.floor(deps.maxRetries ?? CATALOG_DEFAULT_MAX_RETRIES));
    const sleep = deps.sleep ?? defaultSleep;
    const headers = requestHeaders(deps.apiKey);

    let listResp: Response;
    try {
        listResp = await deps.upstreamFetch(`${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models`, {
            method: 'GET',
            ...(headers ? { headers } : {}),
            redirect: 'manual',
            signal: AbortSignal.timeout(CATALOG_UPSTREAM_TIMEOUT_MS),
        });
    } catch {
        logger.warn('openrouter catalog build: models list fetch failed');
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    if (listResp.status < 200 || listResp.status >= 300) {
        let bodyText = '';
        try {
            bodyText = await listResp.text();
        } catch {
            return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
        }
        const retryAfter = listResp.headers.get('retry-after') ?? undefined;
        logger.warn('openrouter catalog build: models list upstream error', { status: listResp.status });
        return {
            kind: 'error',
            status: listResp.status,
            message: upstreamErrorMessage(bodyText),
            ...(retryAfter !== undefined ? { retryAfter } : {}),
        };
    }

    let listPayload: unknown;
    try {
        listPayload = await listResp.json();
    } catch {
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }
    const baseModels = dedupeModelsById(normalizeOpenRouterLiveModels(listPayload));
    if (!isRecord(listPayload) || !Array.isArray(listPayload.data) || baseModels.length === 0) {
        logger.warn('openrouter catalog build: malformed models list payload');
        return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
    }

    const merged: MergedCatalogModel[] = new Array(baseModels.length);
    let nextIndex = 0;
    let succeeded = 0;
    let notFound = 0;
    let failed = 0;
    let totalEndpoints = 0;
    let downModels = 0;
    let firstFailureStatus = 502;

    const worker = async (): Promise<void> => {
        while (true) {
            const idx = nextIndex++;
            if (idx >= baseModels.length) {
                return;
            }
            const model = baseModels[idx];
            const outcome = await fetchModelEndpointsWithRetry(model.id, deps, maxRetries, sleep);
            if (outcome.kind === 'ok') {
                const entry: MergedCatalogModel = { ...model, endpoints: outcome.endpoints };
                merged[idx] = entry;
                succeeded += 1;
                totalEndpoints += outcome.endpoints.length;
                if (isModelAllProvidersDown(entry)) {
                    downModels += 1;
                }
            } else if (outcome.kind === 'not_found') {
                merged[idx] = { ...model, endpoints: [] };
                notFound += 1;
            } else {
                if (failed === 0) {
                    firstFailureStatus = outcome.status;
                }
                failed += 1;
            }
        }
    };

    const workerCount = Math.min(concurrency, baseModels.length);
    await Promise.all(Array.from({ length: workerCount }, () => worker()));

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
        logger.warn('openrouter catalog build failed: keeping previous blob', stats);
        return {
            kind: 'error',
            status: firstFailureStatus,
            message: UPSTREAM_ERROR_MESSAGE,
            stats,
        };
    }

    return {
        kind: 'ok',
        blob: {
            builtAt,
            modelCount: merged.length,
            models: merged,
        },
        stats,
    };
}

/**
 * Parses and clamps the Remote Config freshness floor (15..30 minutes).
 * Falls back to 30 minutes when absent or invalid.
 */
export function parseFreshnessFloorMinutes(raw: unknown): number {
    const parsed =
        typeof raw === 'string'
            ? Number.parseFloat(raw.trim())
            : typeof raw === 'number'
                ? raw
                : NaN;
    if (!Number.isFinite(parsed) || parsed <= 0) {
        return DEFAULT_FRESHNESS_FLOOR_MINUTES;
    }
    return Math.min(MAX_FRESHNESS_FLOOR_MINUTES, Math.max(MIN_FRESHNESS_FLOOR_MINUTES, Math.floor(parsed)));
}

export function extractFreshnessFloorFromTemplate(template: unknown): number {
    if (!isRecord(template) || !isRecord(template.parameters)) {
        return DEFAULT_FRESHNESS_FLOOR_MINUTES;
    }
    const param = template.parameters[CATALOG_FRESHNESS_FLOOR_RC_PARAM];
    if (!isRecord(param) || !isRecord(param.defaultValue)) {
        return DEFAULT_FRESHNESS_FLOOR_MINUTES;
    }
    return parseFreshnessFloorMinutes(param.defaultValue.value);
}

export function createRemoteConfigFreshnessFloorReader(
    fetchTemplate: () => Promise<unknown> = () => admin.remoteConfig().getTemplate(),
    nowMs: () => number = () => Date.now(),
): () => Promise<number> {
    let cached: { floorMs: number; expiresAtMs: number } | undefined;
    return async () => {
        const now = nowMs();
        if (cached && now < cached.expiresAtMs) {
            return cached.floorMs;
        }
        let minutes = DEFAULT_FRESHNESS_FLOOR_MINUTES;
        try {
            minutes = extractFreshnessFloorFromTemplate(await fetchTemplate());
        } catch {
            logger.warn('openrouter catalog: failed to read freshness floor from Remote Config; using default');
        }
        const floorMs = minutes * 60 * 1000;
        cached = { floorMs, expiresAtMs: now + FLOOR_CACHE_TTL_MS };
        return floorMs;
    };
}

export interface OpenRouterCatalogService {
    /** Reads the global blob (instance-cached keyed to meta.builtAt). Triggers single-flight build when requested and past the freshness floor, or when no blob exists yet. */
    getCatalog(options?: { refresh?: boolean }): Promise<CatalogServeResult>;
    /** Runs a single-flight rebuild unconditionally (used by the daily scheduler). */
    rebuildScheduled(): Promise<CatalogBuildResult>;
}

/**
 * Coordinates the global Storage blob, Firestore meta doc, instance-local
 * memory cache (keyed to `meta.builtAt`), and single-flight refresh gated
 * by the Remote Config freshness floor.
 */
export function createOpenRouterCatalogService(deps: CatalogServiceDeps): OpenRouterCatalogService {
    let memoryEntry: MergedCatalogBlob | undefined;

    const loadBlobForMeta = async (meta: CatalogMeta): Promise<{ blob?: MergedCatalogBlob; fromMemory: boolean }> => {
        if (meta.builtAt <= 0) {
            return { blob: undefined, fromMemory: false };
        }
        if (memoryEntry && memoryEntry.builtAt === meta.builtAt && memoryEntry.models.length > 0) {
            return { blob: memoryEntry, fromMemory: true };
        }
        const downloaded = await deps.blobStore.read(meta.blobPath || CATALOG_BLOB_PATH);
        if (downloaded && downloaded.models.length > 0 && downloaded.builtAt > 0) {
            memoryEntry = downloaded;
            return { blob: downloaded, fromMemory: false };
        }
        return { blob: undefined, fromMemory: false };
    };

    const runLockedBuild = async (): Promise<CatalogBuildResult> => {
        try {
            const result = await buildMergedOpenRouterCatalog(deps);
            if (result.kind !== 'ok') {
                await deps.metaStore.releaseBuildLock();
                return result;
            }
            const blobBytes = await deps.blobStore.write(CATALOG_BLOB_PATH, result.blob);
            await deps.metaStore.commitBuild({
                builtAt: result.blob.builtAt,
                modelCount: result.blob.modelCount,
                blobPath: CATALOG_BLOB_PATH,
            });
            memoryEntry = result.blob;
            logger.info('openrouter catalog build complete', { ...result.stats, blobBytes });
            return result;
        } catch (error) {
            try {
                await deps.metaStore.releaseBuildLock();
            } catch {
                logger.warn('openrouter catalog build: failed to release build lock');
            }
            logger.error('openrouter catalog build: unexpected failure', {
                message: error instanceof Error ? error.message : String(error),
            });
            return { kind: 'error', status: 502, message: UPSTREAM_ERROR_MESSAGE };
        }
    };

    return {
        async getCatalog(options?: { refresh?: boolean }): Promise<CatalogServeResult> {
            const refresh = options?.refresh === true;
            const meta = await deps.metaStore.read();
            const currentBuiltAt = meta?.builtAt ?? 0;
            const hasBlob = currentBuiltAt > 0;

            if (hasBlob && meta) {
                if (!refresh) {
                    const loaded = await loadBlobForMeta(meta);
                    if (loaded.blob) {
                        return {
                            kind: 'ok',
                            models: [...loaded.blob.models],
                            builtAt: loaded.blob.builtAt,
                            rebuilt: false,
                            fromMemory: loaded.fromMemory,
                        };
                    }
                } else {
                    const floorMs = await deps.readFreshnessFloorMs();
                    if (deps.nowMs() - meta.builtAt < floorMs) {
                        const loaded = await loadBlobForMeta(meta);
                        if (loaded.blob) {
                            return {
                                kind: 'ok',
                                models: [...loaded.blob.models],
                                builtAt: loaded.blob.builtAt,
                                rebuilt: false,
                                fromMemory: loaded.fromMemory,
                            };
                        }
                    }
                }
            }

            // Either no blob exists yet, or caller requested refresh past the freshness floor.
            const acquired = await deps.metaStore.tryAcquireBuildLock(
                deps.nowMs(),
                CATALOG_BUILD_LOCK_STALE_MS,
            );
            if (!acquired) {
                if (meta && hasBlob) {
                    const loaded = await loadBlobForMeta(meta);
                    if (loaded.blob) {
                        return {
                            kind: 'ok',
                            models: [...loaded.blob.models],
                            builtAt: loaded.blob.builtAt,
                            rebuilt: false,
                            fromMemory: loaded.fromMemory,
                        };
                    }
                }
                return { kind: 'error', status: 503, message: 'Catalog is currently building. Please try again shortly.' };
            }

            const buildResult = await runLockedBuild();
            if (buildResult.kind === 'ok') {
                return {
                    kind: 'ok',
                    models: [...buildResult.blob.models],
                    builtAt: buildResult.blob.builtAt,
                    rebuilt: true,
                    fromMemory: false,
                };
            }

            // Failed rebuild never replaces an existing good blob.
            if (meta && hasBlob) {
                const loaded = await loadBlobForMeta(meta);
                if (loaded.blob) {
                    return {
                        kind: 'ok',
                        models: [...loaded.blob.models],
                        builtAt: loaded.blob.builtAt,
                        rebuilt: false,
                        fromMemory: loaded.fromMemory,
                    };
                }
            }
            return {
                kind: 'error',
                status: buildResult.status,
                message: buildResult.message,
                ...(buildResult.retryAfter !== undefined ? { retryAfter: buildResult.retryAfter } : {}),
            };
        },

        async rebuildScheduled(): Promise<CatalogBuildResult> {
            const acquired = await deps.metaStore.tryAcquireBuildLock(
                deps.nowMs(),
                CATALOG_BUILD_LOCK_STALE_MS,
            );
            if (!acquired) {
                logger.info('openrouter catalog scheduled build: skipped because build already in progress');
                return { kind: 'error', status: 409, message: 'Catalog build already in progress.' };
            }
            return runLockedBuild();
        },
    };
}

export function createFirestoreCatalogMetaStore(
    db: admin.firestore.Firestore,
): CatalogMetaStore {
    const docRef = () => db.collection(CATALOG_META_COLLECTION).doc(CATALOG_META_DOC_ID);

    return {
        async read(): Promise<CatalogMeta | undefined> {
            const snap = await docRef().get();
            if (!snap.exists) {
                return undefined;
            }
            const data = snap.data();
            if (!isRecord(data)) {
                return undefined;
            }
            const builtAt = finiteOrUndefined(data.builtAt) ?? 0;
            const modelCount = finiteOrUndefined(data.modelCount) ?? 0;
            const blobPath = nonEmptyString(data.blobPath) ?? CATALOG_BLOB_PATH;
            const buildInProgress = data.buildInProgress === true;
            const buildStartedAt = finiteOrUndefined(data.buildStartedAt) ?? null;
            return { builtAt, modelCount, blobPath, buildInProgress, buildStartedAt };
        },

        async tryAcquireBuildLock(nowMs: number, staleAfterMs: number): Promise<boolean> {
            const ref = docRef();
            return db.runTransaction(async (tx) => {
                const snap = await tx.get(ref);
                const data = snap.exists ? snap.data() : undefined;
                const inProgress = isRecord(data) && data.buildInProgress === true;
                const startedAt = isRecord(data) ? finiteOrUndefined(data.buildStartedAt) : undefined;
                if (inProgress && startedAt !== undefined && nowMs - startedAt < staleAfterMs) {
                    return false;
                }
                tx.set(
                    ref,
                    {
                        buildInProgress: true,
                        buildStartedAt: nowMs,
                    },
                    { merge: true },
                );
                return true;
            });
        },

        async commitBuild(meta: { builtAt: number; modelCount: number; blobPath: string }): Promise<void> {
            await docRef().set({
                builtAt: meta.builtAt,
                modelCount: meta.modelCount,
                blobPath: meta.blobPath,
                buildInProgress: false,
                buildStartedAt: null,
            });
        },

        async releaseBuildLock(): Promise<void> {
            await docRef().set(
                {
                    buildInProgress: false,
                    buildStartedAt: null,
                },
                { merge: true },
            );
        },
    };
}

export function createStorageCatalogBlobStore(bucket: Bucket): CatalogBlobStore {
    return {
        async read(path: string): Promise<MergedCatalogBlob | undefined> {
            const file = bucket.file(path);
            const [exists] = await file.exists();
            if (!exists) {
                return undefined;
            }
            const [buf] = await file.download();
            let parsed: unknown;
            try {
                parsed = JSON.parse(buf.toString('utf8'));
            } catch {
                logger.warn('openrouter catalog: corrupt blob JSON in Storage', { path });
                return undefined;
            }
            if (
                !isRecord(parsed) ||
                typeof parsed.builtAt !== 'number' ||
                !Number.isFinite(parsed.builtAt) ||
                !Array.isArray(parsed.models)
            ) {
                return undefined;
            }
            return {
                builtAt: parsed.builtAt,
                modelCount: finiteOrUndefined(parsed.modelCount) ?? parsed.models.length,
                models: parsed.models as MergedCatalogModel[],
            };
        },

        async write(path: string, blob: MergedCatalogBlob): Promise<number> {
            const json = Buffer.from(JSON.stringify(blob), 'utf8');
            await bucket.file(path).save(json, {
                contentType: 'application/json; charset=utf-8',
                resumable: false,
                metadata: { cacheControl: 'no-store' },
            });
            return json.byteLength;
        },
    };
}
