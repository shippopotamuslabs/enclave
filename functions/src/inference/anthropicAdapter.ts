import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayProviderAdapter,
    GatewayUpstreamAttempt,
    ServerTurnContentPart,
    ServerTurnRequest,
    ServerTurnStreamEvent,
} from './gatewayBoundary';
import { SseLineFeed } from './sseLineFeed';
import {
    normalizeUpstreamUsage,
    NormalizedUpstreamUsage,
    plainMessageText,
    runUpstreamSseAdapter,
    UpstreamUsageKeyOrders,
} from './adapterShared';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';

export function joinAnthropicMessagesUrl(baseUrl: string): string {
    const trimmed = baseUrl.replace(/\/+$/, '');
    return trimmed.toLowerCase().endsWith('/v1')
        ? `${trimmed}/messages`
        : `${trimmed}/v1/messages`;
}

const ANTHROPIC_PROMPT_CACHE_MODEL_PREFIXES = [
    'claude-sonnet-4-',
    'claude-opus-4-',
    'claude-haiku-4-',
    'claude-3-7-sonnet-',
    'claude-3-5-sonnet-',
    'claude-3-5-haiku-',
    'claude-3-opus-',
    'claude-3-sonnet-20240229',
    'claude-3-sonnet-20241022',
    'claude-3-haiku-20240307',
] as const;

export function supportsAnthropicPromptCaching(modelId: string): boolean {
    const slash = modelId.indexOf('/');
    const normalized = (slash === -1 ? modelId : modelId.slice(slash + 1)).toLowerCase();
    return ANTHROPIC_PROMPT_CACHE_MODEL_PREFIXES.some((prefix) =>
        normalized.startsWith(prefix),
    );
}

const EPHEMERAL_CACHE_CONTROL = { type: 'ephemeral' } as const;

export const ANTHROPIC_DEFAULT_MAX_TOKENS = 4096;

const THINKING_BUDGET_MIN = 1024;
const THINKING_BUDGET_BY_EFFORT: Record<string, number> = {
    low: 1024,
    medium: 1536,
    high: 2048,
    xhigh: 3072,
};

export function resolveAnthropicThinkingBudget(sampling: {
    reasoningEffort?: string;
    reasoningBudget?: number;
}): number | undefined {
    if (sampling.reasoningBudget !== undefined && sampling.reasoningBudget > 0) {
        return Math.max(THINKING_BUDGET_MIN, sampling.reasoningBudget);
    }
    if (sampling.reasoningEffort === undefined) {
        return undefined;
    }
    return THINKING_BUDGET_BY_EFFORT[sampling.reasoningEffort];
}

function wireImageBlock(
    part: Extract<ServerTurnContentPart, { type: 'image' }>,
): Record<string, unknown> {
    if (part.url !== undefined) {
        return { type: 'image', source: { type: 'url', url: part.url } };
    }
    const data = part.data ?? '';
    const dataUrl = /^data:([^;,]+);base64,([\s\S]*)$/.exec(data);
    if (dataUrl) {
        return {
            type: 'image',
            source: {
                type: 'base64',
                media_type: part.mimeType ?? dataUrl[1],
                data: dataUrl[2],
            },
        };
    }
    return {
        type: 'image',
        source: {
            type: 'base64',
            media_type: part.mimeType ?? 'image/png',
            data,
        },
    };
}

function parseToolInput(argumentsJson: string): Record<string, unknown> {
    try {
        const parsed = JSON.parse(argumentsJson) as unknown;
        return isRecord(parsed) ? parsed : {};
    } catch {
        return {};
    }
}

interface WireMessage {
    role: 'user' | 'assistant';
    content: Record<string, unknown>[];
}

function buildSystemBlocks(
    request: ServerTurnRequest,
    useCaching: boolean,
): Record<string, unknown>[] {
    const systemBlocks: Record<string, unknown>[] = [];
    if (request.systemPrompt !== undefined && request.systemPrompt.length > 0) {
        systemBlocks.push({ type: 'text', text: request.systemPrompt });
    }
    for (const message of request.messages) {
        if (message.role !== 'system') {
            continue;
        }
        const text = plainMessageText(message);
        if (text.length > 0) {
            systemBlocks.push({ type: 'text', text });
        }
    }
    if (useCaching && systemBlocks.length > 0) {
        systemBlocks[systemBlocks.length - 1].cache_control = { ...EPHEMERAL_CACHE_CONTROL };
    }
    return systemBlocks;
}

interface BuiltWireMessages {
    wireMessages: WireMessage[];
    lastLiveUserIndex: number;
    appendWireMessage: (wire: WireMessage) => number;
}

function buildWireMessages(request: ServerTurnRequest): BuiltWireMessages {
    const wireMessages: WireMessage[] = [];
    const appendWireMessage = (wire: WireMessage): number => {
        const last = wireMessages[wireMessages.length - 1];
        if (last && last.role === wire.role) {
            last.content.push(...wire.content);
            return wireMessages.length - 1;
        }
        wireMessages.push(wire);
        return wireMessages.length - 1;
    };
    let lastLiveUserIndex = -1;

    for (const message of request.messages) {
        if (message.role === 'system') {
            continue;
        }
        if (message.role === 'tool') {
            appendWireMessage({
                role: 'user',
                content: [
                    {
                        type: 'tool_result',
                        tool_use_id: message.toolCallId ?? '',
                        content: plainMessageText(message),
                    },
                ],
            });
            continue;
        }
        if (message.role === 'assistant') {
            const blocks: Record<string, unknown>[] = [];
            if (message.content) {
                blocks.push({ type: 'text', text: message.content });
            }
            if (message.parts !== undefined) {
                for (const part of message.parts) {
                    if (part.type === 'text' && part.text !== '') {
                        blocks.push({ type: 'text', text: part.text });
                    }
                }
            }
            if (message.toolCalls !== undefined) {
                for (const call of message.toolCalls) {
                    blocks.push({
                        type: 'tool_use',
                        id: call.id,
                        name: call.name,
                        input: parseToolInput(call.arguments),
                    });
                }
            }
            if (blocks.length > 0) {
                appendWireMessage({ role: 'assistant', content: blocks });
            }
            continue;
        }
        const blocks: Record<string, unknown>[] = [];
        if (message.content) {
            blocks.push({ type: 'text', text: message.content });
        }
        if (message.parts !== undefined) {
            for (const part of message.parts) {
                if (part.type === 'text') {
                    if (part.text !== '') {
                        blocks.push({ type: 'text', text: part.text });
                    }
                } else {
                    blocks.push(wireImageBlock(part));
                }
            }
        }
        if (blocks.length > 0) {
            lastLiveUserIndex = appendWireMessage({ role: 'user', content: blocks });
        }
    }

    let droppedLeading = 0;
    while (
        wireMessages.length > 0 &&
        (wireMessages[0].role === 'assistant' ||
            wireMessages[0].content.every((block) => block.type === 'tool_result'))
    ) {
        wireMessages.shift();
        droppedLeading += 1;
    }
    return {
        wireMessages,
        lastLiveUserIndex: lastLiveUserIndex >= 0 ? lastLiveUserIndex - droppedLeading : -1,
        appendWireMessage,
    };
}

export function buildAnthropicBody(request: ServerTurnRequest): Record<string, unknown> {
    const { sampling } = request;
    const hasToolUseHistory = request.messages.some(
        (message) =>
            message.role === 'assistant' &&
            message.toolCalls !== undefined &&
            message.toolCalls.length > 0,
    );
    const thinkingBudget = hasToolUseHistory
        ? undefined
        : resolveAnthropicThinkingBudget(sampling);
    let maxTokens = sampling.maxTokens ?? ANTHROPIC_DEFAULT_MAX_TOKENS;
    if (thinkingBudget !== undefined && maxTokens <= thinkingBudget) {
        maxTokens = thinkingBudget + ANTHROPIC_DEFAULT_MAX_TOKENS;
    }
    const clampedBudget =
        thinkingBudget !== undefined ? Math.min(thinkingBudget, maxTokens - 1) : undefined;
    const useCaching = supportsAnthropicPromptCaching(request.model);
    const systemBlocks = buildSystemBlocks(request, useCaching);
    const { wireMessages, lastLiveUserIndex, appendWireMessage } = buildWireMessages(request);

    let cacheBreakpointIndex = -1;
    if (useCaching && wireMessages.length >= 2) {
        cacheBreakpointIndex = wireMessages.length - 2;
        const stableTail = wireMessages[cacheBreakpointIndex];
        const lastBlock = stableTail.content[stableTail.content.length - 1];
        if (lastBlock) {
            lastBlock.cache_control = { ...EPHEMERAL_CACHE_CONTROL };
        }
    }

    const volatile = request.volatileContext?.trim();
    if (volatile) {
        const prependVolatile = (blocks: Record<string, unknown>[]): void => {
            const firstText = blocks.find((block) => block.type === 'text');
            if (firstText && typeof firstText.text === 'string') {
                firstText.text = `${volatile}\n\n${firstText.text}`;
            } else {
                blocks.unshift({ type: 'text', text: volatile });
            }
        };
        const trailing = wireMessages[wireMessages.length - 1];
        const targetBeforeBreakpoint =
            cacheBreakpointIndex >= 0 &&
            lastLiveUserIndex >= 0 &&
            lastLiveUserIndex < cacheBreakpointIndex;
        if (targetBeforeBreakpoint) {
            if (trailing && trailing.role === 'user') {
                prependVolatile(trailing.content);
            } else {
                appendWireMessage({ role: 'user', content: [{ type: 'text', text: volatile }] });
            }
        } else if (lastLiveUserIndex >= 0) {
            prependVolatile(wireMessages[lastLiveUserIndex].content);
        } else if (trailing && trailing.role === 'user') {
            prependVolatile(trailing.content);
        } else {
            appendWireMessage({ role: 'user', content: [{ type: 'text', text: volatile }] });
        }
    }

    if (wireMessages.length === 0) {
        const systemText = systemBlocks
            .map((block) => (typeof block.text === 'string' ? block.text : ''))
            .filter((text) => text.length > 0)
            .join('\n\n');
        wireMessages.push({
            role: 'user',
            content: [{ type: 'text', text: systemText || 'Continue.' }],
        });
    }

    const body: Record<string, unknown> = {
        model: request.model,
        max_tokens: maxTokens,
        messages: wireMessages,
        stream: true,
    };
    if (systemBlocks.length > 0) {
        body.system = systemBlocks;
    }
    if (clampedBudget !== undefined) {
        body.thinking = { type: 'enabled', budget_tokens: clampedBudget };
    } else {
        if (sampling.temperature !== undefined) {
            body.temperature = Math.min(1, Math.max(0, sampling.temperature));
        } else if (sampling.topP !== undefined) {
            body.top_p = sampling.topP;
        }
        if (sampling.topK !== undefined) {
            body.top_k = sampling.topK;
        }
    }
    if (request.tools.length > 0) {
        const sorted = [...request.tools].sort((a, b) => a.name.localeCompare(b.name));
        body.tools = sorted.map((tool, index) => {
            const wire: Record<string, unknown> = {
                name: tool.name,
                ...(tool.description !== undefined ? { description: tool.description } : {}),
                input_schema: tool.parameters,
            };
            if (useCaching && index === sorted.length - 1) {
                wire.cache_control = { ...EPHEMERAL_CACHE_CONTROL };
            }
            return wire;
        });
    }
    if (request.toolChoice !== undefined && request.tools.length > 0) {
        const choice = request.toolChoice;
        body.tool_choice =
            typeof choice === 'string'
                ? choice === 'required'
                    ? clampedBudget !== undefined
                        ? { type: 'auto' }
                        : { type: 'any' }
                    : { type: choice }
                : clampedBudget !== undefined
                  ? { type: 'auto' }
                  : { type: 'tool', name: choice.name };
    }
    return body;
}

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

const ANTHROPIC_USAGE_KEYS: UpstreamUsageKeyOrders = {
    input: ['input_tokens', 'prompt_tokens'],
    output: ['output_tokens', 'completion_tokens'],
    reasoningDetails: ['completion_tokens_details'],
};

function normalizeFinishReason(raw: string | undefined): EnclaveFinishReason {
    switch (raw) {
        case 'end_turn':
        case 'stop_sequence':
            return 'stop';
        case 'tool_use':
            return 'tool_use';
        case 'max_tokens':
            return 'max_tokens';
        default:
            return 'other';
    }
}

function extractAnthropicReasoningTokens(
    raw: Record<string, unknown> | undefined,
): number | undefined {
    if (!raw) {
        return undefined;
    }
    const details = raw.completion_tokens_details;
    if (isRecord(details)) {
        const nested = nonNegativeFiniteNumber(details.reasoning_tokens);
        if (nested !== undefined) {
            return nested;
        }
    }
    return nonNegativeFiniteNumber(raw.reasoning_tokens);
}

type TrackedBlockKind = 'text' | 'thinking' | 'tool_use' | 'other';

interface TrackedBlock {
    kind: TrackedBlockKind;
    ordinal?: number;
    id?: string;
    name?: string;
    arguments: string;
    signature?: string;
    emittedFinal: boolean;
}

class AnthropicSseParser {
    private readonly lines = new SseLineFeed();
    private readonly blocks = new Map<number, TrackedBlock>();
    private readonly ordinalByBlockIndex = new Map<number, number>();
    private nextToolOrdinal = 0;
    private startUsageRaw: Record<string, unknown> | undefined;
    private deltaUsageRaw: Record<string, unknown> | undefined;
    private stopReasonRaw: string | undefined;
    private stopped = false;
    resolvedModelId: string | undefined;
    inStreamError: { message: string } | undefined;
    sawMessageStop = false;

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

    get finishReason(): EnclaveFinishReason {
        return normalizeFinishReason(this.stopReasonRaw);
    }

    mergedUsage(): NormalizedUpstreamUsage | undefined {
        const mergedRaw: Record<string, unknown> = { ...this.startUsageRaw };
        if (this.deltaUsageRaw) {
            for (const [key, value] of Object.entries(this.deltaUsageRaw)) {
                if (typeof value === 'number' && Number.isFinite(value)) {
                    mergedRaw[key] = value;
                }
            }
        }
        const normalized = normalizeUpstreamUsage(mergedRaw, ANTHROPIC_USAGE_KEYS);
        const reasoning =
            extractAnthropicReasoningTokens(this.deltaUsageRaw) ??
            extractAnthropicReasoningTokens(this.startUsageRaw);
        if (!normalized) {
            return reasoning !== undefined ? { reasoningTokens: reasoning } : undefined;
        }
        const cacheRead = nonNegativeFiniteNumber(mergedRaw.cache_read_input_tokens);
        const withCache =
            cacheRead !== undefined ? { ...normalized, cachedTokens: cacheRead } : normalized;
        return reasoning !== undefined ? { ...withCache, reasoningTokens: reasoning } : withCache;
    }

    finalizePendingToolCalls(): ServerTurnStreamEvent[] {
        const events: ServerTurnStreamEvent[] = [];
        const toolBlocks = [...this.blocks.values()]
            .filter((block) => block.kind === 'tool_use')
            .sort((a, b) => (a.ordinal ?? 0) - (b.ordinal ?? 0));
        for (const block of toolBlocks) {
            if (!block.emittedFinal && block.name !== undefined) {
                block.emittedFinal = true;
                events.push(this.finalEvent(block));
            }
        }
        return events;
    }

    private finalEvent(block: TrackedBlock): ServerTurnStreamEvent {
        return {
            type: 'tool_call',
            id: block.id ?? `call_${block.ordinal ?? 0}`,
            name: block.name as string,
            arguments: block.arguments === '' ? '{}' : block.arguments,
        };
    }

    private resolveToolOrdinal(blockIndex: number): number {
        const known = this.ordinalByBlockIndex.get(blockIndex);
        if (known !== undefined) {
            return known;
        }
        const ordinal = this.nextToolOrdinal;
        this.nextToolOrdinal += 1;
        this.ordinalByBlockIndex.set(blockIndex, ordinal);
        return ordinal;
    }

    private registerToolBlock(
        blockIndex: number,
        fields: { id?: string; name?: string; initialArguments?: string },
    ): TrackedBlock {
        const ordinal = this.resolveToolOrdinal(blockIndex);
        let tracked = this.blocks.get(blockIndex);
        if (!tracked) {
            tracked = { kind: 'tool_use', ordinal, arguments: '', emittedFinal: false };
            this.blocks.set(blockIndex, tracked);
        }
        tracked.kind = 'tool_use';
        tracked.ordinal = ordinal;
        if (fields.id !== undefined) tracked.id = fields.id;
        if (fields.name !== undefined) tracked.name = fields.name;
        if (fields.initialArguments !== undefined) {
            tracked.arguments = fields.initialArguments;
        }
        return tracked;
    }

    private nonEmptyString(value: unknown): string | undefined {
        return typeof value === 'string' && value.length > 0 ? value : undefined;
    }

    private numericIndex(value: unknown): number | undefined {
        return typeof value === 'number' && Number.isFinite(value)
            ? Math.floor(value)
            : undefined;
    }

    private processLine(line: string): ServerTurnStreamEvent[] {
        if (this.inStreamError || this.stopped) {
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
        const type = typeof parsed.type === 'string' ? parsed.type : undefined;
        switch (type) {
            case 'message_start': {
                const message = isRecord(parsed.message) ? parsed.message : undefined;
                if (message) {
                    const model = this.nonEmptyString(message.model);
                    if (model !== undefined) {
                        this.resolvedModelId = model;
                    }
                    if (isRecord(message.usage)) {
                        this.startUsageRaw = message.usage;
                    }
                }
                return [];
            }
            case 'content_block_start': {
                const index = this.numericIndex(parsed.index);
                const block = isRecord(parsed.content_block) ? parsed.content_block : undefined;
                if (index === undefined || !block) {
                    return [];
                }
                const blockType = typeof block.type === 'string' ? block.type : undefined;
                if (blockType === 'tool_use') {
                    const initialInput = isRecord(block.input) ? block.input : undefined;
                    const initialArguments =
                        initialInput && Object.keys(initialInput).length > 0
                            ? JSON.stringify(initialInput)
                            : undefined;
                    const tracked = this.registerToolBlock(index, {
                        id: this.nonEmptyString(block.id),
                        name: this.nonEmptyString(block.name),
                        initialArguments,
                    });
                    return [
                        {
                            type: 'tool_call_delta',
                            index: tracked.ordinal as number,
                            ...(tracked.id !== undefined ? { id: tracked.id } : {}),
                            ...(tracked.name !== undefined ? { name: tracked.name } : {}),
                            ...(initialArguments !== undefined
                                ? { argumentsDelta: initialArguments }
                                : {}),
                        },
                    ];
                }
                const kind: TrackedBlockKind =
                    blockType === 'text'
                        ? 'text'
                        : blockType === 'thinking'
                          ? 'thinking'
                          : 'other';
                let tracked = this.blocks.get(index);
                if (!tracked) {
                    tracked = { kind, arguments: '', emittedFinal: false };
                    this.blocks.set(index, tracked);
                }
                if (kind === 'thinking') {
                    const signature = this.nonEmptyString(block.signature);
                    if (signature !== undefined) {
                        tracked.signature = (tracked.signature ?? '') + signature;
                    }
                }
                if (kind === 'text') {
                    const text = this.nonEmptyString(block.text);
                    return text !== undefined ? [{ type: 'text_delta', text }] : [];
                }
                if (kind === 'thinking') {
                    const text = this.nonEmptyString(block.thinking);
                    return text !== undefined ? [{ type: 'thinking_delta', text }] : [];
                }
                return [];
            }
            case 'content_block_delta': {
                const index = this.numericIndex(parsed.index);
                const delta = isRecord(parsed.delta) ? parsed.delta : undefined;
                if (index === undefined || !delta) {
                    return [];
                }
                const deltaType = typeof delta.type === 'string' ? delta.type : undefined;
                if (deltaType === 'text_delta' || (deltaType === undefined && typeof delta.text === 'string')) {
                    const text = this.nonEmptyString(delta.text);
                    return text !== undefined ? [{ type: 'text_delta', text }] : [];
                }
                if (
                    deltaType === 'thinking_delta' ||
                    (deltaType === undefined && typeof delta.thinking === 'string')
                ) {
                    const text = this.nonEmptyString(delta.thinking);
                    return text !== undefined ? [{ type: 'thinking_delta', text }] : [];
                }
                if (deltaType === 'signature_delta') {
                    const signature = this.nonEmptyString(delta.signature);
                    if (signature !== undefined) {
                        let tracked = this.blocks.get(index);
                        if (!tracked) {
                            tracked = { kind: 'thinking', arguments: '', emittedFinal: false };
                            this.blocks.set(index, tracked);
                        }
                        tracked.signature = (tracked.signature ?? '') + signature;
                    }
                    return [];
                }
                if (
                    deltaType === 'input_json_delta' ||
                    (deltaType === undefined && typeof delta.partial_json === 'string')
                ) {
                    const partial =
                        typeof delta.partial_json === 'string' ? delta.partial_json : undefined;
                    const tracked = this.registerToolBlock(index, {});
                    if (partial !== undefined) {
                        tracked.arguments += partial;
                    }
                    return [
                        {
                            type: 'tool_call_delta',
                            index: tracked.ordinal as number,
                            ...(partial !== undefined && partial.length > 0
                                ? { argumentsDelta: partial }
                                : {}),
                        },
                    ];
                }
                return [];
            }
            case 'content_block_stop': {
                const index = this.numericIndex(parsed.index);
                if (index === undefined) {
                    return [];
                }
                const tracked = this.blocks.get(index);
                if (
                    tracked &&
                    tracked.kind === 'tool_use' &&
                    !tracked.emittedFinal &&
                    tracked.name !== undefined
                ) {
                    tracked.emittedFinal = true;
                    return [this.finalEvent(tracked)];
                }
                return [];
            }
            case 'message_delta': {
                const delta = isRecord(parsed.delta) ? parsed.delta : undefined;
                const stopReason = delta ? this.nonEmptyString(delta.stop_reason) : undefined;
                if (stopReason !== undefined) {
                    this.stopReasonRaw = stopReason;
                }
                if (isRecord(parsed.usage)) {
                    this.deltaUsageRaw = parsed.usage;
                }
                return [];
            }
            case 'message_stop':
                this.sawMessageStop = true;
                this.stopped = true;
                return this.finalizePendingToolCalls();
            case 'error': {
                const errorValue = isRecord(parsed.error) ? parsed.error : undefined;
                const message =
                    (errorValue ? this.nonEmptyString(errorValue.message) : undefined) ??
                    IN_STREAM_ERROR_MESSAGE;
                this.inStreamError = { message };
                return [];
            }
            case 'ping':
            default:
                return [];
        }
    }
}

export interface AnthropicAdapterConfig {
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    inStreamErrorCode: GatewayErrorCode;
    preparedBody?: Record<string, unknown>;
}

export function createAnthropicAdapter(
    config: AnthropicAdapterConfig,
): GatewayProviderAdapter {
    return {
        id: 'anthropic',
        async *streamTurn(
            request: ServerTurnRequest,
            signal?: AbortSignal,
        ): AsyncIterable<ServerTurnStreamEvent> {
            const body = config.preparedBody ?? buildAnthropicBody(request);
            yield* runUpstreamSseAdapter(
                {
                    body,
                    callUpstream: config.callUpstream,
                    inStreamErrorCode: config.inStreamErrorCode,
                    createParser: () => new AnthropicSseParser(),
                    feed: (parser, text) => parser.feed(text),
                    flush: (parser) => parser.flush(),
                    errored: (parser) => parser.inStreamError !== undefined,
                    isTerminal: (parser) => parser.sawMessageStop,
                    errorMessage: (parser) =>
                        parser.inStreamError?.message ?? IN_STREAM_ERROR_MESSAGE,
                    finalize: (parser) => parser.finalizePendingToolCalls(),
                    usage: (parser) => parser.mergedUsage(),
                    finishReason: (parser) => parser.finishReason,
                    resolvedModelId: (parser) => parser.resolvedModelId,
                },
                signal,
            );
        },
    };
}
