import {
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnStreamEvent,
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
