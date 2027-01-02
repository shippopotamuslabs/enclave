import {
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnStreamEvent,
} from './gatewayBoundary';
import { nonNegativeFiniteNumber } from './byokShared';
import { cachedTokensFromUsage } from './upstreamForwarding';

/**
 * Shared adapter plumbing (ENC-1501 chomp): the upstream SSE stream
 * pump, usage normalization, and message-text helpers used by both
 * wire adapters. Each adapter keeps its own parser, terminal rules,
 * and usage/finish logic; only the transport and the field-name
 * plumbing live here, so the two adapters cannot drift apart on
 * abort handling, redaction boundaries, or token counting.
 */

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

// --- Upstream SSE pump ---

/** Hooks an adapter parser supplies to the shared pump. */
export interface UpstreamSsePumpHooks {
    /** Decodes one text chunk into normalized events (may set the error state). */
    feed: (text: string) => ServerTurnStreamEvent[];
    /** Drains any unterminated tail line at end of stream. */
    flush: () => ServerTurnStreamEvent[];
    /** True once the parser has latched a terminal in-stream error. */
    errored: () => boolean;
}

/**
 * Pumps one upstream SSE body through an adapter parser: reads each
 * chunk (raced against the abort signal so a disconnect wakes a
 * blocked read even when the transport ignores the signal), yields
 * the parser's events, stops as soon as the parser latches an
 * in-stream error, then feeds the decoder tail and the parser flush.
 * The reader is cancelled on every exit. AbortSignal failures throw;
 * the owning adapter decides the terminal error event, which is why
 * pump completion after `errored()` is silent here.
 */
export async function* pumpUpstreamSse(
    body: ReadableStream<Uint8Array>,
    signal: AbortSignal | undefined,
    hooks: UpstreamSsePumpHooks,
): AsyncIterable<ServerTurnStreamEvent> {
    const reader = body.getReader();
    const decoder = new TextDecoder();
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
            // Reader already settled; cancellation is best-effort.
        }
    }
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

// --- Message text helpers ---

/** The plain text of a message: its content, else its joined text parts. */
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

/** The wire URL for an image part: its URL, else a `data:` URL from its bytes. */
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
