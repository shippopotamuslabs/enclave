import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayProviderAdapter,
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnRequest,
    ServerTurnStreamEvent,
    ServerTurnUsage,
} from './gatewayBoundary';
import { nonNegativeFiniteNumber } from './byokShared';
import { SseLineFeed } from './sseLineFeed';
import { cachedTokensFromUsage } from './upstreamForwarding';

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function wireContentPart(part: ServerTurnContentPart): Record<string, unknown> {
    if (part.type === 'text') {
        return { type: 'text', text: part.text };
    }
    if (part.url !== undefined) {
        return { type: 'image_url', image_url: { url: part.url } };
    }
    const mimeType = part.mimeType ?? 'image/png';
    const data = part.data ?? '';
    const url = data.startsWith('data:') ? data : `data:${mimeType};base64,${data}`;
    return { type: 'image_url', image_url: { url } };
}

function wireMessageContent(message: ServerTurnMessage): string | Record<string, unknown>[] {
    if (message.parts !== undefined && message.parts.length > 0) {
        const parts: Record<string, unknown>[] = [];
        if (message.content) {
            parts.push({ type: 'text', text: message.content });
        }
        for (const part of message.parts) {
            parts.push(wireContentPart(part));
        }
        return parts;
    }
    return message.content ?? '';
}

function plainMessageText(message: ServerTurnMessage): string {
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

export type ChatCompletionsEndpointKind = 'openrouter' | 'canonical';

export function buildChatCompletionsBody(
    request: ServerTurnRequest,
    options: { includeProviderRouting?: boolean; endpointKind?: ChatCompletionsEndpointKind } = {},
): Record<string, unknown> {
    const wireMessages: Record<string, unknown>[] = [];
    if (request.systemPrompt !== undefined && request.systemPrompt.length > 0) {
        wireMessages.push({ role: 'system', content: request.systemPrompt });
    }
    for (const message of request.messages) {
        if (message.role === 'tool') {
            wireMessages.push({
                role: 'tool',
                tool_call_id: message.toolCallId ?? '',
                content: plainMessageText(message),
            });
            continue;
        }
        if (message.role === 'assistant') {
            const wire: Record<string, unknown> = {
                role: 'assistant',
                content: wireMessageContent(message),
            };
            if (message.toolCalls !== undefined && message.toolCalls.length > 0) {
                wire.tool_calls = message.toolCalls.map((call) => ({
                    id: call.id,
                    type: 'function',
                    function: { name: call.name, arguments: call.arguments },
                }));
            }
            if (
                request.sampling.includeReasoningContent === true &&
                message.reasoningContent !== undefined &&
                message.reasoningContent.length > 0
            ) {
                wire.reasoning_content = message.reasoningContent;
            }
            wireMessages.push(wire);
            continue;
        }
        wireMessages.push({ role: message.role, content: wireMessageContent(message) });
    }

    const volatile = request.volatileContext?.trim();
    if (volatile) {
        let target: Record<string, unknown> | undefined;
        for (let i = wireMessages.length - 1; i >= 0; i -= 1) {
            if (wireMessages[i].role === 'user') {
                target = wireMessages[i];
                break;
            }
        }
        if (!target) {
            wireMessages.push({ role: 'user', content: volatile });
        } else if (typeof target.content === 'string') {
            target.content = `${volatile}\n\n${target.content}`;
        } else if (Array.isArray(target.content)) {
            target.content = [
                { type: 'text', text: volatile },
                ...(target.content as Record<string, unknown>[]),
            ];
        } else {
            target.content = volatile;
        }
    }

    const body: Record<string, unknown> = {
        model: request.model,
        messages: wireMessages,
        stream: true,
        stream_options: { include_usage: true },
    };
    const { sampling } = request;
    if (sampling.temperature !== undefined) {
        body.temperature = sampling.temperature;
    }
    if (sampling.topP !== undefined) {
        body.top_p = sampling.topP;
    }
    if (sampling.topK !== undefined && options.endpointKind === 'openrouter') {
        body.top_k = sampling.topK;
    }
    if (sampling.maxTokens !== undefined) {
        body.max_tokens = sampling.maxTokens;
    }
    if (sampling.reasoningEffort !== undefined && sampling.reasoningEffort !== 'none') {
        body.reasoning_effort = sampling.reasoningEffort;
    }
    if (request.tools.length > 0) {
        body.tools = [...request.tools]
            .sort((a, b) => a.name.localeCompare(b.name))
            .map((tool) => ({
                type: 'function',
                function: {
                    name: tool.name,
                    ...(tool.description !== undefined ? { description: tool.description } : {}),
                    parameters: tool.parameters,
                },
            }));
    }
    if (request.tools.length > 0 && request.toolChoice !== undefined) {
        body.tool_choice =
            typeof request.toolChoice === 'string'
                ? request.toolChoice
                : { type: 'function', function: { name: request.toolChoice.name } };
    }
    const routing = request.openRouterRouting;
    if (options.includeProviderRouting === true && routing !== undefined) {
        const provider: Record<string, unknown> = {};
        if (routing.order !== undefined) provider.order = routing.order;
        if (routing.only !== undefined) provider.only = routing.only;
        if (routing.allowFallbacks !== undefined) provider.allow_fallbacks = routing.allowFallbacks;
        if (routing.requireParameters !== undefined) provider.require_parameters = routing.requireParameters;
        if (routing.zdr !== undefined) provider.zdr = routing.zdr;
        if (routing.dataCollection !== undefined) provider.data_collection = routing.dataCollection;
        if (routing.sort !== undefined) provider.sort = routing.sort;
        if (Object.keys(provider).length > 0) {
            body.provider = provider;
        }
    }
    return body;
}

export interface GatewayUpstreamAttempt {
    response: Response;
    redact: (text: string) => string;
}

export interface ChatCompletionsAdapterConfig {
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    inStreamErrorCode: GatewayErrorCode;
    preparedBody?: Record<string, unknown>;
    includeProviderRouting?: boolean;
    endpointKind?: ChatCompletionsEndpointKind;
}

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

function normalizeFinishReason(raw: string | undefined): EnclaveFinishReason {
    switch (raw) {
        case 'stop':
            return 'stop';
        case 'tool_calls':
            return 'tool_use';
        case 'length':
            return 'max_tokens';
        default:
            return 'other';
    }
}

export interface NormalizedUpstreamUsage {
    inputTokens?: number;
    outputTokens?: number;
    cachedTokens?: number;
    reasoningTokens?: number;
    costUsd?: number;
}

export function normalizeUpstreamUsage(
    raw: Record<string, unknown>,
): NormalizedUpstreamUsage | undefined {
    const inputTokens =
        nonNegativeFiniteNumber(raw.prompt_tokens) ?? nonNegativeFiniteNumber(raw.input_tokens);
    const outputTokens =
        nonNegativeFiniteNumber(raw.completion_tokens) ??
        nonNegativeFiniteNumber(raw.output_tokens);
    const cachedTokens = cachedTokensFromUsage(raw);
    let reasoningTokens: number | undefined;
    if (isRecord(raw.completion_tokens_details)) {
        reasoningTokens = nonNegativeFiniteNumber(raw.completion_tokens_details.reasoning_tokens);
    }
    if (reasoningTokens === undefined && isRecord(raw.output_tokens_details)) {
        reasoningTokens = nonNegativeFiniteNumber(raw.output_tokens_details.reasoning_tokens);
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

interface TrackedToolCall {
    id?: string;
    name?: string;
    arguments: string;
}

function resolveToolCallIndex(
    explicitIndex: number | undefined,
    incomingId: string | undefined,
    incomingName: string | undefined,
    calls: Map<number, TrackedToolCall>,
    lastIndex: number | undefined,
): number {
    if (explicitIndex !== undefined && explicitIndex >= 0) {
        return explicitIndex;
    }
    if (calls.size === 0) {
        return 0;
    }
    if (incomingId !== undefined) {
        for (const [index, call] of calls) {
            if (call.id === incomingId) {
                return index;
            }
        }
    }
    const lastTracked = lastIndex !== undefined ? calls.get(lastIndex) : undefined;
    const idDiffers =
        incomingId !== undefined && lastTracked?.id !== undefined && incomingId !== lastTracked.id;
    const nameDiffers =
        incomingName !== undefined &&
        lastTracked?.name !== undefined &&
        incomingName !== lastTracked.name;
    if (idDiffers || nameDiffers) {
        return Math.max(...calls.keys()) + 1;
    }
    if (lastIndex !== undefined && calls.has(lastIndex)) {
        return lastIndex;
    }
    if (calls.size === 1) {
        return [...calls.keys()][0];
    }
    return Math.max(...calls.keys());
}

class ChatCompletionsSseParser {
    private readonly lines = new SseLineFeed();
    private readonly calls = new Map<number, TrackedToolCall>();
    private lastToolCallIndex: number | undefined;
    finishReasonRaw: string | undefined;
    resolvedModelId: string | undefined;
    usageRaw: Record<string, unknown> | undefined;
    inStreamError: { message: string } | undefined;
    sawDoneMarker = false;

    feed(text: string): ServerTurnStreamEvent[] {
        const events: ServerTurnStreamEvent[] = [];
        this.lines.feed(text, (line) => {
            events.push(...this.processLine(line));
        });
        return events;
    }

    flush(): ServerTurnStreamEvent[] {
        if (this.inStreamError) {
            return [];
        }
        const events: ServerTurnStreamEvent[] = [];
        this.lines.flush((line) => {
            events.push(...this.processLine(line));
        });
        return events;
    }

    completedToolCalls(): Extract<ServerTurnStreamEvent, { type: 'tool_call' }>[] {
        return [...this.calls.entries()]
            .sort(([a], [b]) => a - b)
            .filter(([, call]) => call.name !== undefined)
            .map(([index, call]) => ({
                type: 'tool_call' as const,
                id: call.id ?? `call_${index}`,
                name: call.name as string,
                arguments: call.arguments,
            }));
    }

    private processLine(line: string): ServerTurnStreamEvent[] {
        if (this.inStreamError) {
            return [];
        }
        const trimmed = line.trim();
        if (!trimmed.startsWith('data:')) {
            return [];
        }
        const payload = trimmed.slice('data:'.length).trim();
        if (payload.length === 0) {
            return [];
        }
        if (payload === '[DONE]') {
            this.sawDoneMarker = true;
            return [];
        }
        let parsed: unknown;
        try {
            parsed = JSON.parse(payload) as unknown;
        } catch {
            return [];
        }
        if (!isRecord(parsed)) {
            return [];
        }
        if (typeof parsed.model === 'string' && parsed.model.trim().length > 0) {
            this.resolvedModelId = parsed.model;
        }
        if (isRecord(parsed.usage) && Object.keys(parsed.usage).length > 0) {
            this.usageRaw = parsed.usage;
        }
        const events: ServerTurnStreamEvent[] = [];
        const errorValue = parsed.error;
        if (errorValue !== undefined && errorValue !== null) {
            let message = IN_STREAM_ERROR_MESSAGE;
            if (isRecord(errorValue) && typeof errorValue.message === 'string' && errorValue.message.trim().length > 0) {
                message = errorValue.message;
            } else if (typeof errorValue === 'string' && errorValue.trim().length > 0) {
                message = errorValue;
            }
            this.inStreamError = { message };
            return events;
        }
        const choices = Array.isArray(parsed.choices) ? parsed.choices : undefined;
        const first = choices?.find((choice) => isRecord(choice));
        if (first === undefined) {
            return events;
        }
        const choice = first as Record<string, unknown>;
        if (
            typeof choice.finish_reason === 'string' &&
            choice.finish_reason.trim().length > 0
        ) {
            this.finishReasonRaw = choice.finish_reason;
        }
        const delta = isRecord(choice.delta) ? choice.delta : undefined;
        if (!delta) {
            return events;
        }
        if (typeof delta.content === 'string' && delta.content.length > 0) {
            events.push({ type: 'text_delta', text: delta.content });
        }
        const reasoning =
            typeof delta.reasoning_content === 'string' && delta.reasoning_content.length > 0
                ? delta.reasoning_content
                : typeof delta.reasoning === 'string' && delta.reasoning.length > 0
                  ? delta.reasoning
                  : undefined;
        if (reasoning !== undefined) {
            events.push({ type: 'thinking_delta', text: reasoning });
        }
        if (Array.isArray(delta.tool_calls)) {
            for (const element of delta.tool_calls) {
                if (!isRecord(element)) continue;
                const fn = isRecord(element.function) ? element.function : undefined;
                const incomingId = typeof element.id === 'string' && element.id.length > 0 ? element.id : undefined;
                const incomingName =
                    fn !== undefined && typeof fn.name === 'string' && fn.name.length > 0 ? fn.name : undefined;
                const explicitIndex =
                    typeof element.index === 'number' && Number.isFinite(element.index)
                        ? Math.floor(element.index)
                        : undefined;
                const index = resolveToolCallIndex(
                    explicitIndex,
                    incomingId,
                    incomingName,
                    this.calls,
                    this.lastToolCallIndex,
                );
                let tracked = this.calls.get(index);
                if (!tracked) {
                    tracked = { arguments: '' };
                    this.calls.set(index, tracked);
                }
                const argumentsDelta =
                    fn !== undefined && typeof fn.arguments === 'string' ? fn.arguments : undefined;
                if (incomingId !== undefined) tracked.id = incomingId;
                if (incomingName !== undefined) tracked.name = incomingName;
                if (argumentsDelta !== undefined) tracked.arguments += argumentsDelta;
                this.lastToolCallIndex = index;
                const deltaEvent: Extract<ServerTurnStreamEvent, { type: 'tool_call_delta' }> = {
                    type: 'tool_call_delta',
                    index,
                    ...(incomingId !== undefined ? { id: incomingId } : {}),
                    ...(incomingName !== undefined ? { name: incomingName } : {}),
                    ...(argumentsDelta !== undefined && argumentsDelta.length > 0
                        ? { argumentsDelta }
                        : {}),
                };
                events.push(deltaEvent);
            }
        }
        return events;
    }
}

export class GatewayUpstreamHttpError extends Error {
    readonly response: Response;
    readonly redact: (text: string) => string;

    constructor(response: Response, redact: (text: string) => string = (text) => text) {
        super(`Gateway upstream HTTP ${response.status}.`);
        this.name = 'GatewayUpstreamHttpError';
        this.response = response;
        this.redact = redact;
    }
}

export function createChatCompletionsAdapter(
    config: ChatCompletionsAdapterConfig,
): GatewayProviderAdapter {
    return {
        id: 'chat-completions',
        async *streamTurn(
            request: ServerTurnRequest,
            signal?: AbortSignal,
        ): AsyncIterable<ServerTurnStreamEvent> {
            const body =
                config.preparedBody ??
                buildChatCompletionsBody(request, {
                    includeProviderRouting: config.includeProviderRouting === true,
                    endpointKind: config.endpointKind,
                });
            const attempt = await config.callUpstream(JSON.stringify(body), signal);
            const { response, redact } = attempt;
            if (response.status < 200 || response.status >= 300) {
                throw new GatewayUpstreamHttpError(response, redact);
            }
            const parser = new ChatCompletionsSseParser();
            const emitError = (): ServerTurnStreamEvent => ({
                type: 'error',
                code: config.inStreamErrorCode,
                message: redact(parser.inStreamError?.message ?? IN_STREAM_ERROR_MESSAGE),
            });
            if (!response.body) {
                yield emitError();
                return;
            }
            const reader = response.body.getReader();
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
                        for (const event of parser.feed(decoder.decode(value, { stream: true }))) {
                            yield event;
                        }
                        if (parser.inStreamError) {
                            yield emitError();
                            return;
                        }
                    }
                    if (signal?.aborted) {
                        throw new Error('Gateway upstream aborted.');
                    }
                }
                const tail = decoder.decode();
                if (tail.length > 0) {
                    for (const event of parser.feed(tail)) {
                        yield event;
                    }
                }
                if (!parser.inStreamError) {
                    for (const event of parser.flush()) {
                        yield event;
                    }
                }
            } catch (error) {
                if (signal?.aborted) {
                    throw error;
                }
                if (parser.inStreamError) {
                    yield emitError();
                    return;
                }
                throw error;
            } finally {
                try {
                    await reader.cancel();
                } catch {
                }
            }
            if (parser.inStreamError) {
                yield emitError();
                return;
            }
            if (!parser.sawDoneMarker && parser.finishReasonRaw === undefined) {
                yield emitError();
                return;
            }
            for (const call of parser.completedToolCalls()) {
                yield call;
            }
            if (parser.usageRaw) {
                const usage = normalizeUpstreamUsage(parser.usageRaw);
                if (usage) {
                    yield { type: 'usage', usage: usage as ServerTurnUsage };
                }
            }
            yield {
                type: 'done',
                finishReason: normalizeFinishReason(parser.finishReasonRaw),
                ...(parser.resolvedModelId !== undefined
                    ? { resolvedModelId: parser.resolvedModelId }
                    : {}),
            };
        },
    };
}

