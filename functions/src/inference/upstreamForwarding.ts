import { logger } from 'firebase-functions';
import { httpErrorCode } from '../security/httpProxyGuard';
import { CatalogModel, CatalogSource } from './providedRoster';
import {
    InferenceProxyErrorCode,
    InferenceProxyResponseLike,
    sendError,
} from './inferenceProxyContract';
import { nonNegativeFiniteNumber } from './byokShared';
import {
    KeyNotProvisionedError,
    ResolvedUpstreamKey,
    UpstreamKeyResolver,
} from './upstreamKeyResolver';

/**
 * Shared upstream forwarding helpers (ENC-1500 chomp): redaction and
 * error classification (ENC-1145), bounded upstream error responses,
 * token-priced settlement (ENC-1044), and the per-user OpenRouter key
 * call with lazy provisioning plus one forced-refresh retry. Both
 * `inferenceProxy` and `inferenceGateway` consume this module;
 * `inferenceProxy` re-exports the names its tests import.
 */

const OPENROUTER_CHAT_COMPLETIONS_URL = 'https://openrouter.ai/api/v1/chat/completions';
const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

const UPSTREAM_ERROR_BODY_EXCERPT_MAX_CHARS = 512;
const UPSTREAM_ERROR_READ_MAX_BYTES = 16 * 1024;
const MIN_EXACT_SECRET_REDACT_LEN = 6;
const BEARER_PATTERN = /\bBearer\s+[^\s"',;]{6,}/gi;
const PROVIDER_KEY_PATTERN = /\bsk-[A-Za-z0-9_*-]{8,}/g;
const KEY_VALUE_TOKEN_PATTERN = /\b(api[_-]?key|key)\s*[:=]\s*["']?[A-Za-z0-9_*-]{8,}["']?/gi;
const EMAIL_PATTERN = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g;

/** Shared exact-secret + pattern redaction for upstream error text (ENC-1145). */
export function redactUpstreamText(text: string, secrets: readonly string[]): string {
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

export function classifyProvidedUpstreamErrorCode(status: number): InferenceProxyErrorCode {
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

export function classifyByokUpstreamErrorCode(status: number): InferenceProxyErrorCode {
    if (status === 401 || status === 403) {
        return 'byok_key_rejected';
    }
    if (status === 404) {
        return 'byok_model_not_found';
    }
    return 'byok_upstream_error';
}

export async function respondWithUpstreamError(params: {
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
    return settleMicroUsdFromCounts(
        catalogModel,
        catalogSource,
        usageCountsFromRawUsage(usage),
        upstreamCostMicroUsd,
    );
}

/** Token counts extracted from either usage dialect, for settling. */
export interface UsageCounts {
    inputTokens?: number;
    outputTokens?: number;
    cachedTokens?: number;
    reasoningTokens?: number;
}

/** Extracts counts from a raw OpenAI-shaped usage record (proxy dialect). */
export function usageCountsFromRawUsage(
    usage: Record<string, unknown> | undefined,
): UsageCounts | undefined {
    if (!usage) {
        return undefined;
    }
    const inputTokens =
        nonNegativeFiniteNumber(usage.prompt_tokens) ??
        nonNegativeFiniteNumber(usage.input_tokens);
    const outputTokens =
        nonNegativeFiniteNumber(usage.completion_tokens) ??
        nonNegativeFiniteNumber(usage.output_tokens);
    let reasoningTokens: number | undefined;
    const completionDetails = usage.completion_tokens_details;
    if (isRecord(completionDetails)) {
        reasoningTokens = nonNegativeFiniteNumber(completionDetails.reasoning_tokens);
    }
    const cachedTokens = cachedTokensFromUsage(usage);
    return {
        ...(inputTokens !== undefined ? { inputTokens } : {}),
        ...(outputTokens !== undefined ? { outputTokens } : {}),
        ...(cachedTokens !== undefined ? { cachedTokens } : {}),
        ...(reasoningTokens !== undefined ? { reasoningTokens } : {}),
    };
}

/**
 * Settle truth table over extracted counts (ENC-1044 R1 #5): the same
 * decision `settleMicroUsd` makes over a raw usage record, without
 * rebuilding one. Token pricing applies when cached tokens were
 * reported and the model publishes a cache-read rate (either source)
 * or the model is live-resolved, and for live-resolved models when
 * upstream reports no cost. A token-priced amount of 0 never discards
 * a positive upstream cost; with no upstream cost a 0 token price
 * settles 0 (genuine free model).
 */
export function settleMicroUsdFromCounts(
    catalogModel: CatalogModel | undefined,
    catalogSource: CatalogSource | undefined,
    counts: UsageCounts | undefined,
    upstreamCostMicroUsd: number | undefined,
): number | undefined {
    if (!catalogModel || !counts) {
        return upstreamCostMicroUsd;
    }
    const { inputTokens: promptTokens, outputTokens: completionTokens } = counts;
    if (promptTokens === undefined || completionTokens === undefined) {
        return upstreamCostMicroUsd;
    }
    const cachedTokens =
        counts.cachedTokens !== undefined
            ? Math.min(counts.cachedTokens, promptTokens)
            : undefined;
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

export interface CallUpstreamWithRetryParams {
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
export async function callUpstreamWithRetry(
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
