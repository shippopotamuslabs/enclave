import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayProviderAdapter,
    GatewayUpstreamAttempt,
    ServerTurnContentPart,
    ServerTurnRequest,
    ServerTurnStreamEvent,
    ServerTurnUsage,
} from './gatewayBoundary';
import { SseLineFeed } from './sseLineFeed';
import {
    normalizeUpstreamUsage,
    plainMessageText,
    runUpstreamSseAdapter,
    UpstreamUsageKeyOrders,
} from './adapterShared';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';

/**
 * Anthropic Messages wire adapter (ENC-1502): builds the Messages API
 * request body from internal models and normalizes upstream SSE
 * events back into internal stream events. Same call contract as the
 * ChatCompletions and Responses adapters (`{response, redact}`
 * attempts, one `GatewayUpstreamHttpError` class) so the gateway
 * handler picks the adapter by deterministic routing and never falls
 * back between surfaces.
 *
 * Wire decisions, from the pre-ENC-1165 Android implementation
 * (`AnthropicRequestMapper`, `AnthropicWireMessageMapper`,
 * `AnthropicPromptCacheSupport`, `AnthropicSdkBaseUrl`,
 * `AnthropicInferenceServiceImpl` stream handling,
 * `ProviderFinishReasonMapper`, `AnthropicReasoningTokenExtractor`):
 *
 * - `max_tokens` is required by the API: `sampling.maxTokens`, else
 *   the historical default 4096 (`DEFAULT_MAX_TOKENS`). When thinking
 *   is enabled and `max_tokens <= budget_tokens`, the historical
 *   mapper bumps `max_tokens` to `budget + 4096` and clamps the
 *   budget to `max_tokens - 1`; both rules carry over.
 * - Thinking budgets are the historical values: an explicit
 *   `reasoningBudget > 0` wins (floored at 1024); otherwise effort
 *   maps low 1024 / medium 1536 / high 2048 / xhigh 3072, and
 *   `none`/absent disables thinking. When thinking is enabled,
 *   `temperature`/`topP`/`topK` are dropped (the ENC-58eb1194c rule:
 *   Anthropic reasoning models reject them); when thinking is
 *   absent they pass through, per the ENC-1502 ticket (the historical
 *   client dropped them unconditionally for Anthropic).
 * - `systemPrompt` and system-role messages become `system` text
 *   blocks. User/assistant text becomes text blocks, tool messages
 *   become user `tool_result` blocks, assistant tool calls become
 *   `tool_use` blocks whose `input` is the parsed arguments JSON
 *   (invalid or non-object JSON becomes `{}`: the gateway builder is
 *   total, where the historical replay threw). Consecutive
 *   same-role messages merge into one wire message, so consecutive
 *   tool results land in a single user message as the API requires
 *   alternation. Image parts become `image` blocks (URL source for
 *   `url`, base64 source for `data`); assistant image parts are
 *   dropped because assistant turns cannot carry images.
 * - `temperature` clamps to [0, 1] at emission on the
 *   thinking-disabled path. Forced tool choice is incompatible with
 *   extended thinking, so while thinking is enabled `required` and
 *   a named function both downgrade to `{type: 'auto'}`; `auto` and
 *   `none` pass through unchanged.
 * - Wire messages are normalized to the API's user-first rule:
 *   leading assistant messages drop, and a history that
 *   leaves no wire message (system-only) falls back to one user
 *   message carrying the system text.
 * - Replayed `reasoningContent` is dropped, restoring the
 *   historical wire-mapper behavior: the boundary carries no
 *   thinking signature and Anthropic requires one on real thinking
 *   blocks, so unsigned replay would be rejected. (The sibling
 *   adapters replay reasoning on explicit opt-in; Anthropic waits
 *   for a signature-bearing boundary field.)
 * - Prompt caching follows `AnthropicPromptCacheSupport`: markers
 *   (`cache_control: {type: 'ephemeral'}`) go on the last system
 *   block, the last tool definition, and the last block of the
 *   second-to-last wire message (the historical stable-history
 *   tail, approximated over merged wire messages), and only for
 *   model families the historical allowlist supports.
 * - The volatile sidecar is prepended to the last live
 *   (non-tool-result) user message's first text block, mirroring
 *   the sibling adapters.
 *
 * Stream normalization decisions:
 *
 * - `message_start` usage (input/cache tokens, model) merges with
 *   `message_delta` usage into one record (delta wins per key,
 *   mirroring the historical handler). Cached tokens are
 *   `cache_read_input_tokens`, overwritten unclamped after
 *   normalization: Anthropic cache reads are disjoint from
 *   `input_tokens`, so the shared clamp against input would
 *   undercount them. Cache-creation tokens have no normalized
 *   field and are dropped. Reasoning tokens come from
 *   the historical extractor: nested
 *   `completion_tokens_details.reasoning_tokens` wins over a
 *   top-level `reasoning_tokens` (non-standard gateway fields;
 *   standard Anthropic usage leaves it unset).
 * - Content block indexes count every block (thinking, text,
 *   tool_use), so downstream tool-call indexes are ordinals among
 *   tool_use blocks only, mapped on first sight like the Responses
 *   adapter. A tool call's final event emits at its
 *   `content_block_stop`, with a `message_stop` backstop.
 * - Finish reasons follow the ticket mapping (`end_turn`/
 *   `stop_sequence` -> `stop`, `tool_use` -> `tool_use`,
 *   `max_tokens` -> `max_tokens`, else `other`). A stream ending
 *   without `message_stop` is a truncated-stream terminal error,
 *   and an SSE `error` event is a terminal error whose provider
 *   message passes through the attempt redactor.
 */

// --- Messages URL join ---

/**
 * Joins a base URL to the Messages endpoint: trailing slashes are
 * trimmed, a trailing `/v1` segment (case-insensitive, matching the
 * historical `AnthropicSdkBaseUrl.normalize` check) takes
 * `/messages`, and any other base takes `/v1/messages`. The
 * canonical matrix base `https://api.anthropic.com/v1` therefore
 * joins to `https://api.anthropic.com/v1/messages`, a custom
 * `…/v1` base to `…/v1/messages`, and a bare custom origin to
 * `…/v1/messages` (the OpenCode Go Anthropic surface shape).
 */
export function joinAnthropicMessagesUrl(baseUrl: string): string {
    const trimmed = baseUrl.replace(/\/+$/, '');
    return trimmed.toLowerCase().endsWith('/v1')
        ? `${trimmed}/messages`
        : `${trimmed}/v1/messages`;
}

// --- Prompt caching (historical AnthropicPromptCacheSupport) ---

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

/**
 * True when the model family supports ephemeral prompt-cache
 * breakpoints (the historical `ApiProviderModelPolicy` allowlist).
 * An optional `provider/` prefix is stripped before matching.
 */
export function supportsAnthropicPromptCaching(modelId: string): boolean {
    const slash = modelId.indexOf('/');
    const normalized = (slash === -1 ? modelId : modelId.slice(slash + 1)).toLowerCase();
    return ANTHROPIC_PROMPT_CACHE_MODEL_PREFIXES.some((prefix) =>
        normalized.startsWith(prefix),
    );
}

const EPHEMERAL_CACHE_CONTROL = { type: 'ephemeral' } as const;

// --- Thinking budget (historical AnthropicRequestMapper) ---

/** Historical `DEFAULT_MAX_TOKENS` in `AnthropicRequestMapper`. */
export const ANTHROPIC_DEFAULT_MAX_TOKENS = 4096;

const THINKING_BUDGET_MIN = 1024;
const THINKING_BUDGET_BY_EFFORT: Record<string, number> = {
    low: 1024,
    // ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_MEDIUM.
    medium: 1536,
    high: 2048,
    // ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_XHIGH.
    xhigh: 3072,
};

/**
 * The `budget_tokens` for the `thinking` config, or undefined when
 * thinking stays disabled: an explicit positive `reasoningBudget`
 * wins (floored at 1024); otherwise the effort map applies and
 * `none`/absent means no thinking.
 */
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

// --- Anthropic request body ---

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

/** Parses tool-call arguments for a `tool_use` input; invalid or non-object JSON becomes `{}`. */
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

/**
 * The `system` text blocks: `systemPrompt` first, then each
 * system-role message's text. The last block carries the ephemeral
 * cache marker when the model family supports prompt caching.
 */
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
    /** Index of the last live (non-tool-result) user wire message, or -1. */
    lastLiveUserIndex: number;
}

/**
 * Converts the non-system history to merged user/assistant wire
 * messages (system rows become `system` blocks, handled by
 * `buildSystemBlocks`). Leading assistant messages drop so the
 * first wire message is a user message, as the API requires.
 */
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
            // Replayed reasoningContent drops: the boundary carries
            // no thinking signature, and the API requires one.
            if (message.content) {
                blocks.push({ type: 'text', text: message.content });
            }
            if (message.parts !== undefined) {
                for (const part of message.parts) {
                    if (part.type === 'text') {
                        blocks.push({ type: 'text', text: part.text });
                    }
                    // Assistant turns cannot carry image blocks; drop them.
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
                blocks.push(
                    part.type === 'text'
                        ? { type: 'text', text: part.text }
                        : wireImageBlock(part),
                );
            }
        }
        if (blocks.length > 0) {
            lastLiveUserIndex = appendWireMessage({ role: 'user', content: blocks });
        }
    }

    let droppedLeading = 0;
    while (wireMessages.length > 0 && wireMessages[0].role === 'assistant') {
        wireMessages.shift();
        droppedLeading += 1;
    }
    return {
        wireMessages,
        lastLiveUserIndex: lastLiveUserIndex >= 0 ? lastLiveUserIndex - droppedLeading : -1,
    };
}

/**
 * Builds the Anthropic Messages body from internal models only.
 * `systemPrompt` plus system-role messages become `system` text
 * blocks; the volatile sidecar prepends the last live user message,
 * falling back to an appended user message when none exists.
 */
export function buildAnthropicBody(request: ServerTurnRequest): Record<string, unknown> {
    const { sampling } = request;
    const thinkingBudget = resolveAnthropicThinkingBudget(sampling);
    let maxTokens = sampling.maxTokens ?? ANTHROPIC_DEFAULT_MAX_TOKENS;
    if (thinkingBudget !== undefined && maxTokens <= thinkingBudget) {
        maxTokens = thinkingBudget + ANTHROPIC_DEFAULT_MAX_TOKENS;
    }
    const clampedBudget =
        thinkingBudget !== undefined ? Math.min(thinkingBudget, maxTokens - 1) : undefined;
    const useCaching = supportsAnthropicPromptCaching(request.model);
    const systemBlocks = buildSystemBlocks(request, useCaching);
    const { wireMessages, lastLiveUserIndex } = buildWireMessages(request);

    if (useCaching && wireMessages.length >= 2) {
        const stableTail = wireMessages[wireMessages.length - 2];
        const lastBlock = stableTail.content[stableTail.content.length - 1];
        if (lastBlock) {
            lastBlock.cache_control = { ...EPHEMERAL_CACHE_CONTROL };
        }
    }

    const volatile = request.volatileContext?.trim();
    if (volatile) {
        if (lastLiveUserIndex >= 0) {
            const blocks = wireMessages[lastLiveUserIndex].content;
            const firstText = blocks.find((block) => block.type === 'text');
            if (firstText && typeof firstText.text === 'string') {
                firstText.text = `${volatile}\n\n${firstText.text}`;
            } else {
                blocks.unshift({ type: 'text', text: volatile });
            }
        } else {
            wireMessages.push({ role: 'user', content: [{ type: 'text', text: volatile }] });
        }
    }

    if (wireMessages.length === 0) {
        // The API requires a non-empty messages array. A system-only
        // history (or one whose only turns were dropped above) has
        // no wire message left, so fall back to one user message
        // carrying the system text (the volatile sidecar already
        // appended its own user message above when present).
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
        // ENC-58eb1194c: temperature/topP/topK are dropped while
        // thinking is enabled (above); otherwise they pass through.
        if (sampling.temperature !== undefined) {
            body.temperature = Math.min(1, Math.max(0, sampling.temperature));
        }
        if (sampling.topP !== undefined) {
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
    if (request.toolChoice !== undefined) {
        const choice = request.toolChoice;
        // Forced tool choice is incompatible with extended
        // thinking: while thinking is enabled, `required` and a
        // named function both downgrade to auto; auto/none pass
        // through unchanged.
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

// --- Anthropic SSE parsing ---

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

/** Anthropic dialect order: input/output fields win. */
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

/**
 * Historical `AnthropicReasoningTokenExtractor`: nested
 * `completion_tokens_details.reasoning_tokens` wins over a
 * top-level `reasoning_tokens`. Standard Anthropic usage carries
 * neither, so this stays undefined there.
 */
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
    /** Tool-call ordinal among tool_use blocks (tool_use only). */
    ordinal?: number;
    id?: string;
    name?: string;
    arguments: string;
    emittedFinal: boolean;
}

class AnthropicSseParser {
    private readonly lines = new SseLineFeed();
    private readonly blocks = new Map<number, TrackedBlock>();
    /** Content block index -> tool-call ordinal (assigned on first sight). */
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

    /** Raw finish reason for the adapter's done event. */
    get finishReason(): EnclaveFinishReason {
        return normalizeFinishReason(this.stopReasonRaw);
    }

    /**
     * Merges `message_start` and `message_delta` usage into one raw
     * record (delta wins per key, mirroring the historical handler)
     * and normalizes it once. Reasoning tokens keep the historical
     * extractor order (delta first). Cache reads overwrite the
     * normalized value unclamped: Anthropic `cache_read_input_tokens`
     * is disjoint from `input_tokens`, so the shared clamp against
     * input would undercount it. Undefined when neither record
     * carries any count.
     */
    mergedUsage(): ServerTurnUsage | undefined {
        const mergedRaw: Record<string, unknown> = {
            ...this.startUsageRaw,
            ...this.deltaUsageRaw,
        };
        const normalized = normalizeUpstreamUsage(mergedRaw, ANTHROPIC_USAGE_KEYS);
        const reasoning =
            extractAnthropicReasoningTokens(this.deltaUsageRaw) ??
            extractAnthropicReasoningTokens(this.startUsageRaw);
        if (!normalized) {
            return reasoning !== undefined
                ? { inputTokens: 0, outputTokens: 0, reasoningTokens: reasoning }
                : undefined;
        }
        const cacheRead = nonNegativeFiniteNumber(mergedRaw.cache_read_input_tokens);
        const withCache =
            cacheRead !== undefined ? { ...normalized, cachedTokens: cacheRead } : normalized;
        return reasoning !== undefined ? { ...withCache, reasoningTokens: reasoning } : withCache;
    }

    /** Tool finals not yet emitted (message_stop backstop for the adapter). */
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
            arguments: block.arguments,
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
                if (!this.blocks.has(index)) {
                    this.blocks.set(index, { kind, arguments: '', emittedFinal: false });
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
                // signature_delta and other delta kinds carry no downstream event.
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

// --- Anthropic adapter ---

export interface AnthropicAdapterConfig {
    /** Performs the upstream POST and returns the attempt with its redactor. */
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    /** Error code for in-stream error chunks. */
    inStreamErrorCode: GatewayErrorCode;
    /**
     * Prebuilt wire body for this single turn. The gateway resolves
     * the body per turn; tests may pin one.
     */
    preparedBody?: Record<string, unknown>;
}

/**
 * Anthropic adapter (ENC-1502): internal models in, normalized
 * stream events out. A non-2xx upstream response throws
 * `GatewayUpstreamHttpError` carrying the unconsumed response so the
 * handler can apply the frozen JSON error taxonomy; in-stream
 * failures (SSE `error` events, truncated streams) yield a terminal
 * `error` event instead. There is no fallback to another surface
 * here or in the gateway: routing is deterministic per credential,
 * and every upstream status is a single-attempt classified error.
 * Request headers (`x-api-key`, `anthropic-version` 2023-06-01) come
 * from the provider matrix in the gateway's call closure.
 */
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
