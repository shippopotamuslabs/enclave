import { CatalogModel } from './catalog';

/**
 * ENC-741 reserve estimator: rough micro-USD hold sizing for token usage.
 * Settlement always uses upstream actuals when available.
 */
export const ESTIMATE_HEADROOM_FACTOR = 1.25;
export const CHARS_PER_TOKEN_ESTIMATE = 3.5;
export const DEFAULT_COMPLETION_CAP_TOKENS = 8192;
export const REASONING_COMPLETION_CAP_TOKENS = 16384;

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

/**
 * Rough prompt-token estimate: total content characters / 3.5, rounded up.
 * String content counts its length; non-string content parts count their
 * JSON serialization length. This is an approximation for reserving only —
 * settlement always uses upstream actuals when available.
 */
export function estimatePromptTokens(messages: unknown): number {
    if (!Array.isArray(messages)) {
        return 0;
    }
    let chars = 0;
    for (const message of messages) {
        if (message && typeof message === 'object' && 'content' in message) {
            chars += contentChars((message as { content: unknown }).content);
        }
    }
    return Math.ceil(chars / CHARS_PER_TOKEN_ESTIMATE);
}

export interface EstimateTokensRequestInput {
    model: CatalogModel;
    messages: unknown;
    maxCompletionTokens?: unknown;
}

/**
 * Reserve estimate in micro-USD:
 * ceil(1.25 * (promptTokensEst * promptPrice + completionCap * completionPrice)),
 * minimum 1. Prices are catalog.ts `pricing.promptUsdPerMillion` /
 * `pricing.completionUsdPerMillion` (USD per 1M tokens); with micro-USD as
 * the unit, USD-per-million is numerically micro-USD per token.
 * completionCap: with a positive finite caller max,
 * clamp(floor(caller), 1, maxOutputTokens ?? ceiling) — never estimate
 * below what the caller explicitly authorized upstream to generate,
 * bounded by the model true max (`maxOutputTokens`). Without a caller
 * max, the ceiling: min(reasoning ? 16384 : 8192, maxOutputTokens ?? Infinity).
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
    const caller = input.maxCompletionTokens;
    const completionCap =
        typeof caller === 'number' && Number.isFinite(caller) && caller > 0
            ? Math.min(Math.max(Math.floor(caller), 1), modelMax ?? ceiling)
            : ceiling;
    const promptTokensEst = estimatePromptTokens(input.messages);
    const raw =
        ESTIMATE_HEADROOM_FACTOR *
        (promptTokensEst * input.model.pricing.promptUsdPerMillion +
            completionCap * input.model.pricing.completionUsdPerMillion);
    return Math.max(1, ceilMicro(raw));
}
