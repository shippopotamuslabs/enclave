import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnStreamEvent,
    ServerTurnUsage,
} from './gatewayBoundary';
import { nonNegativeFiniteNumber } from './byokShared';
import { cachedTokensFromUsage } from './upstreamForwarding';

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export interface UpstreamSsePumpHooks {
    feed: (text: string) => ServerTurnStreamEvent[];
    flush: () => ServerTurnStreamEvent[];
    errored: () => boolean;
}

export async function* pumpUpstreamSse(
    body: ReadableStream<Uint8Array>,
    signal: AbortSignal | undefined,
    hooks: UpstreamSsePumpHooks,
): AsyncIterable<ServerTurnStreamEvent> {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    // Race each read so disconnect wakes it even when transport ignores abort.
    const readChunk = async (): Promise<ReadableStreamReadResult<Uint8Array>> => {
        if (!signal) {
            return reader.read();
        }
        if (signal.aborted) {
            throw new Error('Gateway upstream aborted.');
        }
        let onAbort: (() => void) | undefined;
        const aborted = new Promise<never>((_resolve, reject) => {
            onAbort = () => reject(new Error('Gateway upstream aborted.'));
            signal.addEventListener('abort', onAbort, { once: true });
        });
        try {
            return await Promise.race([reader.read(), aborted]);
        } finally {
            if (onAbort) {
                signal.removeEventListener('abort', onAbort);
            }
        }
    };
    try {
        for (;;) {
            const { done, value } = await readChunk();
            if (done) break;
            if (value && value.byteLength > 0) {
                for (const event of hooks.feed(decoder.decode(value, { stream: true }))) {
                    yield event;
                }
                if (hooks.errored()) {
                    return;
                }
            }
            if (signal?.aborted) {
                throw new Error('Gateway upstream aborted.');
            }
        }
        const tail = decoder.decode();
        if (tail.length > 0) {
            for (const event of hooks.feed(tail)) {
                yield event;
            }
        }
        if (!hooks.errored()) {
            for (const event of hooks.flush()) {
                yield event;
            }
        }
    } catch (error) {
        if (signal?.aborted) {
            throw error;
        }
        if (hooks.errored()) {
            return;
        }
        throw error;
    } finally {
        try {
            await reader.cancel();
        } catch {
        }
    }
}

export interface UpstreamSseAdapterOptions<Parser> {
    body: Record<string, unknown>;
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    inStreamErrorCode: GatewayErrorCode;
    createParser: () => Parser;
    feed: (parser: Parser, text: string) => ServerTurnStreamEvent[];
    flush: (parser: Parser) => ServerTurnStreamEvent[];
    errored: (parser: Parser) => boolean;
    isTerminal: (parser: Parser) => boolean;
    errorMessage: (parser: Parser) => string;
    finalize: (parser: Parser) => ServerTurnStreamEvent[];
    usage: (parser: Parser) => NormalizedUpstreamUsage | undefined;
    finishReason: (parser: Parser) => EnclaveFinishReason;
    resolvedModelId: (parser: Parser) => string | undefined;
}

export async function* runUpstreamSseAdapter<Parser>(
    options: UpstreamSseAdapterOptions<Parser>,
    signal?: AbortSignal,
): AsyncIterable<ServerTurnStreamEvent> {
    const attempt = await options.callUpstream(JSON.stringify(options.body), signal);
    const { response, redact } = attempt;
    if (response.status < 200 || response.status >= 300) {
        throw new GatewayUpstreamHttpError(response, redact);
    }
    const parser = options.createParser();
    const emitError = (): ServerTurnStreamEvent => ({
        type: 'error',
        code: options.inStreamErrorCode,
        message: redact(options.errorMessage(parser)),
    });
    if (!response.body) {
        yield emitError();
        return;
    }
    for await (const event of pumpUpstreamSse(response.body, signal, {
        feed: (text) => options.feed(parser, text),
        flush: () => options.flush(parser),
        errored: () => options.errored(parser),
    })) {
        yield event;
    }
    if (options.errored(parser) || !options.isTerminal(parser)) {
        yield emitError();
        return;
    }
    for (const event of options.finalize(parser)) {
        yield event;
    }
    const usage = options.usage(parser);
    if (usage) {
        yield { type: 'usage', usage: usage as ServerTurnUsage };
    }
    yield {
        type: 'done',
        finishReason: options.finishReason(parser),
        ...(options.resolvedModelId(parser) !== undefined
            ? { resolvedModelId: options.resolvedModelId(parser) }
            : {}),
    };
}

export interface UpstreamUsageKeyOrders {
    input: readonly string[];
    output: readonly string[];
    reasoningDetails: readonly string[];
}

function firstFiniteNumber(
    raw: Record<string, unknown>,
    keys: readonly string[],
): number | undefined {
    for (const key of keys) {
        const value = nonNegativeFiniteNumber(raw[key]);
        if (value !== undefined) {
            return value;
        }
    }
    return undefined;
}

export interface NormalizedUpstreamUsage {
    inputTokens?: number;
    outputTokens?: number;
    cachedTokens?: number;
    reasoningTokens?: number;
    costUsd?: number;
}

/** Normalizes one raw upstream usage record under an adapter's key order. */
export function normalizeUpstreamUsage(
    raw: Record<string, unknown>,
    orders: UpstreamUsageKeyOrders,
): NormalizedUpstreamUsage | undefined {
    const inputTokens = firstFiniteNumber(raw, orders.input);
    const outputTokens = firstFiniteNumber(raw, orders.output);
    const cachedTokens = cachedTokensFromUsage(raw);
    let reasoningTokens: number | undefined;
    for (const key of orders.reasoningDetails) {
        const details = raw[key];
        if (isRecord(details)) {
            reasoningTokens = nonNegativeFiniteNumber(details.reasoning_tokens);
            if (reasoningTokens !== undefined) {
                break;
            }
        }
    }
    const cost = nonNegativeFiniteNumber(raw.cost);
    if (
        inputTokens === undefined &&
        outputTokens === undefined &&
        cachedTokens === undefined &&
        reasoningTokens === undefined &&
        cost === undefined
    ) {
        return undefined;
    }
    return {
        ...(inputTokens !== undefined ? { inputTokens } : {}),
        ...(outputTokens !== undefined ? { outputTokens } : {}),
        ...(cachedTokens !== undefined ? { cachedTokens } : {}),
        ...(reasoningTokens !== undefined ? { reasoningTokens } : {}),
        ...(cost !== undefined ? { costUsd: cost } : {}),
    };
}

export function plainMessageText(message: ServerTurnMessage): string {
    if (message.content) {
        return message.content;
    }
    if (message.parts !== undefined) {
        return message.parts
            .filter((part) => part.type === 'text')
            .map((part) => (part.type === 'text' ? part.text : ''))
            .join('');
    }
    return '';
}

export function imagePartUrl(
    part: Extract<ServerTurnContentPart, { type: 'image' }>,
): string {
    if (part.url !== undefined) {
        return part.url;
    }
    const mimeType = part.mimeType ?? 'image/png';
    const data = part.data ?? '';
    return data.startsWith('data:') ? data : `data:${mimeType};base64,${data}`;
}

// --- Thinking budgets ---

/** Gateway effort-to-budget map shared by the thinking adapters. */
export const THINKING_BUDGET_BY_EFFORT: Record<string, number> = {
    low: 1024,
    // ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_MEDIUM.
    medium: 1536,
    high: 2048,
    // ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_XHIGH.
    xhigh: 3072,
};

/**
 * Resolves a thinking budget from sampling: an explicit positive
 * `reasoningBudget` wins (through `adjustExplicitBudget` when the
 * adapter applies one), otherwise the effort map applies and
 * `none`/absent means no thinking.
 */
export function resolveThinkingBudget(
    sampling: { reasoningEffort?: string; reasoningBudget?: number },
    adjustExplicitBudget?: (budget: number) => number,
): number | undefined {
    if (sampling.reasoningBudget !== undefined && sampling.reasoningBudget > 0) {
        return adjustExplicitBudget
            ? adjustExplicitBudget(sampling.reasoningBudget)
            : sampling.reasoningBudget;
    }
    if (sampling.reasoningEffort === undefined) {
        return undefined;
    }
    return THINKING_BUDGET_BY_EFFORT[sampling.reasoningEffort];
}

// --- JSON and image payload helpers ---

/** Parses text as a JSON object; invalid JSON and non-object values yield undefined. */
export function parseJsonObject(text: string): Record<string, unknown> | undefined {
    try {
        const parsed = JSON.parse(text) as unknown;
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

/**
 * Decodes a data-carrying image part to its bare base64 payload and
 * effective MIME type: an explicit `mimeType` wins, then the type
 * embedded in a `data:` URL, then `image/png`. URL parts are the
 * caller's branch; this helper reads only `data`.
 */
export function decodeImageDataPart(
    part: Extract<ServerTurnContentPart, { type: 'image' }>,
): { mimeType: string; data: string } {
    const data = part.data ?? '';
    const dataUrl = /^data:([^;,]+);base64,([\s\S]*)$/.exec(data);
    if (dataUrl) {
        return { mimeType: part.mimeType ?? dataUrl[1], data: dataUrl[2] };
    }
    return { mimeType: part.mimeType ?? 'image/png', data };
}
