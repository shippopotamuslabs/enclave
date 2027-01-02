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
import {
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
} from './chatCompletionsAdapter';

/**
 * Responses wire adapter (ENC-1501): builds the OpenAI Responses
 * request body from internal models and normalizes upstream Responses
 * SSE events back into internal stream events. Same call contract as
 * the ChatCompletions adapter (`{response, redact}` attempts, one
 * `GatewayUpstreamHttpError` class) so the gateway handler picks the
 * adapter by deterministic routing and never falls back between them.
 *
 * Wire decisions, from the pre-ENC-1165 Android implementation
 * (`OpenAiRequestMapper`, `AgentLoopOpenAiResponseMapper`,
 * `ResponsesInputMessageSupport`, `ReasoningMapper`):
 *
 * - `systemPrompt` becomes `instructions`; system-role messages stay
 *   in `input` as system items (the historical mapper collapsed
 *   system messages into `instructions`; the gateway keeps the two
 *   surfaces distinct so routing stays visible in tests).
 * - User/system text parts are `input_text`; assistant text parts are
 *   `output_text` (the only text part type the API accepts for
 *   assistant history; the historical SDK path used a plain-string
 *   easy message for the same reason).
 * - Assistant tool calls replay as `function_call` items after the
 *   assistant message item; tool messages replay as
 *   `function_call_output` items (blank output becomes `{}`).
 * - Replayed `reasoningContent` becomes a synthetic `reasoning` item
 *   with one `summary_text` part, only when the request sets
 *   `includeReasoningContent` (mirrors the ChatCompletions
 *   `reasoning_content` gate). The historical Responses path never
 *   replayed reasoning; the gateway emits it only on explicit opt-in.
 * - `reasoningEffort` becomes `reasoning: {effort, summary:'concise'}`
 *   (historical `ReasoningMapper.toSdkReasoning`); `topK` has no
 *   Responses field and is omitted; `maxTokens` becomes
 *   `max_output_tokens`; tool `strict` is omitted (absent) because
 *   gateway tool schemas are arbitrary user JSON, not guaranteed
 *   strict-compatible.
 * - The volatile sidecar is prepended to the last live user message,
 *   mirroring the ChatCompletions adapter (and the Android
 *   `VolatileTurnContextWireSupport` prepend).
 *
 * Stream normalization decisions:
 *
 * - `response.completed` finishes `stop`, or `tool_use` when any
 *   function call was registered; `response.incomplete` with reason
 *   `max_output_tokens` finishes `max_tokens` (with usage, mirroring
 *   the historical incomplete handler); any other incomplete reason,
 *   `response.failed`, and `response.error` are terminal error
 *   events with a generic redacted message (provider text never
 *   surfaces). A stream that ends without a terminal event is a
 *   truncated-stream error, mirroring the ChatCompletions fix.
 * - Function-call finals emit once: at `response.output_item.done`
 *   when seen, else at the terminal event. The historical
 *   done-event text reconciliation (novel-suffix replay) is dropped;
 *   deltas are canonical, as in the ChatCompletions adapter.
 */

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

// --- Responses request body ---

function wireContentPart(
    part: ServerTurnContentPart,
    role: 'user' | 'assistant' | 'system',
): Record<string, unknown> {
    if (part.type === 'text') {
        return role === 'assistant'
            ? { type: 'output_text', text: part.text }
            : { type: 'input_text', text: part.text };
    }
    if (part.url !== undefined) {
        return { type: 'input_image', image_url: part.url };
    }
    const mimeType = part.mimeType ?? 'image/png';
    const data = part.data ?? '';
    const url = data.startsWith('data:') ? data : `data:${mimeType};base64,${data}`;
    return { type: 'input_image', image_url: url };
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
            parts.push(wireContentPart(part, role));
        }
    }
    return parts;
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

/**
 * Builds the OpenAI Responses body from internal models only.
 * `systemPrompt` becomes `instructions`; the volatile sidecar is
 * prepended to the last live user message, falling back to an
 * appended user item when no user message exists.
 */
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
            if (
                request.sampling.includeReasoningContent === true &&
                message.reasoningContent !== undefined &&
                message.reasoningContent.length > 0
            ) {
                input.push({
                    type: 'reasoning',
                    summary: [{ type: 'summary_text', text: message.reasoningContent }],
                });
            }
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
    };
    if (request.systemPrompt !== undefined && request.systemPrompt.length > 0) {
        body.instructions = request.systemPrompt;
    }
    const { sampling } = request;
    if (sampling.temperature !== undefined) {
        body.temperature = sampling.temperature;
    }
    if (sampling.topP !== undefined) {
        body.top_p = sampling.topP;
    }
    // No `top_k` field exists in the Responses API; `topK` is omitted.
    if (sampling.maxTokens !== undefined) {
        body.max_output_tokens = sampling.maxTokens;
    }
    if (sampling.reasoningEffort !== undefined) {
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
    if (request.toolChoice !== undefined) {
        body.tool_choice =
            typeof request.toolChoice === 'string'
                ? request.toolChoice
                : { type: 'function', name: request.toolChoice.name };
    }
    return body;
}

// --- Session header (ENC-1501) ---

/** Upstream session-affinity header, sent only on the OpenAI Responses route. */
export const RESPONSES_SESSION_HEADER = 'x-opencode-session';

const MAX_THREAD_ID_CHARS = 256;
// Thread ids are opaque upstream session keys (chat ids, UUIDs, opencode
// session ids). Anything outside this charset — whitespace, CR/LF, control
// characters, quotes — can never become a header value: fail closed to no
// header instead of sanitizing, so a crafted value cannot inject headers.
const THREAD_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]*$/;

/**
 * The session header for a Responses turn, or no header when the
 * request carries no usable `threadId`. The gateway calls this only
 * for the `openai` provider in Responses mode (the allowlist); the
 * sanitization itself lives here with the wire translation.
 */
export function buildResponsesSessionHeaders(
    request: Pick<ServerTurnRequest, 'threadId'>,
): Record<string, string> {
    const threadId = request.threadId;
    if (
        threadId === undefined ||
        threadId.length === 0 ||
        threadId.length > MAX_THREAD_ID_CHARS ||
        !THREAD_ID_PATTERN.test(threadId)
    ) {
        return {};
    }
    return { [RESPONSES_SESSION_HEADER]: threadId };
}

// --- Responses SSE parsing ---

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

function normalizeResponsesUsage(
    raw: Record<string, unknown>,
): ServerTurnUsage | undefined {
    const inputTokens =
        nonNegativeFiniteNumber(raw.input_tokens) ?? nonNegativeFiniteNumber(raw.prompt_tokens);
    const outputTokens =
        nonNegativeFiniteNumber(raw.output_tokens) ??
        nonNegativeFiniteNumber(raw.completion_tokens);
    const cachedTokens = cachedTokensFromUsage(raw);
    let reasoningTokens: number | undefined;
    if (isRecord(raw.output_tokens_details)) {
        reasoningTokens = nonNegativeFiniteNumber(raw.output_tokens_details.reasoning_tokens);
    }
    if (reasoningTokens === undefined && isRecord(raw.completion_tokens_details)) {
        reasoningTokens = nonNegativeFiniteNumber(raw.completion_tokens_details.reasoning_tokens);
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
        inputTokens: inputTokens ?? 0,
        outputTokens: outputTokens ?? 0,
        ...(cachedTokens !== undefined ? { cachedTokens } : {}),
        ...(reasoningTokens !== undefined ? { reasoningTokens } : {}),
        ...(cost !== undefined ? { costUsd: cost } : {}),
    };
}

interface TrackedFunctionCall {
    /** Provider `call_id`; the downstream tool-call id. */
    id?: string;
    /** Provider output-item id (`item.id`), not sent downstream. */
    itemId?: string;
    name?: string;
    arguments: string;
    emittedFinal: boolean;
}

type TerminalKind = 'completed' | 'incomplete_max';

class ResponsesSseParser {
    private readonly lines = new SseLineFeed();
    private readonly calls = new Map<number, TrackedFunctionCall>();
    private readonly indexByItemId = new Map<string, number>();
    resolvedModelId: string | undefined;
    usageRaw: Record<string, unknown> | undefined;
    terminal: TerminalKind | undefined;
    finishReason: EnclaveFinishReason | undefined;
    inStreamError = false;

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
        index: number,
        fields: { id?: string; itemId?: string; name?: string; arguments?: string },
    ): TrackedFunctionCall {
        let tracked = this.calls.get(index);
        if (!tracked) {
            tracked = { arguments: '', emittedFinal: false };
            this.calls.set(index, tracked);
        }
        if (fields.id !== undefined) tracked.id = fields.id;
        if (fields.itemId !== undefined) {
            tracked.itemId = fields.itemId;
            this.indexByItemId.set(fields.itemId, index);
        }
        if (fields.name !== undefined) tracked.name = fields.name;
        if (fields.arguments !== undefined) tracked.arguments = fields.arguments;
        return tracked;
    }

    private resolveCallIndex(
        outputIndex: unknown,
        itemId: unknown,
    ): number {
        if (typeof outputIndex === 'number' && Number.isFinite(outputIndex)) {
            return Math.floor(outputIndex);
        }
        if (typeof itemId === 'string' && itemId.length > 0) {
            const known = this.indexByItemId.get(itemId);
            if (known !== undefined) {
                return known;
            }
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
        const outputHasFunctionCall = Array.isArray(response.output)
            && response.output.some(
                (item) => isRecord(item) && item.type === 'function_call',
            );
        this.finishReason = kind === 'incomplete_max'
            ? 'max_tokens'
            : this.calls.size > 0 || outputHasFunctionCall
              ? 'tool_use'
              : 'stop';
        return this.finalizePendingCalls();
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
                const index = this.resolveCallIndex(parsed.output_index, item.id);
                const callId = typeof item.call_id === 'string' && item.call_id.length > 0
                    ? item.call_id
                    : undefined;
                const name = typeof item.name === 'string' && item.name.length > 0
                    ? item.name
                    : undefined;
                const args = typeof item.arguments === 'string' ? item.arguments : undefined;
                const itemId = typeof item.id === 'string' && item.id.length > 0
                    ? item.id
                    : undefined;
                this.registerCall(index, { id: callId, itemId, name, arguments: args });
                return [{
                    type: 'tool_call_delta',
                    index,
                    ...(callId !== undefined ? { id: callId } : {}),
                    ...(name !== undefined ? { name } : {}),
                    ...(args !== undefined && args.length > 0 ? { argumentsDelta: args } : {}),
                }];
            }
            case 'response.function_call_arguments.delta': {
                const index = this.resolveCallIndex(parsed.output_index, parsed.item_id);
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
                const index = this.resolveCallIndex(parsed.output_index, parsed.item_id);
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
                const index = this.resolveCallIndex(parsed.output_index, item.id);
                const callId = typeof item.call_id === 'string' && item.call_id.length > 0
                    ? item.call_id
                    : undefined;
                const name = typeof item.name === 'string' && item.name.length > 0
                    ? item.name
                    : undefined;
                const args = typeof item.arguments === 'string' ? item.arguments : undefined;
                const itemId = typeof item.id === 'string' && item.id.length > 0
                    ? item.id
                    : undefined;
                const tracked = this.registerCall(index, {
                    id: callId,
                    itemId,
                    name,
                    arguments: args,
                });
                if (tracked.emittedFinal || tracked.name === undefined) {
                    return [];
                }
                tracked.emittedFinal = true;
                return [this.finalEvent(index, tracked)];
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
                if (!response || details?.reason !== 'max_output_tokens') {
                    this.inStreamError = true;
                    return [];
                }
                return this.settleTerminal('incomplete_max', response);
            }
            case 'response.failed':
            case 'response.error':
            case 'error':
                // Provider error text never surfaces downstream; the
                // adapter emits the generic message (redacted).
                this.inStreamError = true;
                return [];
            default:
                return [];
        }
    }
}

// --- Responses adapter ---

export interface ResponsesAdapterConfig {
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
 * Responses adapter (ENC-1501): internal models in, normalized
 * stream events out. A non-2xx upstream response throws
 * `GatewayUpstreamHttpError` carrying the unconsumed response so the
 * handler can apply the frozen JSON error taxonomy; in-stream
 * failures yield a terminal `error` event instead. There is no
 * fallback to Chat Completions here or in the gateway: routing is
 * deterministic per credential, and every upstream status is a
 * single-attempt classified error.
 */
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
                message: redact(IN_STREAM_ERROR_MESSAGE),
            });
            if (!response.body) {
                yield emitError();
                return;
            }
            const reader = response.body.getReader();
            const decoder = new TextDecoder();
            // Race each read against the abort signal so a disconnect
            // wakes a blocked upstream read even when the transport
            // ignores the signal (the finally block cancels the reader).
            // Mirrors the ChatCompletions adapter read loop.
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
                    // Reader already settled; cancellation is best-effort.
                }
            }
            if (parser.inStreamError || parser.terminal === undefined) {
                yield emitError();
                return;
            }
            if (parser.usageRaw) {
                const usage = normalizeResponsesUsage(parser.usageRaw);
                if (usage) {
                    yield { type: 'usage', usage };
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
