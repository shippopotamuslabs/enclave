import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import { httpErrorCode, rawBodyFromRequest, runHttpProxyGate, verifyIdTokenRevocationChecked } from '../security/httpProxyGuard';
import { CatalogModel, CatalogSource } from './providedRoster';
import {
    getDefaultProvidedLiveModelResolver,
    ProvidedLiveModelResolver,
} from './providedLiveCatalog';
import {
    INFERENCE_PROXY_SERVICE_ACCOUNT,
    InferenceProxyErrorCode,
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
    sendError,
} from './inferenceProxyContract';
import { KmsEnvelopeClient, openByokApiKey } from './byokKms';
import {
    byokAuthHeader,
    BYOK_PROVIDER_MATRIX,
    isByokProviderId,
    isByokProxyPathAllowed,
} from './byokProviderMatrix';
import { getDefaultByokKms, getDefaultByokStore, nonNegativeFiniteNumber } from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import { isValidCredentialId } from './credentialId';
import { handleEnsureInferenceKey } from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
} from './keyProvisioningRuntime';
import { SseUsageExtractor } from './sseUsage';
import {
    getDefaultUpstreamKeyResolver,
    KeyNotProvisionedError,
    ResolvedUpstreamKey,
    UpstreamKeyResolver,
} from './upstreamKeyResolver';
import { estimateTokensRequestMicroUsd } from './reserveEstimator';
import { usdToMicro } from './usageLedger';
import { getDefaultUsageMeter, UsageMeter } from './usageMeter';
import { defaultOnUsage } from './usageLogging';

/**
 * ENC-740 / ENC-1161: authenticated inference proxy — one function for
 * both key sources. The client does not choose metering; the server
 * branch does, from the request envelope:
 *
 * - BYOK branch (envelope carries a present `credentialId` field):
 *   vaulted credential, decrypted in-process, forwarded to the
 *   provider's canonical base URL, byte-identical SSE passthrough,
 *   NEVER metered.
 * - Provided branch (no `credentialId` field): the app POSTs an OpenAI-shaped
 *   chat completion request with its Firebase ID token. The function
 *   verifies the token, asserts entitlement, rate limits per user,
 *   resolves the model against the merged live catalog (ENC-1082 / ENC-1144),
 *   reads the caller's own OpenRouter key from Secret Manager (lazily
 *   provisioning it via `handleEnsureInferenceKey` when missing, never a
 *   shared key), and forwards the request — streaming SSE chunks through
 *   incrementally. ENC-741 metering: every validated request reserves an
 *   estimated hold before calling upstream, then settles exactly once from
 *   the same guarded fireUsage path (or releases the hold on pre-generation
 *   failure). The meter settle is authoritative for the ledger;
 *   `deps.onUsage` still runs on that path for log parity only.
 *
 * Both branches share the 401/403/429 gate (one rate-limit bucket) and
 * the disconnect plumbing; catalog/metering stays Provided-only and the
 * provider matrix/decrypt stays BYOK-only.
 */

export const PROXY_SERVICE_ACCOUNT = INFERENCE_PROXY_SERVICE_ACCOUNT;

const OPENROUTER_CHAT_COMPLETIONS_URL = 'https://openrouter.ai/api/v1/chat/completions';
const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

export interface InferenceProxyDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    upstreamKey: UpstreamKeyResolver;
    /**
     * ENC-1144: lazy per-user OpenRouter key provisioning. Called only when
     * `upstreamKey` reports `key_not_provisioned` (missing or non-active
     * metadata) so the request provisions and proceeds in one path.
     */
    ensureInferenceKey?: (uid: string) => Promise<void>;
    upstreamFetch: typeof fetch;
    onUsage: (event: InferenceUsageEvent) => void | Promise<void>;
    usageMeter: UsageMeter;
    nowMs: () => number;
    /**
     * BYOK branch (ENC-1161) vault dependencies. Optional so
     * Provided-only compositions/tests need not supply them; a BYOK
     * envelope arriving without them is a composition error (500). The
     * branch itself never touches `usageMeter`/`onUsage`/`upstreamKey`:
     * the no-charge guarantee holds by construction here just as it did
     * in the deleted standalone byokProxy dependency surface.
     */
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
    /**
     * Merged live catalog resolver (ENC-1082 / ENC-1144). The Remote Config
     * roster only seeds client default-enabled models; admission is
     * entitlement + ledger cap, and pricing/resolution come from the live
     * catalog. Optional so BYOK compositions/tests need not supply it.
     */
    providedLiveCatalog?: ProvidedLiveModelResolver;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRequestJson(req: InferenceProxyRequestLike): Record<string, unknown> | undefined {
    const raw = rawBodyFromRequest(req);
    if (raw.byteLength === 0) {
        return undefined;
    }
    try {
        const parsed: unknown = JSON.parse(raw.toString('utf8'));
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

const UPSTREAM_ERROR_BODY_EXCERPT_MAX_CHARS = 512;
const UPSTREAM_ERROR_READ_MAX_BYTES = 16 * 1024;
const MIN_EXACT_SECRET_REDACT_LEN = 6;
const BEARER_PATTERN = /\bBearer\s+[^\s"',;]{6,}/gi;
const PROVIDER_KEY_PATTERN = /\bsk-[A-Za-z0-9_*-]{8,}/g;
const KEY_VALUE_TOKEN_PATTERN = /\b(api[_-]?key|key)\s*[:=]\s*["']?[A-Za-z0-9_*-]{8,}["']?/gi;
const EMAIL_PATTERN = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g;

function redactUpstreamText(text: string, secrets: readonly string[]): string {
    let sanitized = text;
    for (const secret of secrets) {
        if (secret.length >= MIN_EXACT_SECRET_REDACT_LEN) {
            sanitized = sanitized.split(secret).join('[redacted]');
        }
    }
    return sanitized
        .replace(BEARER_PATTERN, 'Bearer [redacted]')
        .replace(PROVIDER_KEY_PATTERN, '[redacted]')
        .replace(KEY_VALUE_TOKEN_PATTERN, '$1=[redacted]')
        .replace(EMAIL_PATTERN, '[redacted-email]');
}

function boundedUpstreamBodyExcerpt(sanitizedText: string): string {
    if (sanitizedText.length <= UPSTREAM_ERROR_BODY_EXCERPT_MAX_CHARS) {
        return sanitizedText;
    }
    return `${sanitizedText.slice(0, UPSTREAM_ERROR_BODY_EXCERPT_MAX_CHARS)}…[truncated:${sanitizedText.length}]`;
}

async function readBoundedResponseText(response: Response, maxBytes: number): Promise<string> {
    if (!response.body) {
        return '';
    }
    const reader = response.body.getReader();
    const chunks: Uint8Array[] = [];
    let total = 0;
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (!value || value.byteLength === 0) {
                continue;
            }
            const remaining = maxBytes - total;
            if (value.byteLength >= remaining) {
                chunks.push(value.subarray(0, remaining));
                total = maxBytes;
                break;
            }
            chunks.push(value);
            total += value.byteLength;
        }
    } catch {
        // Preserve upstream HTTP status/code even when the error body read fails.
    } finally {
        try {
            await reader.cancel();
        } catch {
            // Reader cancellation is best-effort.
        }
    }
    return Buffer.concat(chunks, total).toString('utf8');
}

/** Parse the upstream error body once; non-JSON or non-object bodies yield undefined. */
function parseUpstreamErrorBody(rawBodyText: string): Record<string, unknown> | undefined {
    try {
        const parsed: unknown = JSON.parse(rawBodyText);
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

function upstreamErrorMessage(
    parsed: Record<string, unknown> | undefined,
    redact: (text: string) => string,
): string {
    let extracted: string | undefined;
    if (parsed) {
        if (isRecord(parsed.error) && typeof parsed.error.message === 'string') {
            extracted = parsed.error.message;
        } else if (typeof parsed.message === 'string') {
            extracted = parsed.message;
        }
    }
    const trimmed = extracted?.trim();
    if (!trimmed) {
        return UPSTREAM_ERROR_MESSAGE;
    }
    return boundedUpstreamBodyExcerpt(redact(trimmed));
}

function normalizeUpstreamErrorStatus(status: number): number {
    if (status < 200 || (status >= 300 && status < 400)) {
        return 502;
    }
    return status;
}

function classifyProvidedUpstreamErrorCode(status: number): InferenceProxyErrorCode {
    return status === 404 ? 'provided_model_not_found' : 'provided_upstream_error';
}

/**
 * ENC-1190: OpenRouter carries the upstream provider's own error code at
 * `error.metadata.provider_error_code` (e.g. `rate_limited` on a free-model
 * 429). Accept the flatter placements too, so a provider that surfaces the
 * field on the error or the body still maps.
 */
function upstreamProviderErrorCode(
    parsed: Record<string, unknown> | undefined,
): string | undefined {
    if (!parsed) {
        return undefined;
    }
    const error = isRecord(parsed.error) ? parsed.error : undefined;
    const metadata = error && isRecord(error.metadata) ? error.metadata : undefined;
    for (const candidate of [metadata?.provider_error_code, error?.provider_error_code, parsed.provider_error_code]) {
        if (typeof candidate === 'string' && candidate.trim().length > 0) {
            return candidate.trim();
        }
    }
    return undefined;
}

function isUpstreamRateLimited(
    status: number,
    parsed: Record<string, unknown> | undefined,
): boolean {
    return status === 429 && upstreamProviderErrorCode(parsed) === 'rate_limited';
}

const RETRY_AFTER_PATTERN = /^[\x20-\x7E]{1,128}$/;

function classifyByokUpstreamErrorCode(status: number): InferenceProxyErrorCode {
    if (status === 401 || status === 403) {
        return 'byok_key_rejected';
    }
    if (status === 404) {
        return 'byok_model_not_found';
    }
    return 'byok_upstream_error';
}

async function respondWithUpstreamError(params: {
    res: InferenceProxyResponseLike;
    upstream: Response;
    uid: string;
    branch: 'provided' | 'byok';
    // A rate_limited provider code replaces this fallback when present.
    fallbackCode: InferenceProxyErrorCode;
    redact: (text: string) => string;
    logMeta: Record<string, unknown>;
    isDisconnected: () => boolean;
    signal: AbortSignal;
}): Promise<void> {
    const rawBody = await readBoundedResponseText(params.upstream, UPSTREAM_ERROR_READ_MAX_BYTES);
    if (params.isDisconnected() || params.signal.aborted) {
        return;
    }
    const responseStatus = normalizeUpstreamErrorStatus(params.upstream.status);
    // ENC-1190: a 429 whose provider error code is rate_limited maps to the
    // shared rate_limited contract code on both key paths (the provided /
    // byok_* split applies only where the paths' codes differ, ENC-1145).
    const parsedBody = parseUpstreamErrorBody(rawBody);
    const code = isUpstreamRateLimited(params.upstream.status, parsedBody)
        ? 'rate_limited'
        : params.fallbackCode;
    logger.warn('inference proxy: upstream error', {
        uid: params.uid,
        branch: params.branch,
        status: responseStatus,
        ...(responseStatus !== params.upstream.status ? { upstreamStatus: params.upstream.status } : {}),
        code,
        ...params.logMeta,
        upstreamBody: boundedUpstreamBodyExcerpt(params.redact(rawBody)),
    });
    const retryAfter = params.upstream.headers.get('retry-after')?.trim();
    if (retryAfter && RETRY_AFTER_PATTERN.test(retryAfter)) {
        params.res.setHeader?.('Retry-After', retryAfter);
    }
    sendError(params.res, responseStatus, code, upstreamErrorMessage(parsedBody, params.redact));
}

export type ValidateCatalogRequestResult =
    | {
          ok: true;
          model: string;
          catalogModel: CatalogModel;
          /** ENC-1044: `roster` = Remote Config (curated path, unchanged);
           * `live` = resolved from the live OpenRouter catalog. */
          catalogSource: CatalogSource;
          stream: boolean;
          upstreamBody: Record<string, unknown>;
      }
    | { ok: false; status: 400; code: 'invalid_request' | 'provided_model_not_found'; message: string }
    | { ok: false; status: 502; code: 'provided_upstream_error'; message: string };

/**
 * Bundled live fallback (ENC-1044 R1 #6): resolver and uid must
 * co-occur in one object, so a resolver without a uid is
 * unrepresentable at the type level.
 */
export interface LiveFallback {
    resolver: ProvidedLiveModelResolver;
    uid: string;
}

const MODEL_NOT_IN_CATALOG_MESSAGE = 'Model not in catalog.';

function modelNotInCatalog(): Extract<
    ValidateCatalogRequestResult,
    { ok: false; status: 400 }
> {
    return {
        ok: false,
        status: 400,
        code: 'provided_model_not_found',
        message: MODEL_NOT_IN_CATALOG_MESSAGE,
    };
}

/**
 * Request validation and upstream-body construction: checks the
 * caller's model/messages shape, resolves the model and pricing directly
 * against the merged live OpenRouter catalog (ENC-1082 / ENC-1144), and
 * builds the upstream body (`models` stripped, allowlisted `provider`
 * routing validated, streaming usage requested). Never touches the
 * response; the handler sends failures.
 *
 * ENC-1144: the Remote Config roster is NOT an admission gate — it only
 * seeds the client's default-enabled models on first load. Plan admission
 * is entitlement + ledger reserve/cap only. A live fetch failure or
 * missing resolver composition is 502 `provided_upstream_error`; a model
 * absent from the live catalog or without usable pricing is 400
 * `provided_model_not_found`.
 */
export async function validateCatalogRequest(
    callerBody: Record<string, unknown> | undefined,
    liveCatalog?: LiveFallback,
): Promise<ValidateCatalogRequestResult> {
    if (
        !callerBody ||
        typeof callerBody.model !== 'string' ||
        callerBody.model.length === 0 ||
        callerBody.messages === undefined ||
        callerBody.messages === null
    ) {
        return { ok: false, status: 400, code: 'invalid_request', message: 'Invalid request.' };
    }
    const model = callerBody.model;
    if (
        !liveCatalog ||
        !liveCatalog.resolver ||
        typeof liveCatalog.uid !== 'string' ||
        liveCatalog.uid.length === 0
    ) {
        return {
            ok: false,
            status: 502,
            code: 'provided_upstream_error',
            message: UPSTREAM_ERROR_MESSAGE,
        };
    }
    const live = await liveCatalog.resolver.resolveLiveCatalogModel(
        liveCatalog.uid,
        model,
    );
    if (live.kind === 'unavailable') {
        return {
            ok: false,
            status: 502,
            code: 'provided_upstream_error',
            message: UPSTREAM_ERROR_MESSAGE,
        };
    }
    if (live.kind === 'not_found' || live.kind === 'disabled') {
        return modelNotInCatalog();
    }
    const catalogModel: CatalogModel = live.model;
    const catalogSource: CatalogSource = 'live';

    const stream = callerBody.stream === true;
    const upstreamBody: Record<string, unknown> = {
        ...callerBody,
        model: catalogModel.upstreamId,
        stream,
    };
    // Catalog allowlist pins model selection; never forward model-fallback lists.
    delete upstreamBody.models;
    const providerResult = sanitizeProviderRouting(
        hasOwn(callerBody, 'provider') ? callerBody.provider : undefined,
    );
    if (!providerResult.ok) {
        return {
            ok: false,
            status: 400,
            code: 'invalid_request',
            message: 'Invalid provider routing configuration.',
        };
    }
    // ENC-1306: `data_collection` is a per-model catalog decision, not
    // a caller choice. Flagged models (every live endpoint requires
    // collection) route with `allow`; everything else always routes
    // with `deny`. A caller-sent value is validated above, then
    // replaced here so neither direction can be overridden client-side.
    const providerRouting: Record<string, unknown> = { ...(providerResult.value ?? {}) };
    providerRouting.data_collection = catalogModel.requiresDataCollection ? 'allow' : 'deny';
    upstreamBody.provider = providerRouting;
    if (stream) {
        const callerStreamOptions = isRecord(callerBody.stream_options)
            ? callerBody.stream_options
            : {};
        upstreamBody.stream_options = { ...callerStreamOptions, include_usage: true };
    }

    return { ok: true, model, catalogModel, catalogSource, stream, upstreamBody };
}

const PROVIDER_SLUG_PATTERN = /^[a-z0-9]+([._-][a-z0-9]+)*(\/[a-z0-9]+([._-][a-z0-9]+)*)*$/i;
const MAX_PROVIDER_SLUG_LENGTH = 64;
const MAX_PROVIDER_SLUGS = 16;
const ALLOWED_DATA_COLLECTION = new Set(['allow', 'deny']);
const ALLOWED_PROVIDER_SORT = new Set(['price', 'latency', 'throughput']);

function hasOwn(obj: Record<string, unknown>, key: string): boolean {
    return Object.prototype.hasOwnProperty.call(obj, key);
}

type ProviderSanitizeResult =
    | { ok: true; value: Record<string, unknown> | undefined }
    | { ok: false };

function sanitizeProviderSlugList(
    value: unknown,
): { ok: true; value: string[] } | { ok: false } {
    if (!Array.isArray(value) || value.length === 0 || value.length > MAX_PROVIDER_SLUGS) {
        return { ok: false };
    }
    const seen = new Set<string>();
    const result: string[] = [];
    for (const item of value) {
        if (typeof item !== 'string') {
            return { ok: false };
        }
        const trimmed = item.trim();
        if (
            trimmed.length === 0 ||
            trimmed.length > MAX_PROVIDER_SLUG_LENGTH ||
            trimmed.includes('..') ||
            !PROVIDER_SLUG_PATTERN.test(trimmed)
        ) {
            return { ok: false };
        }
        const key = trimmed.toLowerCase();
        if (!seen.has(key)) {
            seen.add(key);
            result.push(trimmed);
        }
    }
    return { ok: true, value: result };
}

/**
 * Allowlists the safe OpenRouter `provider` routing fields for Provided
 * inference (ENC-1077). Unknown keys are dropped; malformed known routing
 * or privacy fields fail closed so constraints are never silently ignored.
 */
function sanitizeProviderRouting(raw: unknown): ProviderSanitizeResult {
    if (raw === undefined || raw === null) {
        return { ok: true, value: undefined };
    }
    if (!isRecord(raw)) {
        return { ok: false };
    }
    const out: Record<string, unknown> = {};
    if (hasOwn(raw, 'order')) {
        const order = sanitizeProviderSlugList(raw.order);
        if (!order.ok) {
            return { ok: false };
        }
        out.order = order.value;
    }
    if (hasOwn(raw, 'only')) {
        const only = sanitizeProviderSlugList(raw.only);
        if (!only.ok) {
            return { ok: false };
        }
        out.only = only.value;
    }
    for (const key of ['allow_fallbacks', 'require_parameters', 'zdr'] as const) {
        if (hasOwn(raw, key)) {
            if (typeof raw[key] !== 'boolean') {
                return { ok: false };
            }
            out[key] = raw[key];
        }
    }
    if (hasOwn(raw, 'data_collection')) {
        if (typeof raw.data_collection !== 'string' || !ALLOWED_DATA_COLLECTION.has(raw.data_collection)) {
            return { ok: false };
        }
        out.data_collection = raw.data_collection;
    }
    if (hasOwn(raw, 'sort')) {
        if (typeof raw.sort !== 'string' || !ALLOWED_PROVIDER_SORT.has(raw.sort)) {
            return { ok: false };
        }
        out.sort = raw.sort;
    }
    return { ok: true, value: Object.keys(out).length > 0 ? out : undefined };
}

/**
 * Cached prompt tokens reported in usage (ENC-1044): OpenRouter and
 * OpenAI shapes carry `prompt_tokens_details.cached_tokens`;
 * `input_tokens_details.cached_tokens` and a top-level
 * `cache_read_input_tokens` are accepted as fallbacks. The result is
 * clamped to the reported prompt-token total when both are present.
 */
export function cachedTokensFromUsage(
    usage: Record<string, unknown> | undefined,
): number | undefined {
    if (!usage) {
        return undefined;
    }
    let cached: number | undefined;
    const promptDetails = usage.prompt_tokens_details;
    if (isRecord(promptDetails)) {
        cached = nonNegativeFiniteNumber(promptDetails.cached_tokens);
    }
    if (cached === undefined) {
        const inputDetails = usage.input_tokens_details;
        if (isRecord(inputDetails)) {
            cached = nonNegativeFiniteNumber(inputDetails.cached_tokens);
        }
    }
    cached ??= nonNegativeFiniteNumber(usage.cache_read_input_tokens);
    if (cached === undefined) {
        return undefined;
    }
    // Clamp against whichever prompt total is present (ENC-1044 R1 #1):
    // chat shape `prompt_tokens`, Responses shape `input_tokens`.
    const promptTokens =
        nonNegativeFiniteNumber(usage.prompt_tokens) ??
        nonNegativeFiniteNumber(usage.input_tokens);
    return promptTokens !== undefined ? Math.min(cached, promptTokens) : cached;
}

/**
 * Token-priced settle amount in micro-USD (ENC-1044): non-cached
 * prompt tokens at the prompt rate, cached prompt tokens at the
 * cache-read rate when the model publishes one (otherwise the prompt
 * rate — cached tokens are never free), completion tokens at the
 * completion rate. Rates are USD per million, i.e. micro-USD per
 * token. Rounds half up, mirroring `usdToMicro`.
 */
export function tokenPricedMicroUsd(
    catalogModel: CatalogModel,
    promptTokens: number,
    completionTokens: number,
    cachedTokens: number,
): number {
    const cacheRate =
        catalogModel.pricing.cacheReadUsdPerMillion ??
        catalogModel.pricing.promptUsdPerMillion;
    const raw =
        (promptTokens - cachedTokens) * catalogModel.pricing.promptUsdPerMillion +
        cachedTokens * cacheRate +
        completionTokens * catalogModel.pricing.completionUsdPerMillion;
    return Math.floor(raw + 0.5);
}

/**
 * Settle truth table (ENC-1044 R1 #5, pure): decides the settle
 * amount in micro-USD from the catalog model/source, the usage
 * report, and the upstream-reported cost. Returns undefined when
 * neither token pricing nor an upstream cost applies (the caller
 * then settles at the reservation estimate on completed requests).
 *
 * Token pricing applies when cached tokens were reported and the
 * model publishes a cache-read rate (either source) or the model is
 * live-resolved, and for live-resolved models when upstream reports
 * no cost. Prompt/completion totals accept the Responses aliases
 * `input_tokens`/`output_tokens` (R1 #1). A token-priced amount of
 * 0 never discards a positive upstream cost (R1 #2); with no
 * upstream cost a 0 token price settles 0 (genuine free model).
 */
export function settleMicroUsd(
    catalogModel: CatalogModel | undefined,
    catalogSource: CatalogSource | undefined,
    usage: Record<string, unknown> | undefined,
    upstreamCostMicroUsd: number | undefined,
): number | undefined {
    if (!catalogModel || !usage) {
        return upstreamCostMicroUsd;
    }
    const promptTokens =
        nonNegativeFiniteNumber(usage.prompt_tokens) ??
        nonNegativeFiniteNumber(usage.input_tokens);
    const completionTokens =
        nonNegativeFiniteNumber(usage.completion_tokens) ??
        nonNegativeFiniteNumber(usage.output_tokens);
    if (promptTokens === undefined || completionTokens === undefined) {
        return upstreamCostMicroUsd;
    }
    const cachedTokens = cachedTokensFromUsage(usage);
    const cacheRate = catalogModel.pricing.cacheReadUsdPerMillion;
    const useTokenPricing =
        (cachedTokens !== undefined &&
            cachedTokens > 0 &&
            (cacheRate !== undefined || catalogSource === 'live')) ||
        (catalogSource === 'live' && upstreamCostMicroUsd === undefined);
    if (!useTokenPricing) {
        return upstreamCostMicroUsd;
    }
    const tokenPriced = tokenPricedMicroUsd(
        catalogModel,
        promptTokens,
        completionTokens,
        cachedTokens ?? 0,
    );
    if (tokenPriced > 0) {
        return tokenPriced;
    }
    if (upstreamCostMicroUsd !== undefined && upstreamCostMicroUsd > 0) {
        return upstreamCostMicroUsd;
    }
    return tokenPriced;
}

export type CallUpstreamOutcome =
    | { kind: 'response'; response: Response; redactKey: (text: string) => string }
    | { kind: 'key_not_provisioned' }
    | { kind: 'disconnected' };

interface CallUpstreamWithRetryParams {
    upstreamKey: UpstreamKeyResolver;
    ensureInferenceKey?: (uid: string) => Promise<void>;
    upstreamFetch: typeof fetch;
    uid: string;
    serializedUpstreamBody: string;
    signal: AbortSignal;
    isDisconnected: () => boolean;
}

/**
 * Resolves the caller's key (lazily provisioning it on initial
 * `key_not_provisioned` when `ensureInferenceKey` is wired, ENC-1144) and
 * calls upstream, retrying exactly once with a force-refreshed key when a
 * cached key is rejected with 401/403 (the cached secret may be stale
 * after rotation). A cached-key rejection's body is cancelled best-effort
 * before the retry. Never touches the response: key-not-provisioned and
 * disconnect-aware failures return as discriminated outcomes for the
 * handler to map; unexpected errors throw.
 */
async function callUpstreamWithRetry(
    params: CallUpstreamWithRetryParams,
): Promise<CallUpstreamOutcome> {
    const resolveKey = async (
        forceRefresh: boolean,
    ): Promise<ResolvedUpstreamKey | undefined> => {
        try {
            return await params.upstreamKey(
                params.uid,
                forceRefresh ? { forceRefresh: true } : undefined,
            );
        } catch (error) {
            if (
                error instanceof KeyNotProvisionedError ||
                httpErrorCode(error) === 'key_not_provisioned'
            ) {
                return undefined;
            }
            throw error;
        }
    };

    const callUpstream = (rawKey: string): Promise<Response> =>
        params.upstreamFetch(OPENROUTER_CHAT_COMPLETIONS_URL, {
            method: 'POST',
            headers: {
                Authorization: `Bearer ${rawKey}`,
                'Content-Type': 'application/json',
            },
            body: params.serializedUpstreamBody,
            signal: params.signal,
        });

    let initialKey = await resolveKey(false);
    if (!initialKey) {
        if (!params.ensureInferenceKey) {
            return { kind: 'key_not_provisioned' };
        }
        try {
            await params.ensureInferenceKey(params.uid);
        } catch (error) {
            if (httpErrorCode(error) === 'aborted') {
                return { kind: 'key_not_provisioned' };
            }
            throw error;
        }
        initialKey = await resolveKey(true);
        if (!initialKey) {
            return { kind: 'key_not_provisioned' };
        }
    }

    const attemptedKeys: string[] = [initialKey.rawKey];
    let upstreamResponse: Response;
    try {
        upstreamResponse = await callUpstream(initialKey.rawKey);
    } catch (error) {
        if (params.isDisconnected() || params.signal.aborted) {
            return { kind: 'disconnected' };
        }
        throw error;
    }
    if (
        (upstreamResponse.status === 401 || upstreamResponse.status === 403) &&
        initialKey.fromCache
    ) {
        try {
            await upstreamResponse.body?.cancel();
        } catch {
            // Discarding the rejected attempt's body is best-effort.
        }
        const freshKey = await resolveKey(true);
        if (!freshKey) {
            return { kind: 'key_not_provisioned' };
        }
        attemptedKeys.push(freshKey.rawKey);
        try {
            upstreamResponse = await callUpstream(freshKey.rawKey);
        } catch (error) {
            if (params.isDisconnected() || params.signal.aborted) {
                return { kind: 'disconnected' };
            }
            throw error;
        }
    }
    const redactKey = (text: string): string => redactUpstreamText(text, attemptedKeys);
    return { kind: 'response', response: upstreamResponse, redactKey };
}

/**
 * BYOK branch discrimination (ENC-1161, presence rule ENC-1021): a
 * present `credentialId` field — any value, including `null` or a
 * non-string — marks the vault envelope `{credentialId, provider,
 * path, body}` and selects the BYOK branch. An absent field selects
 * Provided. Validity is decided solely by `isValidCredentialId`
 * inside `validateByokProxyBody`, so a malformed present id is a BYOK
 * 400, never a fall-through into metered Provided execution. Mirrors
 * the `providedPipeline.ts` discrimination.
 */
function isByokEnvelope(body: Record<string, unknown> | undefined): boolean {
    return body !== undefined && body.credentialId !== undefined;
}

interface ValidatedByokProxyBody {
    credentialId: string;
    provider: keyof typeof BYOK_PROVIDER_MATRIX;
    path: string;
    body: Record<string, unknown>;
}

function validateByokProxyBody(
    callerBody: Record<string, unknown> | undefined,
): ValidatedByokProxyBody | undefined {
    if (!callerBody) {
        return undefined;
    }
    const { credentialId, provider, path, body } = callerBody;
    if (
        !isValidCredentialId(credentialId) ||
        !isByokProviderId(provider) ||
        typeof path !== 'string' ||
        !isRecord(body) ||
        !isByokProxyPathAllowed(provider, path)
    ) {
        return undefined;
    }
    return { credentialId, provider, path, body };
}

/**
 * Streams a 2xx BYOK upstream response back byte-identical. Non-2xx
 * statuses are handled in `handleByokBranch` using the ENC-1145 error
 * contract; only transport-level failures become our 500.
 */
async function forwardByokUpstream(
    upstream: Response,
    res: InferenceProxyResponseLike,
    isDisconnected: () => boolean,
): Promise<void> {
    const headers: Record<string, string> = {};
    const contentType = upstream.headers.get('content-type');
    if (contentType) {
        headers['Content-Type'] = contentType;
    }
    res.writeHead(upstream.status, headers);

    if (!upstream.body) {
        res.end();
        return;
    }
    const reader = upstream.body.getReader();
    let drainResolve: (() => void) | undefined;
    const wakeOnDrain = (): void => {
        const resolve = drainResolve;
        drainResolve = undefined;
        resolve?.();
    };
    res.on('drain', wakeOnDrain);
    res.on('close', wakeOnDrain);
    res.on('error', wakeOnDrain);
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (value && value.byteLength > 0 && !isDisconnected()) {
                if (!res.write(value)) {
                    await new Promise<void>((resolve) => {
                        drainResolve = resolve;
                    });
                }
            }
            if (isDisconnected()) {
                break;
            }
        }
    } catch {
        // Client gone or upstream stream broke mid-flight: nothing more
        // can be sent; ending the response is the only move left.
    } finally {
        try {
            await reader.cancel();
        } catch {
            // Reader already settled; cancellation is best-effort.
        }
    }
    res.end();
}

/**
 * BYOK vault branch (ENC-1161, formerly the standalone byokProxy):
 * provider-match 404, path allowlist 400 (validated before any decrypt
 * or upstream call), in-process KMS unwrap (`byok_key_unreadable` on
 * failure), canonical base URL, ENC-1145 normalized non-2xx errors
 * (`byok_key_rejected`, `byok_model_not_found`, `byok_upstream_error`)
 * with bounded upstream body logging, byte-identical 2xx passthrough,
 * disconnect aborts upstream. No reserve/settle/release and no
 * `onUsage`: BYOK spend is the user's own provider quota, never the
 * Provided pool. Runs only after the shared gate has passed.
 */
async function handleByokBranch(params: {
    uid: string;
    callerBody: Record<string, unknown> | undefined;
    res: InferenceProxyResponseLike;
    deps: InferenceProxyDeps;
    signal: AbortSignal;
    isDisconnected: () => boolean;
}): Promise<void> {
    const { res, deps } = params;
    const validated = validateByokProxyBody(params.callerBody);
    if (!validated) {
        sendError(res, 400, 'invalid_request', 'Invalid BYOK proxy request.');
        return;
    }
    if (!deps.byokStore || !deps.byokKms) {
        logger.error('inference proxy: BYOK branch deps not configured', { uid: params.uid });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    const store = deps.byokStore;
    const kms = deps.byokKms;
    try {
        const record = await store.get(params.uid, validated.credentialId);
        if (!record || record.provider !== validated.provider) {
            sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
            return;
        }

        let apiKey: string;
        try {
            apiKey = await openByokApiKey(kms, record);
        } catch (decryptError) {
            if (params.isDisconnected() || params.signal.aborted || res.headersSent) {
                return;
            }
            const errorCode = httpErrorCode(decryptError);
            logger.error('inference proxy: BYOK credential decrypt failed', {
                uid: params.uid,
                provider: validated.provider,
                code: 'byok_key_unreadable',
                errorName: decryptError instanceof Error ? decryptError.name : typeof decryptError,
                ...(errorCode !== undefined ? { errorCode } : {}),
            });
            sendError(res, 500, 'byok_key_unreadable', 'BYOK credential could not be read.');
            return;
        }
        const spec = BYOK_PROVIDER_MATRIX[validated.provider];
        let upstream: Response;
        try {
            upstream = await deps.upstreamFetch(`${spec.baseUrl}${validated.path}`, {
                method: 'POST',
                headers: {
                    ...spec.fixedHeaders,
                    ...byokAuthHeader(validated.provider, apiKey),
                    'Content-Type': 'application/json',
                },
                body: JSON.stringify(validated.body),
                redirect: 'manual',
                signal: params.signal,
            });
        } catch (error) {
            if (params.isDisconnected() || params.signal.aborted) {
                return;
            }
            throw error;
        }

        if (upstream.status < 200 || upstream.status >= 300) {
            await respondWithUpstreamError({
                res,
                upstream,
                uid: params.uid,
                branch: 'byok',
                fallbackCode: classifyByokUpstreamErrorCode(upstream.status),
                redact: (text) => redactUpstreamText(text, [apiKey]),
                logMeta: { provider: validated.provider },
                isDisconnected: params.isDisconnected,
                signal: params.signal,
            });
            return;
        }

        await forwardByokUpstream(upstream, res, params.isDisconnected);
    } catch {
        if (params.isDisconnected() || params.signal.aborted || res.headersSent) {
            return;
        }
        logger.error('inference proxy: BYOK branch unexpected error', {
            uid: params.uid,
            provider: validated.provider,
        });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/**
 * Pure inference proxy handler: method/auth/entitlement/rate-limit gates,
 * catalog resolution, usage reserve, per-user key resolution, then a
 * streaming or buffered forward to OpenRouter. The guarded fireUsage path
 * fires `onUsage` (log parity) and settles the reservation exactly once on
 * every 2xx path; pre-generation exits release the hold instead. A
 * present `credentialId` field in the parsed body (any value) dispatches
 * to the unmetered BYOK branch after the same gate (ENC-1161, ENC-1021);
 * an absent field is the metered Provided branch.
 */
export async function handleInferenceProxyRequest(
    req: InferenceProxyRequestLike,
    res: InferenceProxyResponseLike,
    deps: InferenceProxyDeps,
): Promise<void> {
    const startedAt = deps.nowMs();
    let uid = '';
    let model = '';
    let usageFired = false;
    let clientDisconnected = false;
    let streamCompleted = false;
    let reservation: { reservationId: string; periodKey: string } | undefined;
    let reservationReleased = false;
    // ENC-1044: set from validation; `fireUsage` reads them at settle time.
    let catalogModel: CatalogModel | undefined;
    let catalogSource: CatalogSource | undefined;
    const controller = new AbortController();

    const releaseReservation = async (reason: string): Promise<void> => {
        if (!reservation || usageFired || reservationReleased) {
            return;
        }
        reservationReleased = true;
        try {
            await deps.usageMeter.releaseUsage({
                uid,
                periodKey: reservation.periodKey,
                reservationId: reservation.reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('inference proxy: usage release failed', {
                uid,
                reservationId: reservation.reservationId,
                reason,
            });
        }
    };

    const fireUsage = async (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ): Promise<void> => {
        if (usageFired) {
            return;
        }
        usageFired = true;
        try {
            await deps.onUsage({
                uid,
                model,
                usage,
                latencyMs: Math.max(0, deps.nowMs() - startedAt),
                outcome,
            });
        } catch {
            logger.warn('inference proxy: usage recorder failed', { uid });
        }
        if (!reservation) {
            return;
        }
        try {
            const cost = usage?.cost;
            let actualMicroUsd =
                typeof cost === 'number' && Number.isFinite(cost)
                    ? usdToMicro(Math.max(0, cost))
                    : undefined;
            // ENC-1044 token-priced settle (ENC-1044 R1 #5): the pure
            // `settleMicroUsd` truth table owns the decision; the
            // upstream-cost settle stays authoritative for roster
            // models with no cache-read rate (curated amounts unchanged).
            actualMicroUsd = settleMicroUsd(catalogModel, catalogSource, usage, actualMicroUsd);
            if (outcome === 'completed' && actualMicroUsd === undefined) {
                // Cost was incurred; settle at the estimate rather than 0.
                logger.warn(
                    'inference proxy: completed usage without numeric cost; settling at estimate',
                    { uid, reservationId: reservation.reservationId },
                );
            }
            const tokens: {
                inputTokens?: number;
                outputTokens?: number;
                reasoningTokens?: number;
            } = {};
            if (usage) {
                if (typeof usage.prompt_tokens === 'number') {
                    tokens.inputTokens = usage.prompt_tokens;
                } else if (typeof usage.input_tokens === 'number') {
                    tokens.inputTokens = usage.input_tokens;
                }
                if (typeof usage.completion_tokens === 'number') {
                    tokens.outputTokens = usage.completion_tokens;
                } else if (typeof usage.output_tokens === 'number') {
                    tokens.outputTokens = usage.output_tokens;
                }
                const details = usage.completion_tokens_details;
                if (
                    isRecord(details) &&
                    typeof details.reasoning_tokens === 'number'
                ) {
                    tokens.reasoningTokens = details.reasoning_tokens;
                }
            }
            await deps.usageMeter.settleUsage({
                uid,
                periodKey: reservation.periodKey,
                reservationId: reservation.reservationId,
                actualMicroUsd,
                tokens,
                outcome,
                nowMs: deps.nowMs(),
            });
        } catch {
            // The reaper converts the orphaned hold at its estimate; that
            // is the designed recovery. The client response must not fail
            // because settlement failed after bytes flowed.
            logger.error('inference proxy: usage settle failed; reaper will convert orphaned hold', {
                uid,
                reservationId: reservation.reservationId,
            });
        }
    };

    const onDisconnect = (): void => {
        clientDisconnected = true;
        if (!streamCompleted) {
            controller.abort();
        }
    };
    // Response close only: on Gen2/Express, req "close" can fire as soon as
    // the JSON body is consumed (Firebase pre-parses it), which would abort
    // every streaming request at start. res "close" is the reliable
    // client-gone signal; streamCompleted/usageFired guards make the
    // post-end close harmless.
    res.on('close', onDisconnect);
    res.on('error', onDisconnect);

    try {
        if (req.method !== 'POST') {
            sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
            return;
        }

        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: {
                assertAndRecord: (gateUid, nowMs) =>
                    deps.rateLimiter.assertAndRecord(gateUid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
            },
            nowMs: deps.nowMs,
        });
        // Parse (pure, no branch work) only to discriminate the branch;
        // the shared gate still runs before any branch validation,
        // decrypt, reserve, or upstream call. Gate messages stay
        // branch-specific exactly as the two former functions sent them.
        const callerBody = parseRequestJson(req);
        const byokBranch = isByokEnvelope(callerBody);

        if (!gate.ok) {
            // ENC-1327: log the gate's refusal classification, mirroring
            // otelProxy's otel_proxy_gate_rejected fields, so a refused
            // call is diagnosable from logs alone. Bounded enum/code
            // values only; never token material.
            logger.warn('inference proxy: gate rejected', {
                status: gate.code === 'unauthenticated' ? 401 : gate.code === 'permission-denied' ? 403 : 429,
                gateCode: gate.code,
                reason: gate.code === 'unauthenticated' ? gate.reason : gate.code,
                ...(gate.code === 'unauthenticated' && gate.authErrorCode
                    ? { authErrorCode: gate.authErrorCode }
                    : {}),
            });
            if (gate.code === 'unauthenticated') {
                sendError(
                    res,
                    401,
                    'unauthenticated',
                    byokBranch
                        ? 'User must be logged in to use BYOK proxy.'
                        : 'User must be logged in to use inference.',
                );
            } else if (gate.code === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                sendError(
                    res,
                    429,
                    'rate_limited',
                    byokBranch
                        ? 'BYOK proxy rate limit exceeded. Please try again later.'
                        : 'Inference rate limit exceeded. Please try again later.',
                );
            }
            return;
        }
        uid = gate.uid;

        if (byokBranch) {
            await handleByokBranch({
                uid,
                callerBody,
                res,
                deps,
                signal: controller.signal,
                isDisconnected: () => clientDisconnected,
            });
            return;
        }
        const validated = await validateCatalogRequest(
            callerBody,
            deps.providedLiveCatalog
                ? { resolver: deps.providedLiveCatalog, uid }
                : undefined,
        );
        if (!validated.ok) {
            sendError(res, validated.status, validated.code, validated.message);
            return;
        }
        model = validated.model;
        catalogModel = validated.catalogModel;
        catalogSource = validated.catalogSource;

        const estimatedMicroUsd = estimateTokensRequestMicroUsd({
            model: validated.catalogModel,
            messages: callerBody?.messages,
            maxCompletionTokens: callerBody?.max_completion_tokens,
            maxTokens: callerBody?.max_tokens,
            reasoningMaxTokens: isRecord(callerBody?.reasoning)
                ? callerBody.reasoning.max_tokens
                : undefined,
            n: callerBody?.n,
            tools: callerBody?.tools,
            toolChoice: callerBody?.tool_choice,
            responseFormat: callerBody?.response_format,
        });
        let reserveResult;
        try {
            reserveResult = await deps.usageMeter.reserveTokens({
                uid,
                model: validated.model,
                estimatedMicroUsd,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('inference proxy: usage reserve failed', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        if (!reserveResult.ok) {
            sendError(res, 402, 'allowance_exceeded', 'Monthly inference allowance exhausted.');
            return;
        }
        reservation = {
            reservationId: reserveResult.reservationId,
            periodKey: reserveResult.periodKey,
        };

        const upstreamOutcome = await callUpstreamWithRetry({
            upstreamKey: deps.upstreamKey,
            ensureInferenceKey: deps.ensureInferenceKey,
            upstreamFetch: deps.upstreamFetch,
            uid,
            serializedUpstreamBody: JSON.stringify(validated.upstreamBody),
            signal: controller.signal,
            isDisconnected: () => clientDisconnected,
        });
        if (upstreamOutcome.kind === 'key_not_provisioned') {
            await releaseReservation('provided_key_not_provisioned');
            sendError(res, 403, 'provided_key_not_provisioned', 'Inference key not provisioned.');
            return;
        }
        if (upstreamOutcome.kind === 'disconnected') {
            await releaseReservation('disconnected_before_upstream_response');
            return;
        }
        const upstream = upstreamOutcome.response;

        if (upstream.status < 200 || upstream.status >= 300) {
            const code = classifyProvidedUpstreamErrorCode(upstream.status);
            await releaseReservation(code);
            await respondWithUpstreamError({
                res,
                upstream,
                uid,
                branch: 'provided',
                fallbackCode: code,
                redact: upstreamOutcome.redactKey,
                logMeta: {
                    model,
                    upstreamModel: catalogModel.upstreamId,
                    ...(validated.upstreamBody.provider !== undefined
                        ? { providerRouting: validated.upstreamBody.provider }
                        : {}),
                },
                isDisconnected: () => clientDisconnected,
                signal: controller.signal,
            });
            return;
        }

        if (validated.stream) {
            await streamUpstreamResponse(upstream, res, {
                fireUsage,
                isDisconnected: () => clientDisconnected,
                markStreamCompleted: () => {
                    streamCompleted = true;
                },
            });
            return;
        }

        await forwardBuffered(upstream, res, {
            fireUsage,
            isDisconnected: () => clientDisconnected,
            isAborted: () => controller.signal.aborted,
        });
    } catch (error) {
        // Best-effort release; the reaper is the backstop if this fails.
        await releaseReservation('unexpected_error');
        if (clientDisconnected || controller.signal.aborted || res.headersSent) {
            return;
        }
        logger.warn('inference proxy: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

interface BufferedForwardingHooks {
    fireUsage: (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ) => Promise<void>;
    isDisconnected: () => boolean;
    isAborted: () => boolean;
}

async function forwardBuffered(
    upstream: Response,
    res: InferenceProxyResponseLike,
    hooks: BufferedForwardingHooks,
): Promise<void> {
    let responseText: string;
    try {
        responseText = await upstream.text();
    } catch (error) {
        await hooks.fireUsage('aborted', undefined);
        if (hooks.isDisconnected() || hooks.isAborted()) {
            return;
        }
        throw error;
    }
    let parsed: unknown;
    try {
        parsed = JSON.parse(responseText);
    } catch {
        await hooks.fireUsage('completed', undefined);
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    const usage = isRecord(parsed) && isRecord(parsed.usage) ? parsed.usage : undefined;
    await hooks.fireUsage('completed', usage);
    if (!res.headersSent && !hooks.isDisconnected()) {
        res.status(upstream.status).json(parsed);
    }
}

interface StreamForwardingHooks {
    fireUsage: (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ) => Promise<void>;
    isDisconnected: () => boolean;
    markStreamCompleted: () => void;
}

async function streamUpstreamResponse(
    upstream: Response,
    res: InferenceProxyResponseLike,
    hooks: StreamForwardingHooks,
): Promise<void> {
    const extractor = new SseUsageExtractor();
    res.writeHead(200, {
        'Content-Type': 'text/event-stream',
        'Cache-Control': 'no-cache',
    });

    if (!upstream.body) {
        hooks.markStreamCompleted();
        await hooks.fireUsage('completed', extractor.usage);
        res.end();
        return;
    }

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder();
    let drainResolve: (() => void) | undefined;
    const wakeOnDrain = (): void => {
        const resolve = drainResolve;
        drainResolve = undefined;
        resolve?.();
    };
    res.on('drain', wakeOnDrain);
    res.on('close', wakeOnDrain);
    res.on('error', wakeOnDrain);
    const waitForDrain = (): Promise<void> =>
        new Promise<void>((resolve) => {
            drainResolve = resolve;
        });
    let readerFailed = false;
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (value && value.byteLength > 0) {
                extractor.feed(decoder.decode(value, { stream: true }));
                if (!hooks.isDisconnected()) {
                    const canContinue = res.write(value);
                    if (!canContinue) {
                        await waitForDrain();
                    }
                }
            }
            if (hooks.isDisconnected()) {
                break;
            }
        }
    } catch {
        readerFailed = true;
    }
    const tail = decoder.decode();
    if (tail.length > 0) {
        extractor.feed(tail);
    }
    extractor.flush();

    if (readerFailed || hooks.isDisconnected()) {
        await hooks.fireUsage('aborted', extractor.usage);
        res.end();
        return;
    }
    hooks.markStreamCompleted();
    await hooks.fireUsage('completed', extractor.usage);
    res.end();
}

function defaultInferenceProxyDeps(): InferenceProxyDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        upstreamKey: getDefaultUpstreamKeyResolver(),
        ensureInferenceKey: async (uid) => {
            await handleEnsureInferenceKey(uid, createDefaultKeyProvisioningDeps());
        },
        providedLiveCatalog: getDefaultProvidedLiveModelResolver(),
        upstreamFetch: fetch,
        onUsage: defaultOnUsage,
        usageMeter: getDefaultUsageMeter(),
        nowMs: () => Date.now(),
        byokStore: getDefaultByokStore(),
        byokKms: getDefaultByokKms(),
    };
}

export const inferenceProxy = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        timeoutSeconds: 900,
        serviceAccount: PROXY_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    async (req, res) => {
        await handleInferenceProxyRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            defaultInferenceProxyDeps(),
        );
    },
);
