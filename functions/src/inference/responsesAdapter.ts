import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayProviderAdapter,
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnRequest,
    ServerTurnStreamEvent,
    ServerTurnUsage,
} from './gatewayBoundary';
import { SseLineFeed } from './sseLineFeed';
import {
    imagePartUrl,
    normalizeUpstreamUsage,
    plainMessageText,
    pumpUpstreamSse,
    UpstreamUsageKeyOrders,
} from './adapterShared';

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function wireContentPart(
    part: ServerTurnContentPart,
    role: 'user' | 'assistant' | 'system',
): Record<string, unknown> {
    if (part.type === 'text') {
        return role === 'assistant'
            ? { type: 'output_text', text: part.text }
            : { type: 'input_text', text: part.text };
    }
    return { type: 'input_image', image_url: imagePartUrl(part) };
}

function wireTextPart(
    role: 'user' | 'assistant' | 'system',
    text: string,
): Record<string, unknown> {
    return role === 'assistant'
        ? { type: 'output_text', text }
        : { type: 'input_text', text };
}

function wireMessageContent(
    message: ServerTurnMessage,
    role: 'user' | 'assistant' | 'system',
): Record<string, unknown>[] {
    const parts: Record<string, unknown>[] = [];
    if (message.content) {
        parts.push(wireTextPart(role, message.content));
    }
    if (message.parts !== undefined) {
        for (const part of message.parts) {
            if (role === 'assistant' && part.type === 'image') {
                continue;
            }
            parts.push(wireContentPart(part, role));
        }
    }
    return parts;
}

const MAX_THREAD_ID_CHARS = 256;
const THREAD_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]*$/;

function validThreadId(threadId: string | undefined): string | undefined {
    if (
        threadId === undefined ||
        threadId.length === 0 ||
        threadId.length > MAX_THREAD_ID_CHARS ||
        !THREAD_ID_PATTERN.test(threadId)
    ) {
        return undefined;
    }
    return threadId;
}

export function buildResponsesBody(
    request: ServerTurnRequest,
): Record<string, unknown> {
    const input: Record<string, unknown>[] = [];
    for (const message of request.messages) {
        if (message.role === 'tool') {
            const output = plainMessageText(message);
            input.push({
                type: 'function_call_output',
                call_id: message.toolCallId ?? '',
                output: output.length > 0 ? output : '{}',
            });
            continue;
        }
        if (message.role === 'assistant') {
            const content = wireMessageContent(message, 'assistant');
            if (content.length > 0) {
                input.push({ role: 'assistant', content });
            }
            if (message.toolCalls !== undefined) {
                for (const call of message.toolCalls) {
                    input.push({
                        type: 'function_call',
                        call_id: call.id,
                        name: call.name,
                        arguments: call.arguments,
                    });
                }
            }
            continue;
        }
        const role = message.role === 'system' ? 'system' : 'user';
        input.push({ role, content: wireMessageContent(message, role) });
    }

    const volatile = request.volatileContext?.trim();
    if (volatile) {
        let target: Record<string, unknown> | undefined;
        for (let i = input.length - 1; i >= 0; i -= 1) {
            if (input[i].role === 'user') {
                target = input[i];
                break;
            }
        }
        if (!target) {
            input.push({ role: 'user', content: [wireTextPart('user', volatile)] });
        } else {
            const content = target.content as Record<string, unknown>[];
            const first = content[0];
            if (first?.type === 'input_text' && typeof first.text === 'string') {
                first.text = `${volatile}\n\n${first.text}`;
            } else {
                content.unshift(wireTextPart('user', volatile));
            }
        }
    }

    const body: Record<string, unknown> = {
        model: request.model,
        input,
        stream: true,
        store: false,
    };
    const threadId = validThreadId(request.threadId);
    if (threadId !== undefined) {
        body.prompt_cache_key = threadId;
    }
    if (request.systemPrompt !== undefined && request.systemPrompt.length > 0) {
        body.instructions = request.systemPrompt;
    }
    const { sampling } = request;
    const reasoningEnabled =
        (sampling.reasoningEffort !== undefined && sampling.reasoningEffort !== 'none') ||
        sampling.reasoningBudget !== undefined;
    if (!reasoningEnabled) {
        if (sampling.temperature !== undefined) {
            body.temperature = sampling.temperature;
        }
        if (sampling.topP !== undefined) {
            body.top_p = sampling.topP;
        }
    }
    if (sampling.maxTokens !== undefined) {
        body.max_output_tokens = sampling.maxTokens;
    }
    if (sampling.reasoningEffort !== undefined && sampling.reasoningEffort !== 'none') {
        body.reasoning = { effort: sampling.reasoningEffort, summary: 'concise' };
    }
    if (request.tools.length > 0) {
        body.tools = [...request.tools]
            .sort((a, b) => a.name.localeCompare(b.name))
            .map((tool) => ({
                type: 'function',
                name: tool.name,
                ...(tool.description !== undefined ? { description: tool.description } : {}),
                parameters: tool.parameters,
            }));
    }
    if (request.tools.length > 0 && request.toolChoice !== undefined) {
        body.tool_choice =
            typeof request.toolChoice === 'string'
                ? request.toolChoice
                : { type: 'function', name: request.toolChoice.name };
    }
    return body;
}

export const RESPONSES_SESSION_HEADER = 'x-opencode-session';

export function buildResponsesSessionHeaders(
    request: Pick<ServerTurnRequest, 'threadId'>,
    options: { customBaseUrl?: boolean } = {},
): Record<string, string> {
    if (options.customBaseUrl === false) {
        return {};
    }
    const threadId = validThreadId(request.threadId);
    if (threadId === undefined) {
        return {};
    }
    return { [RESPONSES_SESSION_HEADER]: threadId };
}

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

const RESPONSES_USAGE_KEYS: UpstreamUsageKeyOrders = {
    input: ['input_tokens', 'prompt_tokens'],
    output: ['output_tokens', 'completion_tokens'],
    reasoningDetails: ['output_tokens_details', 'completion_tokens_details'],
};

interface TrackedFunctionCall {
    id?: string;
    itemId?: string;
    name?: string;
    arguments: string;
    emittedFinal: boolean;
}

type TerminalKind = 'completed' | 'incomplete_max' | 'incomplete_other';

class ResponsesSseParser {
    private readonly lines = new SseLineFeed();
    private readonly calls = new Map<number, TrackedFunctionCall>();
    private readonly ordinalByOutputIndex = new Map<number, number>();
    private readonly ordinalByItemId = new Map<string, number>();
    resolvedModelId: string | undefined;
    usageRaw: Record<string, unknown> | undefined;
    terminal: TerminalKind | undefined;
    finishReason: EnclaveFinishReason | undefined;
    inStreamError = false;
    inStreamErrorMessage: string | undefined;

    feed(text: string): ServerTurnStreamEvent[] {
        const events: ServerTurnStreamEvent[] = [];
        this.lines.feed(text, (line) => {
            events.push(...this.processLine(line));
        });
        return events;
    }

    flush(): ServerTurnStreamEvent[] {
        if (this.inStreamError || this.terminal !== undefined) {
            return [];
        }
        const events: ServerTurnStreamEvent[] = [];
        this.lines.flush((line) => {
            events.push(...this.processLine(line));
        });
        return events;
    }

    private isSettled(): boolean {
        return this.inStreamError || this.terminal !== undefined;
    }

    private registerCall(
        ordinal: number,
        fields: { id?: string; itemId?: string; name?: string; arguments?: string },
    ): TrackedFunctionCall {
        let tracked = this.calls.get(ordinal);
        if (!tracked) {
            tracked = { arguments: '', emittedFinal: false };
            this.calls.set(ordinal, tracked);
        }
        if (fields.id !== undefined) tracked.id = fields.id;
        if (fields.itemId !== undefined) {
            tracked.itemId = fields.itemId;
            this.ordinalByItemId.set(fields.itemId, ordinal);
        }
        if (fields.name !== undefined) tracked.name = fields.name;
        if (
            fields.arguments !== undefined &&
            (fields.arguments.length > 0 || tracked.arguments.length === 0)
        ) {
            tracked.arguments = fields.arguments;
        }
        return tracked;
    }

    private functionCallFields(item: Record<string, unknown>): {
        id?: string;
        itemId?: string;
        name?: string;
        arguments?: string;
    } {
        const nonEmpty = (value: unknown): string | undefined =>
            typeof value === 'string' && value.length > 0 ? value : undefined;
        return {
            id: nonEmpty(item.call_id),
            itemId: nonEmpty(item.id),
            name: nonEmpty(item.name),
            arguments: typeof item.arguments === 'string' ? item.arguments : undefined,
        };
    }

    private resolveOrdinal(outputIndex: unknown, itemId: unknown): number {
        if (typeof itemId === 'string' && itemId.length > 0) {
            const knownByItem = this.ordinalByItemId.get(itemId);
            if (knownByItem !== undefined) {
                return knownByItem;
            }
        }
        if (typeof outputIndex === 'number' && Number.isFinite(outputIndex)) {
            const key = Math.floor(outputIndex);
            const known = this.ordinalByOutputIndex.get(key);
            if (known !== undefined) {
                return known;
            }
            const ordinal = this.calls.size;
            this.ordinalByOutputIndex.set(key, ordinal);
            return ordinal;
        }
        return this.calls.size === 0 ? 0 : Math.max(...this.calls.keys()) + 1;
    }

    private finalEvent(index: number, call: TrackedFunctionCall): ServerTurnStreamEvent {
        return {
            type: 'tool_call',
            id: call.id ?? `call_${index}`,
            name: call.name as string,
            arguments: call.arguments,
        };
    }

    private finalizePendingCalls(): ServerTurnStreamEvent[] {
        const events: ServerTurnStreamEvent[] = [];
        for (const [index, call] of [...this.calls.entries()].sort((a, b) => a[0] - b[0])) {
            if (!call.emittedFinal && call.name !== undefined) {
                call.emittedFinal = true;
                events.push(this.finalEvent(index, call));
            }
        }
        return events;
    }

    private settleTerminal(
        kind: TerminalKind,
        response: Record<string, unknown>,
    ): ServerTurnStreamEvent[] {
        this.terminal = kind;
        if (isRecord(response.usage)) {
            this.usageRaw = response.usage;
        }
        if (Array.isArray(response.output)) {
            response.output.forEach((rawItem, outputIndex) => {
                if (!isRecord(rawItem) || rawItem.type !== 'function_call') {
                    return;
                }
                const fields = this.functionCallFields(rawItem);
                let ordinal = this.ordinalByOutputIndex.get(outputIndex);
                if (ordinal === undefined && fields.itemId !== undefined) {
                    ordinal = this.ordinalByItemId.get(fields.itemId);
                }
                if (ordinal === undefined) {
                    ordinal = this.calls.size;
                }
                this.ordinalByOutputIndex.set(outputIndex, ordinal);
                this.registerCall(ordinal, fields);
            });
        }
        this.finishReason = kind === 'incomplete_max'
            ? 'max_tokens'
            : kind === 'incomplete_other'
              ? 'other'
              : this.calls.size > 0
                ? 'tool_use'
                : 'stop';
        return this.finalizePendingCalls();
    }

    private latchError(
        parsed: Record<string, unknown>,
        response: Record<string, unknown> | undefined,
    ): void {
        this.inStreamError = true;
        const candidates: unknown[] = [
            isRecord(response?.error) ? response.error.message : undefined,
            parsed.message,
            isRecord(parsed.error) ? parsed.error.message : undefined,
            typeof parsed.error === 'string' ? parsed.error : undefined,
        ];
        for (const candidate of candidates) {
            if (typeof candidate === 'string' && candidate.trim().length > 0) {
                this.inStreamErrorMessage = candidate;
                return;
            }
        }
    }

    private processLine(line: string): ServerTurnStreamEvent[] {
        if (this.isSettled()) {
            return [];
        }
        const trimmed = line.trim();
        if (!trimmed.startsWith('data:')) {
            return [];
        }
        const payload = trimmed.slice('data:'.length).trim();
        if (payload.length === 0 || payload === '[DONE]') {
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
        const response = isRecord(parsed.response) ? parsed.response : undefined;
        if (response && typeof response.model === 'string' && response.model.trim().length > 0) {
            this.resolvedModelId = response.model;
        }
        const type = typeof parsed.type === 'string' ? parsed.type : undefined;
        switch (type) {
            case 'response.created':
            case 'response.in_progress':
            case 'response.queued':
                return [];
            case 'response.output_text.delta':
            case 'response.refusal.delta': {
                const delta = typeof parsed.delta === 'string' ? parsed.delta : undefined;
                return delta !== undefined && delta.length > 0
                    ? [{ type: 'text_delta', text: delta }]
                    : [];
            }
            case 'response.reasoning_summary_text.delta':
            case 'response.reasoning_text.delta': {
                const delta = typeof parsed.delta === 'string' ? parsed.delta : undefined;
                return delta !== undefined && delta.length > 0
                    ? [{ type: 'thinking_delta', text: delta }]
                    : [];
            }
            case 'response.output_item.added': {
                const item = isRecord(parsed.item) ? parsed.item : undefined;
                if (!item || item.type !== 'function_call') {
                    return [];
                }
                const fields = this.functionCallFields(item);
                const ordinal = this.resolveOrdinal(parsed.output_index, fields.itemId);
                this.registerCall(ordinal, fields);
                return [{
                    type: 'tool_call_delta',
                    index: ordinal,
                    ...(fields.id !== undefined ? { id: fields.id } : {}),
                    ...(fields.name !== undefined ? { name: fields.name } : {}),
                    ...(fields.arguments !== undefined && fields.arguments.length > 0
                        ? { argumentsDelta: fields.arguments }
                        : {}),
                }];
            }
            case 'response.function_call_arguments.delta': {
                const index = this.resolveOrdinal(parsed.output_index, parsed.item_id);
                const delta = typeof parsed.delta === 'string' ? parsed.delta : undefined;
                const tracked = this.registerCall(index, {
                    itemId: typeof parsed.item_id === 'string' ? parsed.item_id : undefined,
                });
                if (delta !== undefined) {
                    tracked.arguments += delta;
                }
                return [{
                    type: 'tool_call_delta',
                    index,
                    ...(delta !== undefined && delta.length > 0 ? { argumentsDelta: delta } : {}),
                }];
            }
            case 'response.function_call_arguments.done': {
                const index = this.resolveOrdinal(parsed.output_index, parsed.item_id);
                const args = typeof parsed.arguments === 'string' ? parsed.arguments : undefined;
                this.registerCall(index, {
                    itemId: typeof parsed.item_id === 'string' ? parsed.item_id : undefined,
                    arguments: args,
                });
                return [];
            }
            case 'response.output_item.done': {
                const item = isRecord(parsed.item) ? parsed.item : undefined;
                if (!item || item.type !== 'function_call') {
                    return [];
                }
                const fields = this.functionCallFields(item);
                const ordinal = this.resolveOrdinal(parsed.output_index, fields.itemId);
                const tracked = this.registerCall(ordinal, fields);
                if (tracked.emittedFinal || tracked.name === undefined) {
                    return [];
                }
                tracked.emittedFinal = true;
                return [this.finalEvent(ordinal, tracked)];
            }
            case 'response.completed': {
                if (!response) {
                    this.inStreamError = true;
                    return [];
                }
                return this.settleTerminal('completed', response);
            }
            case 'response.incomplete': {
                const details = response && isRecord(response.incomplete_details)
                    ? response.incomplete_details
                    : undefined;
                if (!response) {
                    this.latchError(parsed, response);
                    return [];
                }
                if (details?.reason === 'max_output_tokens') {
                    return this.settleTerminal('incomplete_max', response);
                }
                if (details?.reason === 'content_filter') {
                    return this.settleTerminal('incomplete_other', response);
                }
                this.latchError(parsed, response);
                return [];
            }
            case 'response.failed':
            case 'response.error':
            case 'error':
                this.latchError(parsed, response);
                return [];
            default:
                return [];
        }
    }
}

export interface ResponsesAdapterConfig {
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    inStreamErrorCode: GatewayErrorCode;
    preparedBody?: Record<string, unknown>;
}

export function createResponsesAdapter(
    config: ResponsesAdapterConfig,
): GatewayProviderAdapter {
    return {
        id: 'responses',
        async *streamTurn(
            request: ServerTurnRequest,
            signal?: AbortSignal,
        ): AsyncIterable<ServerTurnStreamEvent> {
            const body = config.preparedBody ?? buildResponsesBody(request);
            const attempt = await config.callUpstream(JSON.stringify(body), signal);
            const { response, redact } = attempt;
            if (response.status < 200 || response.status >= 300) {
                throw new GatewayUpstreamHttpError(response, redact);
            }
            const parser = new ResponsesSseParser();
            const emitError = (): ServerTurnStreamEvent => ({
                type: 'error',
                code: config.inStreamErrorCode,
                message: redact(parser.inStreamErrorMessage ?? IN_STREAM_ERROR_MESSAGE),
            });
            if (!response.body) {
                yield emitError();
                return;
            }
            for await (const event of pumpUpstreamSse(response.body, signal, {
                feed: (text) => parser.feed(text),
                flush: () => parser.flush(),
                errored: () => parser.inStreamError,
            })) {
                yield event;
            }
            if (parser.inStreamError || parser.terminal === undefined) {
                yield emitError();
                return;
            }
            if (parser.usageRaw) {
                const usage = normalizeUpstreamUsage(parser.usageRaw, RESPONSES_USAGE_KEYS);
                if (usage) {
                    yield { type: 'usage', usage: usage as ServerTurnUsage };
                }
            }
            yield {
                type: 'done',
                finishReason: parser.finishReason ?? 'other',
                ...(parser.resolvedModelId !== undefined
                    ? { resolvedModelId: parser.resolvedModelId }
                    : {}),
            };
        },
    };
}
