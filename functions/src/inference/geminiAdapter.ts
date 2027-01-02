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

export function resolveGeminiThinkingBudget(sampling: {
    reasoningEffort?: string;
    reasoningBudget?: number;
}): number | undefined {
    return resolveThinkingBudget(sampling);
}

const MIME_TYPE_BY_EXTENSION: Record<string, string> = {
    png: 'image/png',
    jpg: 'image/jpeg',
    jpeg: 'image/jpeg',
    webp: 'image/webp',
    gif: 'image/gif',
    heic: 'image/heic',
    avif: 'image/avif',
};

function inferMimeTypeFromUrl(url: string): string | undefined {
    const path = url.split(/[?#]/, 1)[0].toLowerCase();
    const dot = path.lastIndexOf('.');
    if (dot === -1) {
        return undefined;
    }
    return MIME_TYPE_BY_EXTENSION[path.slice(dot + 1)];
}

function wireImagePart(part: Extract<ServerTurnContentPart, { type: 'image' }>): Record<string, unknown> {
    if (part.url !== undefined) {
        const mimeType = part.mimeType ?? inferMimeTypeFromUrl(part.url);
        return {
            fileData: {
                ...(mimeType !== undefined ? { mimeType } : {}),
                fileUri: part.url,
            },
        };
    }
    const decoded = decodeImageDataPart(part);
    return { inlineData: { mimeType: decoded.mimeType, data: decoded.data } };
}

function parseToolArgs(argumentsJson: string): Record<string, unknown> {
    return parseJsonObject(argumentsJson) ?? {};
}

function functionResponseBody(content: string): Record<string, unknown> {
    return parseJsonObject(content) ?? { result: content };
}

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
                }
            }
            if (message.toolCalls !== undefined) {
                for (const call of message.toolCalls) {
                    parts.push({
                        functionCall: {
                            name: call.name,
                            args: parseToolArgs(call.arguments),
                            ...(call.id.length > 0 ? { id: call.id } : {}),
                        },
                        ...(call.thoughtSignature !== undefined
                            ? { thoughtSignature: call.thoughtSignature }
                            : {}),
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

    const isFunctionResponseOnly = (content: Record<string, unknown>): boolean => {
        if (content.role !== 'user' || !Array.isArray(content.parts)) {
            return false;
        }
        const parts = content.parts as Record<string, unknown>[];
        return (
            parts.length > 0 &&
            parts.every((part) => isRecord(part) && 'functionResponse' in part)
        );
    };
    while (
        contents.length > 0 &&
        (contents[0].role === 'model' || isFunctionResponseOnly(contents[0]))
    ) {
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
            appendContent('user', [{ text: volatile }]);
        }
    }

    if (contents.length === 0) {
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
        body.tools = [
            {
                functionDeclarations: sorted.map((tool) => ({
                    name: tool.name,
                    ...(tool.description !== undefined ? { description: tool.description } : {}),
                    parametersJsonSchema: tool.parameters,
                })),
            },
        ];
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

export interface GeminiAdapterConfig {
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
    inStreamErrorCode: GatewayErrorCode;
    preparedBody?: Record<string, unknown>;
}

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
