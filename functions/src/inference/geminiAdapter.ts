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
    decodeImageDataPart,
    parseJsonObject,
    plainMessageText,
    resolveThinkingBudget,
    runUpstreamSseAdapter,
} from './adapterShared';
import { isRecord, nonNegativeFiniteNumber } from './byokShared';

/**
 * Gemini wire adapter (ENC-1503): builds the `streamGenerateContent`
 * request body from internal models and normalizes upstream SSE
 * chunks back into internal stream events. Same call contract as the
 * sibling adapters (`{response, redact}` attempts, one
 * `GatewayUpstreamHttpError` class) so the gateway picks the adapter
 * by deterministic routing and never falls back between surfaces.
 *
 * Wire decisions, from the pre-ENC-1165 Android implementation
 * (`GoogleRequestMapper`, `GoogleAgentLoopContentMapper`,
 * `GoogleGenAiSdkClientImpl`, `GoogleSdkSingleTurn`,
 * `ProviderFinishReasonMapper.fromGoogle`):
 *
 * - Tools are one `Tool` entry per definition (the historical SDK
 *   shape), sorted by name like the siblings; `parameters` pass
 *   through verbatim. `toolChoice` maps to `toolConfig` modes
 *   AUTO/NONE/ANY, with a named choice carrying
 *   `allowedFunctionNames`; `toolConfig` ships only alongside tools,
 *   as the historical mapper did.
 * - Contents alternate user/model like the Anthropic wire messages:
 *   consecutive same-role turns merge into one content (parallel
 *   tool results become one user content with several
 *   `functionResponse` parts), leading model contents drop, and an
 *   emptied history falls back to a user turn. Assistant tool calls
 *   replay as `functionCall` parts (name + parsed-object `args`,
 *   invalid/non-object JSON becomes `{}`) with no call id (the
 *   historical `Part.fromFunctionCall` carried none); a captured
 *   `thoughtSignature` replays inside the `functionCall`.
 *   Tool results replay as a user `functionResponse` part named by
 *   lookup of the preceding assistant call for `toolCallId` (the
 *   historical mapper named it by call id outright; the lookup with
 *   call-id fallback keeps orphan results identifiable). The
 *   response body is the parsed JSON object when the content parses
 *   as one, else `{result: content}` (the historical SDK sent the
 *   raw string under `output`; the REST body carries a struct).
 * - Replayed `reasoningContent` becomes a `{thought:true}` part on
 *   model turns only on explicit `includeReasoningContent` (the
 *   sibling-adapter opt-in; the historical agent-loop mapper dropped
 *   reasoning outright). Assistant image parts drop.
 * - Thinking: the historical mapper took an explicit integer budget
 *   only (`> 0` enables `{includeThoughts:true, thinkingBudget}`).
 *   The gateway boundary also carries effort, so an explicit budget
 *   still wins and effort maps through the gateway effort budgets
 *   (see `resolveGeminiThinkingBudget`); `none`/absent omits the
 *   config entirely.
 * - The volatile sidecar prepends the last live user turn's first
 *   text part; a system-only history falls back to a user turn
 *   carrying the system text, mirroring the Anthropic adapter.
 *
 * Stream normalization decisions:
 *
 * - Each chunk's parts emit in order: thought parts become
 *   `thinking_delta`, text parts `text_delta`, and a `functionCall`
 *   part becomes a complete `tool_call` event at once (REST streaming
 *   delivers whole calls; no `tool_call_delta` exists on this wire).
 *   Downstream ids use the part's `id` when present, else
 *   `call_<ordinal>` by encounter order. A part-level (or
 *   functionCall-level) `thoughtSignature` rides the `tool_call`
 *   event for verbatim replay next turn. Both `data:`-prefixed and
 *   bare-JSON SSE lines parse.
 * - Finish reasons follow the historical mapping (`STOP` -> stop,
 *   or `tool_use` when a function call was seen; `MAX_TOKENS` ->
 *   `max_tokens`; anything else, safety/recitation included, ->
 *   `other`). A `promptFeedback.blockReason` or an in-stream `error`
 *   object is a terminal error; a stream ending without any
 *   `finishReason` is a truncated-stream terminal error (the
 *   historical function-call exemption from that guard is dropped:
 *   the shared runner treats finish-reason absence as truncated).
 * - `usageMetadata` from the last chunk carrying it maps once at the
 *   end: `promptTokenCount`/`candidatesTokenCount`/
 *   `cachedContentTokenCount`/`thoughtsTokenCount` to
 *   input/output/cached/reasoning (`totalTokenCount` ignored).
 *   `modelVersion` becomes `resolvedModelId`.
 */

// --- StreamGenerateContent URL join ---

/**
 * Joins a base URL to the streaming endpoint for one model, or
 * undefined when the model id cannot be a safe single path segment:
 * one leading `models/` prefix is stripped, then the remainder must
 * be non-empty and free of `/`, `\`, `..`, `:`, `?`, `#`, whitespace,
 * and control characters (and not a bare `.`). The segment is
 * `encodeURIComponent`-escaped regardless, so the join can never
 * traverse or duplicate the `models/` prefix.
 */
export function joinGeminiUrl(baseUrl: string, model: string): string | undefined {
    const segment = model.startsWith('models/') ? model.slice('models/'.length) : model;
    if (
        segment.length === 0 ||
        segment === '.' ||
        segment.includes('..') ||
        /[\s\u0000-\u001f\u007f\/\\:?#]/.test(segment)
    ) {
        return undefined;
    }
    const trimmed = baseUrl.replace(/\/+$/, '');
    return `${trimmed}/models/${encodeURIComponent(segment)}:streamGenerateContent?alt=sse`;
}

// --- Thinking budget ---

/**
 * The `thinkingBudget` for `generationConfig.thinkingConfig`, or
 * undefined when thinking stays off: an explicit positive
 * `reasoningBudget` wins verbatim (the historical Google rule);
 * otherwise the shared effort map applies and `none`/absent means
 * no thinking config.
 */
export function resolveGeminiThinkingBudget(sampling: {
    reasoningEffort?: string;
    reasoningBudget?: number;
}): number | undefined {
    return resolveThinkingBudget(sampling);
}

// --- Gemini request body ---

function wireImagePart(part: Extract<ServerTurnContentPart, { type: 'image' }>): Record<string, unknown> {
    if (part.url !== undefined) {
        return {
            fileData: {
                ...(part.mimeType !== undefined ? { mimeType: part.mimeType } : {}),
                fileUri: part.url,
            },
        };
    }
    const decoded = decodeImageDataPart(part);
    return { inlineData: { mimeType: decoded.mimeType, data: decoded.data } };
}

/** Parses tool-call arguments for a `functionCall` args struct; invalid or non-object JSON becomes `{}`. */
function parseToolArgs(argumentsJson: string): Record<string, unknown> {
    return parseJsonObject(argumentsJson) ?? {};
}

/** The `functionResponse` struct for one tool result: parsed JSON object content, else `{result}`. */
function functionResponseBody(content: string): Record<string, unknown> {
    return parseJsonObject(content) ?? { result: content };
}

/**
 * Builds the Gemini `streamGenerateContent` body from internal
 * models only. `systemPrompt` plus system-role messages join into
 * one `systemInstruction` text part (the historical join); the
 * volatile sidecar prepends the last live user turn.
 */
export function buildGeminiBody(request: ServerTurnRequest): Record<string, unknown> {
    const systemTexts: string[] = [];
    if (request.systemPrompt !== undefined && request.systemPrompt.trim().length > 0) {
        systemTexts.push(request.systemPrompt.trim());
    }
    for (const message of request.messages) {
        if (message.role !== 'system') {
            continue;
        }
        const text = plainMessageText(message).trim();
        if (text.length > 0) {
            systemTexts.push(text);
        }
    }

    const contents: Record<string, unknown>[] = [];
    const toolNameById = new Map<string, string>();
    let lastLiveUserContent: Record<string, unknown> | undefined;
    // generateContent requires strictly alternating roles starting
    // with user: consecutive same-role turns merge into one content
    // (parallel tool results land as several parts of one user
    // content), and leading model contents drop below.
    const appendContent = (
        role: 'user' | 'model',
        parts: Record<string, unknown>[],
    ): Record<string, unknown> => {
        const last = contents[contents.length - 1];
        if (last && last.role === role) {
            (last.parts as Record<string, unknown>[]).push(...parts);
            return last;
        }
        const content: Record<string, unknown> = { role, parts };
        contents.push(content);
        return content;
    };

    for (const message of request.messages) {
        if (message.role === 'system') {
            continue;
        }
        if (message.role === 'tool') {
            const toolCallId = message.toolCallId ?? '';
            const name = toolNameById.get(toolCallId) ?? (toolCallId.length > 0 ? toolCallId : 'unknown');
            appendContent('user', [
                {
                    functionResponse: {
                        name,
                        response: functionResponseBody(plainMessageText(message)),
                    },
                },
            ]);
            continue;
        }
        if (message.role === 'assistant') {
            if (message.toolCalls !== undefined) {
                for (const call of message.toolCalls) {
                    toolNameById.set(call.id, call.name);
                }
            }
            const parts: Record<string, unknown>[] = [];
            if (
                request.sampling.includeReasoningContent === true &&
                message.reasoningContent !== undefined &&
                message.reasoningContent.length > 0
            ) {
                parts.push({ thought: true, text: message.reasoningContent });
            }
            if (message.content) {
                parts.push({ text: message.content });
            }
            if (message.parts !== undefined) {
                for (const part of message.parts) {
                    if (part.type === 'text') {
                        parts.push({ text: part.text });
                    }
                    // Assistant turns cannot carry media parts; drop them.
                }
            }
            if (message.toolCalls !== undefined) {
                for (const call of message.toolCalls) {
                    parts.push({
                        functionCall: {
                            name: call.name,
                            args: parseToolArgs(call.arguments),
                            ...(call.thoughtSignature !== undefined
                                ? { thoughtSignature: call.thoughtSignature }
                                : {}),
                        },
                    });
                }
            }
            if (parts.length > 0) {
                appendContent('model', parts);
            }
            continue;
        }
        const parts: Record<string, unknown>[] = [];
        if (message.content) {
            parts.push({ text: message.content });
        }
        if (message.parts !== undefined) {
            for (const part of message.parts) {
                parts.push(part.type === 'text' ? { text: part.text } : wireImagePart(part));
            }
        }
        if (parts.length > 0) {
            lastLiveUserContent = appendContent('user', parts);
        }
    }

    while (contents.length > 0 && contents[0].role === 'model') {
        contents.shift();
    }

    const volatile = request.volatileContext?.trim();
    if (volatile) {
        if (lastLiveUserContent) {
            const parts = lastLiveUserContent.parts as Record<string, unknown>[];
            const textPartIndex = parts.findIndex((part) => typeof part.text === 'string');
            if (textPartIndex >= 0) {
                const part = parts[textPartIndex];
                part.text = `${volatile}\n\n${part.text as string}`;
            } else {
                parts.unshift({ text: volatile });
            }
        } else {
            contents.push({ role: 'user', parts: [{ text: volatile }] });
        }
    }

    if (contents.length === 0) {
        // generateContent requires a non-empty contents array
        // starting with a user turn; a system-only (or
        // leading-assistant-only) history falls back to one user
        // turn carrying the system text (mirroring the Anthropic
        // adapter).
        contents.push({
            role: 'user',
            parts: [{ text: systemTexts.join('\n\n') || 'Continue.' }],
        });
    }

    const body: Record<string, unknown> = { contents };
    if (systemTexts.length > 0) {
        body.systemInstruction = { parts: [{ text: systemTexts.join('\n\n') }] };
    }

    const { sampling } = request;
    const generationConfig: Record<string, unknown> = {};
    if (sampling.temperature !== undefined) {
        generationConfig.temperature = sampling.temperature;
    }
    if (sampling.topP !== undefined) {
        generationConfig.topP = sampling.topP;
    }
    if (sampling.topK !== undefined) {
        generationConfig.topK = sampling.topK;
    }
    if (sampling.maxTokens !== undefined) {
        generationConfig.maxOutputTokens = sampling.maxTokens;
    }
    const thinkingBudget = resolveGeminiThinkingBudget(sampling);
    if (thinkingBudget !== undefined) {
        generationConfig.thinkingConfig = {
            includeThoughts: true,
            thinkingBudget,
        };
    }
    if (Object.keys(generationConfig).length > 0) {
        body.generationConfig = generationConfig;
    }

    if (request.tools.length > 0) {
        const sorted = [...request.tools].sort((a, b) => a.name.localeCompare(b.name));
        body.tools = sorted.map((tool) => ({
            functionDeclarations: [
                {
                    name: tool.name,
                    ...(tool.description !== undefined ? { description: tool.description } : {}),
                    parameters: tool.parameters,
                },
            ],
        }));
        if (request.toolChoice !== undefined) {
            const choice = request.toolChoice;
            const functionCallingConfig: Record<string, unknown> =
                typeof choice === 'string'
                    ? {
                          mode:
                              choice === 'auto'
                                  ? 'AUTO'
                                  : choice === 'none'
                                    ? 'NONE'
                                    : 'ANY',
                      }
                    : { mode: 'ANY', allowedFunctionNames: [choice.name] };
            body.toolConfig = { functionCallingConfig };
        }
    }
    return body;
}

// --- Gemini SSE parsing ---

const IN_STREAM_ERROR_MESSAGE = 'Upstream provider error.';

function normalizeFinishReason(
    raw: string | undefined,
    sawFunctionCall: boolean,
): EnclaveFinishReason {
    switch (raw) {
        case 'STOP':
            return sawFunctionCall ? 'tool_use' : 'stop';
        case 'MAX_TOKENS':
            return 'max_tokens';
        default:
            return 'other';
    }
}

class GeminiSseParser {
    private readonly lines = new SseLineFeed();
    private toolCallCount = 0;
    finishReasonRaw: string | undefined;
    resolvedModelId: string | undefined;
    usageRaw: Record<string, unknown> | undefined;
    inStreamError: { message: string } | undefined;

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

    get sawFunctionCall(): boolean {
        return this.toolCallCount > 0;
    }

    /** Maps the last `usageMetadata` seen; undefined when it carried no count. */
    usage(): ServerTurnUsage | undefined {
        const raw = this.usageRaw;
        if (!raw) {
            return undefined;
        }
        const inputTokens = nonNegativeFiniteNumber(raw.promptTokenCount);
        const outputTokens = nonNegativeFiniteNumber(raw.candidatesTokenCount);
        const cachedTokens = nonNegativeFiniteNumber(raw.cachedContentTokenCount);
        const reasoningTokens = nonNegativeFiniteNumber(raw.thoughtsTokenCount);
        if (
            inputTokens === undefined &&
            outputTokens === undefined &&
            cachedTokens === undefined &&
            reasoningTokens === undefined
        ) {
            return undefined;
        }
        return {
            inputTokens: inputTokens ?? 0,
            outputTokens: outputTokens ?? 0,
            ...(cachedTokens !== undefined ? { cachedTokens } : {}),
            ...(reasoningTokens !== undefined ? { reasoningTokens } : {}),
        };
    }

    private nonEmptyString(value: unknown): string | undefined {
        return typeof value === 'string' && value.length > 0 ? value : undefined;
    }

    private processLine(line: string): ServerTurnStreamEvent[] {
        if (this.inStreamError) {
            return [];
        }
        const trimmed = line.trim();
        const payload = trimmed.startsWith('data:')
            ? trimmed.slice('data:'.length).trim()
            : trimmed.startsWith('{')
              ? trimmed
              : '';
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
        const modelVersion = this.nonEmptyString(parsed.modelVersion);
        if (modelVersion !== undefined) {
            this.resolvedModelId = modelVersion;
        }
        if (isRecord(parsed.usageMetadata)) {
            this.usageRaw = parsed.usageMetadata;
        }
        const promptFeedback = isRecord(parsed.promptFeedback) ? parsed.promptFeedback : undefined;
        const blockReason = promptFeedback
            ? this.nonEmptyString(promptFeedback.blockReason)
            : undefined;
        if (blockReason !== undefined) {
            this.inStreamError = { message: `Prompt blocked (${blockReason}).` };
            return [];
        }
        if (parsed.error !== undefined && parsed.error !== null) {
            let message = IN_STREAM_ERROR_MESSAGE;
            if (isRecord(parsed.error)) {
                message = this.nonEmptyString(parsed.error.message) ?? message;
            } else if (typeof parsed.error === 'string') {
                message = this.nonEmptyString(parsed.error) ?? message;
            }
            this.inStreamError = { message };
            return [];
        }
        const candidates = Array.isArray(parsed.candidates) ? parsed.candidates : undefined;
        const candidate = candidates?.find((entry) => isRecord(entry)) as
            | Record<string, unknown>
            | undefined;
        if (!candidate) {
            return [];
        }
        const finishReason = this.nonEmptyString(candidate.finishReason);
        if (finishReason !== undefined) {
            this.finishReasonRaw = finishReason;
        }
        const events: ServerTurnStreamEvent[] = [];
        const content = isRecord(candidate.content) ? candidate.content : undefined;
        const parts = content && Array.isArray(content.parts) ? content.parts : undefined;
        if (!parts) {
            return events;
        }
        for (const part of parts) {
            if (!isRecord(part)) {
                continue;
            }
            const functionCall = isRecord(part.functionCall) ? part.functionCall : undefined;
            if (functionCall) {
                const name = this.nonEmptyString(functionCall.name);
                if (name === undefined) {
                    continue;
                }
                const ordinal = this.toolCallCount;
                this.toolCallCount += 1;
                const args = isRecord(functionCall.args) ? functionCall.args : {};
                const thoughtSignature =
                    this.nonEmptyString(part.thoughtSignature) ??
                    this.nonEmptyString(functionCall.thoughtSignature);
                events.push({
                    type: 'tool_call',
                    id: this.nonEmptyString(functionCall.id) ?? `call_${ordinal}`,
                    name,
                    arguments: JSON.stringify(args),
                    ...(thoughtSignature !== undefined ? { thoughtSignature } : {}),
                });
                continue;
            }
            const text = this.nonEmptyString(part.text);
            if (text === undefined) {
                continue;
            }
            events.push(
                part.thought === true
                    ? { type: 'thinking_delta', text }
                    : { type: 'text_delta', text },
            );
        }
        return events;
    }
}

// --- Gemini adapter ---

export interface GeminiAdapterConfig {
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
 * Gemini adapter (ENC-1503): internal models in, normalized stream
 * events out. A non-2xx upstream response throws
 * `GatewayUpstreamHttpError` carrying the unconsumed response so the
 * handler can apply the frozen JSON error taxonomy; in-stream
 * failures (`error` chunks, prompt blocks, truncated streams) yield
 * a terminal `error` event instead. There is no fallback to another
 * surface here or in the gateway: routing is deterministic per
 * credential, and every upstream status is a single-attempt
 * classified error. Request auth (`x-goog-api-key`) comes from the
 * provider matrix in the gateway's call closure.
 */
export function createGeminiAdapter(config: GeminiAdapterConfig): GatewayProviderAdapter {
    return {
        id: 'gemini',
        async *streamTurn(
            request: ServerTurnRequest,
            signal?: AbortSignal,
        ): AsyncIterable<ServerTurnStreamEvent> {
            const body = config.preparedBody ?? buildGeminiBody(request);
            yield* runUpstreamSseAdapter(
                {
                    body,
                    callUpstream: config.callUpstream,
                    inStreamErrorCode: config.inStreamErrorCode,
                    createParser: () => new GeminiSseParser(),
                    feed: (parser, text) => parser.feed(text),
                    flush: (parser) => parser.flush(),
                    errored: (parser) => parser.inStreamError !== undefined,
                    isTerminal: (parser) => parser.finishReasonRaw !== undefined,
                    errorMessage: (parser) =>
                        parser.inStreamError?.message ?? IN_STREAM_ERROR_MESSAGE,
                    finalize: () => [],
                    usage: (parser) => parser.usage(),
                    finishReason: (parser) =>
                        normalizeFinishReason(parser.finishReasonRaw, parser.sawFunctionCall),
                    resolvedModelId: (parser) => parser.resolvedModelId,
                },
                signal,
            );
        },
    };
}
