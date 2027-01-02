import { CatalogModel } from './providedRoster';

/**
 * ENC-741 reserve estimator: rough micro-USD hold sizing for token usage.
 * Settlement always uses upstream actuals when available.
 */
export const ESTIMATE_HEADROOM_FACTOR = 1.25;
export const CHARS_PER_TOKEN_ESTIMATE = 3.5;
export const DEFAULT_COMPLETION_CAP_TOKENS = 8192;
export const REASONING_COMPLETION_CAP_TOKENS = 16384;
export const MAX_COMPLETIONS_PER_REQUEST = 16;

function ceilMicro(rawMicro: number): number {
    return Math.ceil(rawMicro - 1e-9);
}

function contentChars(content: unknown): number {
    if (typeof content === 'string') {
        return content.length;
    }
    if (Array.isArray(content)) {
        let total = 0;
        for (const part of content) {
            total += typeof part === 'string' ? part.length : (JSON.stringify(part)?.length ?? 0);
        }
        return total;
    }
    if (content === undefined || content === null) {
        return 0;
    }
    return JSON.stringify(content)?.length ?? 0;
}

function messageChars(messages: unknown): number {
    if (!Array.isArray(messages)) {
        return 0;
    }
    let chars = 0;
    for (const message of messages) {
        if (message && typeof message === 'object') {
            const record = message as Record<string, unknown>;
            if ('content' in record) {
                chars += contentChars(record.content);
            }
            // Assistant tool-call history and replayed reasoning are
            // forwarded text too; counting only `content` undercounts
            // the reserve for tool-heavy turns.
            if ('tool_calls' in record) {
                chars += jsonLength(record.tool_calls);
            }
            if (typeof record.reasoning_content === 'string') {
                chars += record.reasoning_content.length;
            }
        }
    }
    return chars;
}

/**
 * Rough prompt-token estimate: total content characters / 3.5, rounded up.
 * String content counts its length; non-string content parts count their
 * JSON serialization length. This is an approximation for reserving only —
 * settlement always uses upstream actuals when available.
 */
export function estimatePromptTokens(messages: unknown): number {
    return Math.ceil(messageChars(messages) / CHARS_PER_TOKEN_ESTIMATE);
}

function jsonLength(value: unknown): number {
    return value === undefined ? 0 : (JSON.stringify(value)?.length ?? 0);
}

function positiveFiniteMax(values: unknown[]): number | undefined {
    const present = values.filter(
        (value): value is number =>
            typeof value === 'number' && Number.isFinite(value) && value > 0,
    );
    return present.length > 0 ? Math.max(...present) : undefined;
}

export interface EstimateTokensRequestInput {
    model: CatalogModel;
    messages: unknown;
    /** Caller `max_completion_tokens` (legacy field name kept for callers). */
    maxCompletionTokens?: unknown;
    /** Caller `max_tokens`. */
    maxTokens?: unknown;
    /** Caller `reasoning.max_tokens`. */
    reasoningMaxTokens?: unknown;
    /** Caller `n` (completions requested). */
    n?: unknown;
    /** Caller `tools`, counted by JSON serialization length when present. */
    tools?: unknown;
    /** Caller `tool_choice`, counted by JSON length when present and non-string. */
    toolChoice?: unknown;
    /** Caller `response_format`, counted by JSON length when present. */
    responseFormat?: unknown;
}

/**
 * Reserve estimate in micro-USD, covering every forwarded billing field:
 * max(1, ceil(1.25 * (promptTokensEst * promptPrice + completionAllowance
 * * completionPrice))), where promptTokensEst =
 * ceil((messageChars + jsonLength(tools) + (typeof toolChoice === 'string'
 * or absent ? 0 : jsonLength(toolChoice)) + jsonLength(responseFormat))
 * / 3.5); the per-completion cap is, with callerMax = max of the positive
 * finite values among maxCompletionTokens / maxTokens / reasoningMaxTokens,
 * clamp(floor(callerMax), 1, maxOutputTokens ?? ceiling) when a caller max
 * is present and ceiling = min(reasoning ? 16384 : 8192,
 * maxOutputTokens ?? Infinity) otherwise; completionAllowance =
 * perCompletionCap * nClamped, where nClamped is
 * clamp(floor(n), 1, 16) when n is a positive finite number and 1
 * otherwise — the per-completion cap applies first, so the allowance
 * never exceeds maxOutputTokens * nClamped. Prices are the roster
 * `pricing.promptUsdPerMillion` / `pricing.completionUsdPerMillion` (USD
 * per 1M tokens); with micro-USD as the unit, USD-per-million is
 * numerically micro-USD per token.
 */
export function estimateTokensRequestMicroUsd(input: EstimateTokensRequestInput): number {
    const modelMax =
        typeof input.model.maxOutputTokens === 'number' &&
        Number.isFinite(input.model.maxOutputTokens) &&
        input.model.maxOutputTokens > 0
            ? input.model.maxOutputTokens
            : undefined;
    const baseCeiling = input.model.capabilities.reasoning
        ? REASONING_COMPLETION_CAP_TOKENS
        : DEFAULT_COMPLETION_CAP_TOKENS;
    const ceiling = Math.min(baseCeiling, modelMax ?? Number.POSITIVE_INFINITY);
    const callerMax = positiveFiniteMax([
        input.maxCompletionTokens,
        input.maxTokens,
        input.reasoningMaxTokens,
    ]);
    const perCompletionCap =
        callerMax !== undefined
            ? Math.min(Math.max(Math.floor(callerMax), 1), modelMax ?? ceiling)
            : ceiling;
    const nClamped =
        typeof input.n === 'number' && Number.isFinite(input.n) && input.n > 0
            ? Math.min(Math.max(Math.floor(input.n), 1), MAX_COMPLETIONS_PER_REQUEST)
            : 1;
    const completionAllowance = perCompletionCap * nClamped;
    const extraChars =
        jsonLength(input.tools) +
        (typeof input.toolChoice === 'string' ? 0 : jsonLength(input.toolChoice)) +
        jsonLength(input.responseFormat);
    const promptTokensEst = Math.ceil(
        (messageChars(input.messages) + extraChars) / CHARS_PER_TOKEN_ESTIMATE,
    );
    const raw =
        ESTIMATE_HEADROOM_FACTOR *
        (promptTokensEst * input.model.pricing.promptUsdPerMillion +
            completionAllowance * input.model.pricing.completionUsdPerMillion);
    return Math.max(1, ceilMicro(raw));
}
