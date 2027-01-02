import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import { CallableRateLimiter, enforceCallableRateLimit } from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { openByokApiKey, KmsEnvelopeClient } from './byokKms';
import {
    byokAuthHeader,
    BYOK_PROVIDER_MATRIX,
    ByokProviderId,
    isByokProviderId,
    supportsCustomBaseUrl,
} from './byokProviderMatrix';
import {
    getDefaultByokKms,
    getDefaultByokStore,
    isRecord,
    parseClearableStringField,
    parseRequestJson,
    runByokGate,
    trimmedValidByokApiKey,
} from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import { isValidCredentialId } from './credentialId';
import {
    CustomBaseUrl,
    CustomBaseUrlHostnameResolver,
    fetchPinnedHttps,
    fetchWithManualRedirect,
    ResolvedCustomBaseUrl,
} from './customBaseUrl';
import { redactUpstreamText } from './inferenceProxy';
import { INFERENCE_PROXY_SERVICE_ACCOUNT } from './inferenceProxyContract';

/**
 * ENC-1035: BYOK model discovery through the cloud proxy. The client
 * sends its Firebase ID token plus either a vault `credentialId` (the
 * key unwraps in-process, ENC-1161 parity) or a just-typed `apiKey`
 * for a preset that has not enrolled yet; the raw key is forwarded to
 * the provider in memory only, never stored or logged. The server
 * alone picks the provider base URL and auth shape from
 * `BYOK_PROVIDER_MATRIX`, calls the provider's live models endpoint,
 * and returns the normalized list — the Provided catalog never
 * constrains this path. Unmetered like the BYOK proxy branch; the
 * shared gate (auth, entitlement, rate limit) still applies.
 */

export interface ByokModelDiscoveryDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    byokStore: ByokVaultStore;
    byokKms: KmsEnvelopeClient;
    upstreamFetch: typeof fetch;
    nowMs: () => number;
    customBaseUrlResolver?: CustomBaseUrlHostnameResolver;
    pinnedFetch?: (
        base: ResolvedCustomBaseUrl,
        pathSuffix: string,
        init: RequestInit,
    ) => Promise<Response>;
}

export interface DiscoveredModel {
    id: string;
    name: string;
    isMultimodal?: boolean;
    contextWindowTokens?: number;
    maxOutputTokens?: number;
    promptUsdPerMillion?: number;
    completionUsdPerMillion?: number;
    /** ENC-1044: OpenRouter `pricing.input_cache_read`, USD per million tokens. */
    cacheReadUsdPerMillion?: number;
    /** ENC-1044: OpenRouter `architecture.modality` (e.g. `text+image->text`).
     * Carried for the proxy live-acceptance text gate; absent when the
     * payload does not publish it. */
    modality?: string;
}

/**
 * Live models path per provider (GET, relative to the canonical base
 * URL). Google and Anthropic paginate their list endpoints, so the
 * single discovery fetch requests the maximum page size
 * (`pageSize=1000` / `limit=1000`). `meta` is deliberately absent:
 * it is a speech-only vault provider with no live models endpoint,
 * so a meta discovery request falls into the 400 invalid_request
 * branch. Any future provider added to the matrix must make the
 * same explicit decision here.
 */
const DISCOVERY_MODELS_PATH: Partial<Record<ByokProviderId, string>> = {
    openai: '/models',
    anthropic: '/models?limit=1000',
    google: '/models?pageSize=1000',
    openrouter: '/models',
    xai: '/models',
    zai: '/models',
    deepseek: '/models',
};

function discoveryModelsPath(
    providerId: ByokProviderId,
    resolvedCustomBaseUrl: ResolvedCustomBaseUrl | undefined,
): string {
    if (providerId === 'anthropic' && resolvedCustomBaseUrl !== undefined) {
        return resolvedCustomBaseUrl.url.toLowerCase().endsWith('/v1')
            ? '/models?limit=1000'
            : '/v1/models?limit=1000';
    }
    return DISCOVERY_MODELS_PATH[providerId] as string;
}

// Bounds one discovery fetch; mirrors the `AbortSignal.timeout`
// mechanism sibling non-streaming upstream callers use
// (providedMedia: 30s). inferenceProxy itself has no duration
// constant — it aborts only on client disconnect.
const DISCOVERY_UPSTREAM_TIMEOUT_MS = 30_000;

function stringField(row: Record<string, unknown>, ...keys: string[]): string | undefined {
    for (const key of keys) {
        const value = row[key];
        if (typeof value === 'string' && value.length > 0) {
            return value;
        }
    }
    return undefined;
}

function numberField(row: Record<string, unknown>, key: string): number | undefined {
    const value = row[key];
    return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : undefined;
}

/** OpenRouter reports per-token USD strings; `-1` means unpriced. */
export function perMillionField(pricing: unknown, key: string): number | undefined {
    if (!isRecord(pricing)) {
        return undefined;
    }
    const raw = pricing[key];
    const parsed = typeof raw === 'string' ? Number.parseFloat(raw) : typeof raw === 'number' ? raw : NaN;
    return Number.isFinite(parsed) && parsed >= 0 ? parsed * 1_000_000 : undefined;
}

/**
 * Maps one provider models payload to the normalized discovery list.
 * Google answers `{models:[{name:'models/<id>', displayName,
 * inputTokenLimit, outputTokenLimit}]}`; every other provider here
 * answers the OpenAI shape `{data:[{id, …}]}` (Anthropic spells the
 * display name `display_name`). OpenRouter adds `context_length`,
 * per-token `pricing`, and an `architecture.modality` string such as
 * `text+image->text`, which carries the multimodal flag.
 */
export function normalizeProviderModels(
    provider: ByokProviderId,
    payload: unknown,
): DiscoveredModel[] {
    if (!isRecord(payload)) {
        return [];
    }
    const rows = provider === 'google' ? payload.models : payload.data;
    if (!Array.isArray(rows)) {
        return [];
    }
    const models: DiscoveredModel[] = [];
    for (const row of rows) {
        if (!isRecord(row)) {
            continue;
        }
        const rawId =
            provider === 'google'
                ? stringField(row, 'name')?.replace(/^models\//, '')
                : stringField(row, 'id');
        if (!rawId) {
            continue;
        }
        const name = stringField(row, 'display_name', 'displayName', 'name') ?? rawId;
        const model: DiscoveredModel = { id: rawId, name: provider === 'google' && name.startsWith('models/') ? rawId : name };
        if (provider === 'openrouter') {
            const modality = isRecord(row.architecture) ? stringField(row.architecture, 'modality') : undefined;
            model.isMultimodal = modality?.includes('image') ?? false;
            if (modality !== undefined) model.modality = modality;
            const prompt = perMillionField(row.pricing, 'prompt');
            const completion = perMillionField(row.pricing, 'completion');
            if (prompt !== undefined) model.promptUsdPerMillion = prompt;
            if (completion !== undefined) model.completionUsdPerMillion = completion;
            const cacheRead = perMillionField(row.pricing, 'input_cache_read');
            if (cacheRead !== undefined) model.cacheReadUsdPerMillion = cacheRead;
            const context = numberField(row, 'context_length');
            if (context !== undefined) model.contextWindowTokens = context;
        }
        if (provider === 'google') {
            const context = numberField(row, 'inputTokenLimit');
            const maxOutput = numberField(row, 'outputTokenLimit');
            if (context !== undefined) model.contextWindowTokens = context;
            if (maxOutput !== undefined) model.maxOutputTokens = maxOutput;
        }
        models.push(model);
    }
    return models;
}

export const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

/** Shared upstream-error message extraction (ENC-1042): the provider's own
 * `error.message` when the body is JSON, else the generic message. */
export function upstreamErrorMessage(bodyText: string): string {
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

export async function handleByokModelDiscoveryRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokModelDiscoveryDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runByokGate(req, res, deps, {
        unauthenticated: 'User must be logged in to discover provider models.',
        rateLimited: 'Model discovery rate limit exceeded. Please try again later.',
    });
    if (uid === undefined) {
        return;
    }
    const body = parseRequestJson(req);
    // A present-but-invalid credentialId is a 400 here, before the
    // combined gate: it must never silently coerce to undefined and
    // fall back to a typed apiKey (ENC-1020).
    if (body?.credentialId !== undefined && !isValidCredentialId(body.credentialId)) {
        sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
        return;
    }
    const provider = body?.provider;
    const modelsPath = isByokProviderId(provider) ? DISCOVERY_MODELS_PATH[provider] : undefined;
    const credentialId = isValidCredentialId(body?.credentialId) ? body.credentialId : undefined;
    const hasTypedApiKey = typeof body?.apiKey === 'string' && body.apiKey.length > 0;
    // Typed keys get enroll-handler parity (trimmedValidByokApiKey)
    // before any vault lookup or upstream call; vaulted keys were
    // validated at enrollment and are not re-validated here.
    const typedApiKey = hasTypedApiKey ? trimmedValidByokApiKey(body?.apiKey) : undefined;
    const baseUrlField = parseClearableStringField(body?.baseUrl);
    if (
        !body ||
        !modelsPath ||
        (credentialId !== undefined && hasTypedApiKey) ||
        (credentialId !== undefined && baseUrlField.kind !== 'absent') ||
        (credentialId === undefined && typedApiKey === undefined) ||
        baseUrlField.kind === 'invalid'
    ) {
        sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
        return;
    }
    const providerId = provider as ByokProviderId;
    try {
        let apiKey = typedApiKey;
        let resolvedCustomBaseUrl: ResolvedCustomBaseUrl | undefined;
        if (credentialId !== undefined) {
            const record = await deps.byokStore.get(uid, credentialId);
            if (!record || record.provider !== providerId) {
                sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                return;
            }
            if (record.baseUrl !== undefined) {
                if (!supportsCustomBaseUrl(providerId)) {
                    sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
                    return;
                }
                const resolved = await CustomBaseUrl.resolve(
                    record.baseUrl,
                    deps.customBaseUrlResolver,
                );
                if (!resolved) {
                    sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
                    return;
                }
                resolvedCustomBaseUrl = resolved;
            }
            apiKey = await openByokApiKey(deps.byokKms, record);
        } else if (baseUrlField.kind === 'set') {
            if (!supportsCustomBaseUrl(providerId)) {
                sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
                return;
            }
            const resolved = await CustomBaseUrl.resolve(
                baseUrlField.value,
                deps.customBaseUrlResolver,
            );
            if (!resolved) {
                sendError(res, 400, 'invalid_request', 'Invalid model discovery request.');
                return;
            }
            resolvedCustomBaseUrl = resolved;
        }
        const spec = BYOK_PROVIDER_MATRIX[providerId];
        const effectiveModelsPath = discoveryModelsPath(providerId, resolvedCustomBaseUrl);
        const fetchInit: RequestInit = {
            method: 'GET',
            headers: { ...spec.fixedHeaders, ...byokAuthHeader(providerId, apiKey as string) },
            signal: AbortSignal.timeout(DISCOVERY_UPSTREAM_TIMEOUT_MS),
        };
        const upstream =
            resolvedCustomBaseUrl !== undefined
                ? await (deps.pinnedFetch ?? fetchPinnedHttps)(
                      resolvedCustomBaseUrl,
                      effectiveModelsPath,
                      fetchInit,
                  )
                : await fetchWithManualRedirect(
                      deps.upstreamFetch,
                      `${spec.baseUrl}${effectiveModelsPath}`,
                      fetchInit,
                  );
        if (upstream.status < 200 || upstream.status >= 300) {
            const bodyText = await upstream.text();
            logger.warn('byok model discovery: upstream error', { uid, provider: providerId, status: upstream.status });
            sendError(
                res,
                upstream.status,
                'upstream_error',
                upstreamErrorMessage(redactUpstreamText(bodyText, [apiKey as string])),
            );
            return;
        }
        const payload: unknown = await upstream.json();
        res.status(200).json({ models: normalizeProviderModels(providerId, payload) });
    } catch {
        if (res.headersSent) {
            return;
        }
        logger.error('byok model discovery: unexpected error', { uid, provider: providerId });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

function defaultByokModelDiscoveryDeps(): ByokModelDiscoveryDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) => enforceCallableRateLimit(uid, policy, nowMs),
        },
        byokStore: getDefaultByokStore(),
        byokKms: getDefaultByokKms(),
        upstreamFetch: fetch,
        nowMs: () => Date.now(),
    };
}

export const byokModelDiscovery = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: INFERENCE_PROXY_SERVICE_ACCOUNT,
    },
    async (req, res) => {
        await handleByokModelDiscoveryRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokModelDiscoveryDeps(),
        );
    },
);
