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

/**
 * Shared adapter plumbing (ENC-1501 chomp, runner ENC-1502 chomp):
 * the upstream SSE stream pump, the adapter stream runner, usage
 * normalization, and message-text helpers used by all three wire
 * adapters. Each adapter keeps its own parser, terminal rules,
 * and usage/finish logic; only the transport envelope and the
 * field-name plumbing live here, so the adapters cannot drift
 * apart on abort handling, redaction boundaries, or token
 * counting.
 */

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

// --- Adapter stream runner (ENC-1502 chomp) ---

/**
 * Hooks one adapter's parser supplies to the shared stream runner:
 * the transport envelope (attempt, non-2xx throw, pump) is identical
 * across adapters; only the parser, its terminal rule, and its
 * final-usage mapping differ.
 */
export interface UpstreamSseAdapterOptions<Parser> {
    /** Prebuilt wire body for this turn (built once by the adapter). */
    body: Record<string, unknown>;
    /** Performs the upstream POST and returns the attempt with its redactor. */
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    /** Error code for in-stream and truncated-stream terminal errors. */
    inStreamErrorCode: GatewayErrorCode;
    createParser: () => Parser;
    feed: (parser: Parser, text: string) => ServerTurnStreamEvent[];
    flush: (parser: Parser) => ServerTurnStreamEvent[];
    /** True once the parser latched an in-stream error. */
    errored: (parser: Parser) => boolean;
    /** True once the parser saw its protocol terminal event. */
    isTerminal: (parser: Parser) => boolean;
    /** Pre-redaction terminal error message for this parser state. */
    errorMessage: (parser: Parser) => string;
    /** Events to emit after a clean terminal, before usage/done. */
    finalize: (parser: Parser) => ServerTurnStreamEvent[];
    usage: (parser: Parser) => NormalizedUpstreamUsage | undefined;
    finishReason: (parser: Parser) => EnclaveFinishReason;
    resolvedModelId: (parser: Parser) => string | undefined;
}

/**
 * Runs one upstream adapter turn end to end: posts the serialized
 * body, throws `GatewayUpstreamHttpError` on a non-2xx response (the
 * handler applies the frozen JSON error taxonomy), pumps the SSE
 * body through the parser, then settles exactly one way — a terminal
 * redacted `error` event when the parser latched an in-stream error
 * or the stream ended without its terminal event, else the
 * adapter's final events, usage, and `done`.
 */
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

// --- Usage normalization ---

/**
 * Ordered raw-field candidates per adapter dialect. ChatCompletions
 * reads `prompt_tokens`/`completion_tokens` first; Responses reads
 * `input_tokens`/`output_tokens` first. Reasoning details follow the
 * same primary-first order. Cached tokens go through
 * `cachedTokensFromUsage`, which already accepts both detail shapes.
 */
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
