import * as admin from 'firebase-admin';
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
} from './byokModelDiscovery';
import { isRecord, runByokGate } from './byokShared';
import { BYOK_PROVIDER_MATRIX } from './byokProviderMatrix';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';
import { createFirestoreKeyProvisioningRepository } from './keyProvisioning';
import {
    createDefaultUpstreamKeyResolver,
    KeyNotProvisionedError,
    UpstreamKeyResolver,
} from './upstreamKeyResolver';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
} from './userKeyStore';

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
 * and returns `{models}`. The curated `INFERENCE_CATALOG` and the
 * proxy's catalog validation are untouched; metering acceptance is
 * a separate ticket.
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
const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

export interface LiveCatalogCache {
    read(nowMs: number): DiscoveredModel[] | undefined;
    write(models: DiscoveredModel[], nowMs: number): void;
}

export function createInMemoryLiveCatalogCache(
    ttlMs: number = LIVE_CATALOG_CACHE_TTL_MS,
): LiveCatalogCache {
    let entry: { models: DiscoveredModel[]; expiresAtMs: number } | undefined;
    return {
        read(nowMs: number): DiscoveredModel[] | undefined {
            if (entry && nowMs < entry.expiresAtMs) {
                return entry.models;
            }
            if (entry) {
                entry = undefined;
            }
            return undefined;
        },
        write(models: DiscoveredModel[], nowMs: number): void {
            entry = { models, expiresAtMs: nowMs + ttlMs };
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
        if (typeof maxOutput === 'number' && Number.isFinite(maxOutput) && maxOutput > 0) {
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

function upstreamErrorMessage(bodyText: string): string {
    try {
        const parsed: unknown = JSON.parse(bodyText);
        if (isRecord(parsed) && isRecord(parsed.error) && typeof parsed.error.message === 'string') {
            return parsed.error.message;
        }
    } catch {
        // Non-JSON upstream body: fall through to the generic message.
    }
    return UPSTREAM_ERROR_MESSAGE;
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
    const uid = await runByokGate(req, res, deps, {
        unauthenticated: 'User must be logged in to fetch the model catalog.',
        rateLimited: 'Model catalog rate limit exceeded. Please try again later.',
    });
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
            if (error instanceof KeyNotProvisionedError || httpErrorCode(error) === 'key_not_provisioned') {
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
        const url = `${BYOK_PROVIDER_MATRIX.openrouter.baseUrl}/models`;
        let upstream: Response;
        try {
            upstream = await deps.upstreamFetch(url, {
                method: 'GET',
                headers: { Authorization: `Bearer ${rawKey}` },
                redirect: 'manual',
                signal: AbortSignal.timeout(LIVE_CATALOG_UPSTREAM_TIMEOUT_MS),
            });
        } catch {
            logger.warn('provided live catalog: upstream fetch failed', { uid });
            sendError(res, 502, 'upstream_error', UPSTREAM_ERROR_MESSAGE);
            return;
        }
        if (upstream.status < 200 || upstream.status >= 300) {
            const bodyText = await upstream.text();
            logger.warn('provided live catalog: upstream error', { uid, status: upstream.status });
            sendError(res, upstream.status, 'upstream_error', upstreamErrorMessage(bodyText));
            return;
        }
        let payload: unknown;
        try {
            payload = await upstream.json();
        } catch {
            sendError(res, 502, 'upstream_error', UPSTREAM_ERROR_MESSAGE);
            return;
        }
        const models = normalizeOpenRouterLiveModels(payload);
        if (!isRecord(payload) || !Array.isArray(payload.data) || models.length === 0) {
            logger.warn('provided live catalog: malformed upstream payload', { uid });
            sendError(res, 502, 'upstream_error', UPSTREAM_ERROR_MESSAGE);
            return;
        }
        deps.cache.write(models, deps.nowMs());
        res.status(200).json({ models });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('provided live catalog: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

let defaultUpstreamKeyResolver: UpstreamKeyResolver | undefined;
let defaultCache: LiveCatalogCache | undefined;

// Same default composition as inferenceProxy's Provided branch:
// Firestore provisioning metadata + Secret Manager per-user keys.
function getDefaultUpstreamKeyResolver(): UpstreamKeyResolver {
    if (!defaultUpstreamKeyResolver) {
        defaultUpstreamKeyResolver = createDefaultUpstreamKeyResolver({
            repo: createFirestoreKeyProvisioningRepository(admin.firestore()),
            secretStore: createSecretManagerUserKeyStore({
                projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
            }),
        });
    }
    return defaultUpstreamKeyResolver;
}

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
