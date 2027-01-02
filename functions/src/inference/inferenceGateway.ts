import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled, ENTITLEMENT_REQUIRED_MESSAGE } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    rawBodyFromRequest,
    rejectGateRejection,
    runHttpProxyGate,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { openByokApiKey, KmsEnvelopeClient } from './byokKms';
import {
    byokAuthHeader,
    BYOK_PROVIDER_MATRIX,
    ByokProviderId,
    supportsCustomBaseUrl,
} from './byokProviderMatrix';
import { getDefaultByokKms, getDefaultByokStore, nonNegativeFiniteNumber } from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import {
    fetchPinnedHttps,
    resolveCustomBaseUrl as resolveCustomBaseUrlDefault,
    ResolvedCustomBaseUrl,
} from './customBaseUrl';
import {
    classifyByokUpstreamErrorCode,
    classifyProvidedUpstreamErrorCode,
    callUpstreamWithRetry,
    cachedTokensFromUsage,
    redactUpstreamText,
    respondWithUpstreamError,
    settleMicroUsd,
} from './inferenceProxy';
import {
    EnclaveFinishReason,
    GatewayErrorCode,
    GatewayProviderAdapter,
    parseEnclaveTurnRequest,
    ServerTurnContentPart,
    ServerTurnMessage,
    ServerTurnRequest,
    ServerTurnStreamEvent,
    ServerTurnUsage,
    EnclaveTurnUsage,
    serializeEnclaveTurnStreamEvent,
    toEnclaveTurnStreamEvent,
    toServerTurnRequest,
} from './gatewayBoundary';
import {
    INFERENCE_PROXY_SERVICE_ACCOUNT,
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
    sendError,
} from './inferenceProxyContract';
import { handleEnsureInferenceKey } from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
} from './keyProvisioningRuntime';
import { getDefaultProvidedLiveModelResolver, ProvidedLiveModelResolver } from './providedLiveCatalog';
import { CatalogModel } from './providedRoster';
import { estimateTokensRequestMicroUsd } from './reserveEstimator';
import { getDefaultUpstreamKeyResolver, UpstreamKeyResolver } from './upstreamKeyResolver';
import { getDefaultUsageMeter, UsageMeter } from './usageMeter';
import { usdToMicro } from './usageLedger';
import { defaultOnUsage } from './usageLogging';

/**
 * ENC-1500: versioned `inferenceGateway` HTTP function. One POST surface
 * for both key sources, dispatched by the boundary `credentialId`:
 *
 * - Provided (no `credentialId`): model admission, pricing, and the
 *   `data_collection` decision come from the live OpenRouter catalog
 *   (ENC-1306); the turn reserves first, streams through the per-user
 *   OpenRouter key (lazy provisioning plus one forced-refresh retry on
 *   401/403, mirroring `inferenceProxy`), then settles exactly once from
 *   the streamed usage or releases the hold on pre-generation failure.
 * - BYOK (`credentialId` present): the vaulted credential is unwrapped
 *   in-process and the turn streams to the provider's
 *   `POST /chat/completions` surface. Only the chat-completions family
 *   (`openai`, `openrouter`, `xai`, `zai`, `deepseek`) is served in this
 *   ticket; deterministic OpenAI mode routing is ENC-1501. BYOK turns
 *   never reserve, settle, release, or fire usage.
 *
 * Both branches share the proxy gate (revocation-checked ID token,
 * entitlement, one rate-limit bucket) before any parsing, lookup, or
 * decrypt, and both always speak SSE downstream: the upstream call is
 * always streaming, so `stream: false` collects the same normalized
 * events over the same SSE wire instead of a buffered JSON body.
 * Upstream HTTP failures before the stream starts keep the frozen
 * proxy error taxonomy as JSON; failures after the first byte surface
 * as a terminal `error` stream event.
 */

export const GATEWAY_SERVICE_ACCOUNT = INFERENCE_PROXY_SERVICE_ACCOUNT;

/** BYOK providers served by the ChatCompletions adapter in ENC-1500. */
export const CHAT_COMPLETIONS_BYOK_PROVIDERS = [
    'openai',
    'openrouter',
    'xai',
    'zai',
    'deepseek',
] as const;
export type ChatCompletionsByokProviderId = (typeof CHAT_COMPLETIONS_BYOK_PROVIDERS)[number];

export function isChatCompletionsByokProvider(
    provider: string,
): provider is ChatCompletionsByokProviderId {
    return (CHAT_COMPLETIONS_BYOK_PROVIDERS as readonly string[]).includes(provider);
}

/**
 * Injectable seams, mirroring `InferenceProxyDeps`. Tests supply fakes
 * for every field; production wiring is `defaultInferenceGatewayDeps`.
 */
export interface InferenceGatewayDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    upstreamKey: UpstreamKeyResolver;
    ensureInferenceKey?: (uid: string) => Promise<void>;
    upstreamFetch: typeof fetch;
    onUsage: (event: InferenceUsageEvent) => void | Promise<void>;
    usageMeter: UsageMeter;
    nowMs: () => number;
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
    providedLiveCatalog?: ProvidedLiveModelResolver;
    /** Pinned HTTPS fetch for custom-base-URL egress (SSRF-safe). */
    pinnedFetch?: (
        url: string,
        init: RequestInit,
        addresses: readonly string[],
    ) => Promise<Response>;
    /** Full custom-base-URL egress check; undefined means rejected. */
    resolveCustomBaseUrl?: (value: unknown) => Promise<ResolvedCustomBaseUrl | undefined>;
}

/** Thrown by the adapter when upstream answers non-2xx before streaming. */
export class GatewayUpstreamHttpError extends Error {
    readonly response: Response;

    constructor(response: Response) {
        super(`Gateway upstream HTTP ${response.status}.`);
        this.name = 'GatewayUpstreamHttpError';
        this.response = response;
    }
}

/** Thrown by the Provided call closure when no per-user key is available. */
export class GatewayKeyNotProvisionedError extends Error {
    constructor() {
        super('Inference key not provisioned.');
        this.name = 'GatewayKeyNotProvisionedError';
    }
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseJsonUnknown(req: InferenceProxyRequestLike): unknown {
    const raw = rawBodyFromRequest(req);
    if (raw.byteLength === 0) {
        return undefined;
    }
    try {
        return JSON.parse(raw.toString('utf8')) as unknown;
    } catch {
        return undefined;
    }
}

/** Raw OpenAI-shaped usage record rebuilt from the normalized event. */
function rawUsageFromEnclaveUsage(
    usage: EnclaveTurnUsage | undefined,
): Record<string, unknown> | undefined {
    if (!usage) {
        return undefined;
    }
    const raw: Record<string, unknown> = {
        prompt_tokens: usage.inputTokens,
        completion_tokens: usage.outputTokens,
    };
    if (usage.cachedTokens !== undefined) {
        raw.prompt_tokens_details = { cached_tokens: usage.cachedTokens };
    }
    if (usage.reasoningTokens !== undefined) {
        raw.completion_tokens_details = { reasoning_tokens: usage.reasoningTokens };
    }
    if (usage.costUsd !== undefined) {
        raw.cost = usage.costUsd;
    }
    return raw;
}

/**
 * Estimator-facing messages: content parts move into `content` so the
 * rough char-based reserve estimate counts image payloads too.
 */
function estimatorMessages(messages: ServerTurnMessage[]): Record<string, unknown>[] {
    return messages.map((message) => {
        const parts = message.parts ?? [];
        const content: unknown =
            parts.length > 0
                ? [
                      ...(message.content
                          ? [{ type: 'text', text: message.content }]
                          : []),
                      ...parts,
                  ]
                : message.content;
        return { role: message.role, content };
    });
}

// --- ChatCompletions request body ---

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

/**
 * Builds the OpenAI ChatCompletions body from internal models only.
 * `systemPrompt` becomes the first system message; the volatile
 * sidecar is prepended to the last live user message (mirroring the
 * Android `VolatileTurnContextWireSupport` prepend), falling back to
 * an appended user message when no user message exists.
 */
export function buildChatCompletionsBody(request: ServerTurnRequest): Record<string, unknown> {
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
    if (sampling.topK !== undefined) {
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
    if (request.toolChoice !== undefined) {
        body.tool_choice =
            typeof request.toolChoice === 'string'
                ? request.toolChoice
                : { type: 'function', function: { name: request.toolChoice.name } };
    }
    const routing = request.openRouterRouting;
    if (routing !== undefined) {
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

// --- ChatCompletions SSE parsing ---

export interface ChatCompletionsAdapterConfig {
    /** Performs the upstream POST; throws `GatewayUpstreamHttpError` mapping is caller's. */
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<Response>;
    /** Error code for in-stream error chunks. */
    inStreamErrorCode: GatewayErrorCode;
    /** Redacts secrets from in-stream error messages. */
    redact?: (text: string) => string;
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

function normalizeUsage(raw: Record<string, unknown>): ServerTurnUsage | undefined {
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
    const usage: ServerTurnUsage = {
        inputTokens: inputTokens ?? 0,
        outputTokens: outputTokens ?? 0,
        ...(cachedTokens !== undefined ? { cachedTokens } : {}),
        ...(reasoningTokens !== undefined ? { reasoningTokens } : {}),
        ...(cost !== undefined ? { costUsd: cost } : {}),
    };
    return usage;
}

interface TrackedToolCall {
    id?: string;
    name?: string;
    arguments: string;
}

/**
 * Index resolution mirrors the Android `ProvidedSseParser`: an explicit
 * index wins; an index-less delta carrying a new id/name reserves the
 * next index; any other index-less delta continues the most recently
 * touched call (or index 0 for the first call).
 */
function resolveToolCallIndex(
    explicitIndex: number | undefined,
    incomingId: string | undefined,
    incomingName: string | undefined,
    calls: Map<number, TrackedToolCall>,
    lastIndex: number | undefined,
): number {
    if (explicitIndex !== undefined) {
        return explicitIndex;
    }
    if (calls.size === 0) {
        return 0;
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
    private buffer = '';
    private readonly calls = new Map<number, TrackedToolCall>();
    private lastToolCallIndex: number | undefined;
    finishReasonRaw: string | undefined;
    resolvedModelId: string | undefined;
    usageRaw: Record<string, unknown> | undefined;
    inStreamError: { message: string } | undefined;
    sawDoneMarker = false;

    feed(text: string): ServerTurnStreamEvent[] {
        this.buffer += text;
        const events: ServerTurnStreamEvent[] = [];
        let newline = this.buffer.indexOf('\n');
        while (newline >= 0) {
            events.push(...this.processLine(this.buffer.slice(0, newline)));
            this.buffer = this.buffer.slice(newline + 1);
            newline = this.buffer.indexOf('\n');
            if (this.inStreamError) break;
        }
        return events;
    }

    flush(): ServerTurnStreamEvent[] {
        if (this.buffer.length === 0) {
            return [];
        }
        const line = this.buffer;
        this.buffer = '';
        return this.processLine(line);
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
        if (isRecord(parsed.usage)) {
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
        if (typeof choice.finish_reason === 'string') {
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

/**
 * ChatCompletions adapter (ENC-1500): internal models in, normalized
 * stream events out. A non-2xx upstream response throws
 * `GatewayUpstreamHttpError` carrying the unconsumed response so the
 * handler can apply the frozen JSON error taxonomy; in-stream error
 * chunks yield a terminal `error` event instead.
 */
export function createChatCompletionsAdapter(
    config: ChatCompletionsAdapterConfig,
): GatewayProviderAdapter {
    return {
        id: 'chat-completions',
        async *streamTurn(
            request: ServerTurnRequest,
            signal?: AbortSignal,
        ): AsyncIterable<ServerTurnStreamEvent> {
            const body = buildChatCompletionsBody(request);
            const response = await config.callUpstream(JSON.stringify(body), signal);
            if (response.status < 200 || response.status >= 300) {
                throw new GatewayUpstreamHttpError(response);
            }
            const parser = new ChatCompletionsSseParser();
            const emitError = (): ServerTurnStreamEvent => ({
                type: 'error',
                code: config.inStreamErrorCode,
                message: config.redact
                    ? config.redact(parser.inStreamError?.message ?? IN_STREAM_ERROR_MESSAGE)
                    : (parser.inStreamError?.message ?? IN_STREAM_ERROR_MESSAGE),
            });
            if (!response.body) {
                yield {
                    type: 'done',
                    finishReason: normalizeFinishReason(undefined),
                    ...(parser.resolvedModelId !== undefined
                        ? { resolvedModelId: parser.resolvedModelId }
                        : {}),
                };
                return;
            }
            const reader = response.body.getReader();
            const decoder = new TextDecoder();
            // Race each read against the abort signal so a disconnect
            // wakes a blocked upstream read even when the transport
            // ignores the signal (the finally block cancels the reader).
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
                for (const event of parser.flush()) {
                    yield event;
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
            if (parser.inStreamError) {
                yield emitError();
                return;
            }
            for (const call of parser.completedToolCalls()) {
                yield call;
            }
            if (parser.usageRaw) {
                const usage = normalizeUsage(parser.usageRaw);
                if (usage) {
                    yield { type: 'usage', usage };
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

// --- HTTP handler ---

interface GatewayBranchState {
    branch: 'provided' | 'byok';
    provider?: ChatCompletionsByokProviderId;
    catalogModel?: CatalogModel;
    originalModel: string;
    serverRequest: ServerTurnRequest;
    callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<Response>;
    redact: (text: string) => string;
    inStreamErrorCode: GatewayErrorCode;
}

/**
 * Pure gateway handler: method gate, shared proxy gate, boundary
 * validation (before any catalog or vault lookup), then the Provided
 * reserve/stream/settle flow or the unmetered BYOK vault flow.
 */
export async function handleInferenceGatewayRequest(
    req: InferenceProxyRequestLike,
    res: InferenceProxyResponseLike,
    deps: InferenceGatewayDeps,
): Promise<void> {
    const startedAt = deps.nowMs();
    let uid = '';
    let usageFired = false;
    let clientDisconnected = false;
    let streamCompleted = false;
    let reservation: { reservationId: string; periodKey: string } | undefined;
    let reservationReleased = false;
    let catalogModel: CatalogModel | undefined;
    let providedModel = '';
    const controller = new AbortController();

    const releaseReservation = async (reason: string): Promise<void> => {
        if (!reservation || usageFired || reservationReleased) {
            return;
        }
        reservationReleased = true;
        try {
            await deps.usageMeter.releaseUsage({
                uid,
                periodKey: reservation.periodKey,
                reservationId: reservation.reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('inference gateway: usage release failed', {
                uid,
                reservationId: reservation.reservationId,
                reason,
            });
        }
    };

    const fireUsage = async (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ): Promise<void> => {
        if (usageFired || !reservation) {
            return;
        }
        usageFired = true;
        try {
            await deps.onUsage({
                uid,
                model: providedModel,
                usage,
                latencyMs: Math.max(0, deps.nowMs() - startedAt),
                outcome,
            });
        } catch {
            logger.warn('inference gateway: usage recorder failed', { uid });
        }
        try {
            const cost = usage?.cost;
            let actualMicroUsd =
                typeof cost === 'number' && Number.isFinite(cost)
                    ? usdToMicro(Math.max(0, cost))
                    : undefined;
            actualMicroUsd = settleMicroUsd(catalogModel, 'live', usage, actualMicroUsd);
            const tokens: {
                inputTokens?: number;
                outputTokens?: number;
                reasoningTokens?: number;
            } = {};
            if (usage) {
                if (typeof usage.prompt_tokens === 'number') tokens.inputTokens = usage.prompt_tokens;
                if (typeof usage.completion_tokens === 'number') tokens.outputTokens = usage.completion_tokens;
                const details = usage.completion_tokens_details;
                if (isRecord(details) && typeof details.reasoning_tokens === 'number') {
                    tokens.reasoningTokens = details.reasoning_tokens;
                }
            }
            await deps.usageMeter.settleUsage({
                uid,
                periodKey: reservation.periodKey,
                reservationId: reservation.reservationId,
                actualMicroUsd,
                tokens,
                outcome,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.error('inference gateway: usage settle failed; reaper will convert orphaned hold', {
                uid,
                reservationId: reservation.reservationId,
            });
        }
    };

    const onDisconnect = (): void => {
        clientDisconnected = true;
        if (!streamCompleted) {
            controller.abort();
        }
    };
    res.on('close', onDisconnect);
    res.on('error', onDisconnect);

    try {
        if (req.method !== 'POST') {
            sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
            return;
        }

        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: {
                assertAndRecord: (gateUid, nowMs) =>
                    deps.rateLimiter.assertAndRecord(gateUid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
            },
            nowMs: deps.nowMs,
        });
        const parsedUnknown = parseJsonUnknown(req);
        const byokEnvelope =
            isRecord(parsedUnknown) && parsedUnknown.credentialId !== undefined;
        if (!gate.ok) {
            rejectGateRejection(
                res,
                gate,
                {
                    unauthenticated: byokEnvelope
                        ? 'User must be logged in to use BYOK proxy.'
                        : 'User must be logged in to use inference.',
                    'permission-denied': ENTITLEMENT_REQUIRED_MESSAGE,
                    'resource-exhausted': byokEnvelope
                        ? 'BYOK proxy rate limit exceeded. Please try again later.'
                        : 'Inference rate limit exceeded. Please try again later.',
                },
                { log: (fields) => logger.warn('inference gateway: gate rejected', fields) },
            );
            return;
        }
        uid = gate.uid;

        const parsed = parseEnclaveTurnRequest(parsedUnknown);
        if (!parsed.ok) {
            sendError(res, 400, 'invalid_request', parsed.message);
            return;
        }
        const serverRequest = toServerTurnRequest(parsed.request);
        providedModel = parsed.request.model;

        const branchState = serverRequest.credentialId !== undefined
            ? await resolveByokBranch({ uid, res, serverRequest, deps, signal: controller.signal, isDisconnected: () => clientDisconnected })
            : await resolveProvidedBranch({ uid, res, serverRequest, deps, controller });
        if (!branchState.ok) {
            return;
        }
        const branch = branchState.state;
        if (branch.branch === 'provided') {
            catalogModel = branch.catalogModel;
            const estimatedMicroUsd = estimateTokensRequestMicroUsd({
                model: branch.catalogModel as CatalogModel,
                messages: estimatorMessages(branch.serverRequest.messages),
                maxTokens: branch.serverRequest.sampling.maxTokens,
                reasoningMaxTokens: branch.serverRequest.sampling.reasoningBudget,
                tools: branch.serverRequest.tools.length > 0
                    ? buildChatCompletionsBody(branch.serverRequest).tools
                    : undefined,
                toolChoice: branch.serverRequest.toolChoice,
            });
            let reserveResult;
            try {
                reserveResult = await deps.usageMeter.reserveTokens({
                    uid,
                    model: providedModel,
                    estimatedMicroUsd,
                    nowMs: deps.nowMs(),
                });
            } catch {
                logger.warn('inference gateway: usage reserve failed', { uid });
                sendError(res, 500, 'internal', 'Internal error.');
                return;
            }
            if (!reserveResult.ok) {
                sendError(res, 402, 'allowance_exceeded', 'Monthly inference allowance exhausted.');
                return;
            }
            reservation = {
                reservationId: reserveResult.reservationId,
                periodKey: reserveResult.periodKey,
            };
        }

        await streamBranchTurn({
            branch,
            uid,
            res,
            signal: controller.signal,
            isDisconnected: () => clientDisconnected,
            markCompleted: () => { streamCompleted = true; },
            fireUsage,
            releaseReservation,
        });
    } catch (error) {
        await releaseReservation('unexpected_error');
        if (clientDisconnected || controller.signal.aborted || res.headersSent) {
            return;
        }
        logger.warn('inference gateway: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

type BranchResolution =
    | { ok: true; state: GatewayBranchState }
    | { ok: false };

async function resolveProvidedBranch(params: {
    uid: string;
    res: InferenceProxyResponseLike;
    serverRequest: ServerTurnRequest;
    deps: InferenceGatewayDeps;
    controller: AbortController;
}): Promise<BranchResolution> {
    const { deps, res } = params;
    if (!deps.providedLiveCatalog) {
        sendError(res, 502, 'provided_upstream_error', 'Upstream provider error.');
        return { ok: false };
    }
    const live = await deps.providedLiveCatalog.resolveLiveCatalogModel(
        params.uid,
        params.serverRequest.model,
    );
    if (live.kind === 'unavailable') {
        sendError(res, 502, 'provided_upstream_error', 'Upstream provider error.');
        return { ok: false };
    }
    if (live.kind === 'not_found' || live.kind === 'disabled') {
        sendError(res, 400, 'provided_model_not_found', 'Model not in catalog.');
        return { ok: false };
    }
    const catalogModel = live.model;
    const originalModel = params.serverRequest.model;
    const serverRequest: ServerTurnRequest = {
        ...params.serverRequest,
        model: catalogModel.upstreamId,
        openRouterRouting: {
            ...(params.serverRequest.openRouterRouting ?? {}),
            // ENC-1306: the catalog decision owns data collection.
            dataCollection: catalogModel.requiresDataCollection ? 'allow' : 'deny',
        },
    };
    let providedRedact: (text: string) => string = (text) =>
        redactUpstreamText(text, []);
    const callUpstream = async (
        serializedBody: string,
        signal?: AbortSignal,
    ): Promise<Response> => {
        const outcome = await callUpstreamWithRetry({
            upstreamKey: deps.upstreamKey,
            ensureInferenceKey: deps.ensureInferenceKey,
            upstreamFetch: deps.upstreamFetch,
            uid: params.uid,
            serializedUpstreamBody: serializedBody,
            signal: signal ?? params.controller.signal,
            isDisconnected: () => params.controller.signal.aborted,
        });
        if (outcome.kind === 'key_not_provisioned') {
            throw new GatewayKeyNotProvisionedError();
        }
        if (outcome.kind === 'disconnected') {
            throw Object.assign(new Error('Gateway upstream disconnected.'), { name: 'AbortError' });
        }
        providedRedact = outcome.redactKey;
        return outcome.response;
    };
    return {
        ok: true,
        state: {
            branch: 'provided',
            catalogModel,
            originalModel,
            serverRequest,
            callUpstream,
            redact: (text) => providedRedact(text),
            inStreamErrorCode: 'provided_upstream_error',
        },
    };
}

async function resolveByokBranch(params: {
    uid: string;
    res: InferenceProxyResponseLike;
    serverRequest: ServerTurnRequest;
    deps: InferenceGatewayDeps;
    signal: AbortSignal;
    isDisconnected: () => boolean;
}): Promise<BranchResolution> {
    const { deps, res } = params;
    if (!deps.byokStore || !deps.byokKms) {
        logger.error('inference gateway: BYOK branch deps not configured', { uid: params.uid });
        sendError(res, 500, 'internal', 'Internal error.');
        return { ok: false };
    }
    const credentialId = params.serverRequest.credentialId as string;
    const record = await deps.byokStore.get(params.uid, credentialId);
    if (!record) {
        sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
        return { ok: false };
    }
    const provider = record.provider;
    if (!isChatCompletionsByokProvider(provider)) {
        sendError(
            res,
            400,
            'invalid_request',
            'BYOK provider is not supported by inferenceGateway.',
        );
        return { ok: false };
    }
    let resolvedCustom: ResolvedCustomBaseUrl | undefined;
    if (record.baseUrl !== undefined) {
        if (!supportsCustomBaseUrl(provider)) {
            sendError(res, 400, 'invalid_request', 'BYOK credential is invalid.');
            return { ok: false };
        }
        const resolver =
            deps.resolveCustomBaseUrl ??
            ((value: unknown) => resolveCustomBaseUrlDefault(value));
        resolvedCustom = await resolver(record.baseUrl);
        if (!resolvedCustom) {
            sendError(res, 400, 'invalid_request', 'BYOK credential is invalid.');
            return { ok: false };
        }
    }
    let apiKey: string;
    try {
        apiKey = await openByokApiKey(deps.byokKms, record);
    } catch {
        if (params.isDisconnected() || params.signal.aborted || res.headersSent) {
            return { ok: false };
        }
        logger.error('inference gateway: BYOK credential decrypt failed', {
            uid: params.uid,
            provider,
            code: 'byok_key_unreadable',
        });
        sendError(res, 500, 'byok_key_unreadable', 'BYOK credential could not be read.');
        return { ok: false };
    }
    const spec = BYOK_PROVIDER_MATRIX[provider as ByokProviderId];
    const baseUrl = resolvedCustom?.normalized ?? spec.baseUrl;
    const url = `${baseUrl}/chat/completions`;
    const pinnedFetch = deps.pinnedFetch ?? fetchPinnedHttps;
    const callUpstream = async (
        serializedBody: string,
        signal?: AbortSignal,
    ): Promise<Response> => {
        const init: RequestInit = {
            method: 'POST',
            headers: {
                ...spec.fixedHeaders,
                ...byokAuthHeader(provider as ByokProviderId, apiKey),
                'Content-Type': 'application/json',
            },
            body: serializedBody,
            redirect: 'manual',
            signal: signal ?? params.signal,
        };
        if (resolvedCustom) {
            return pinnedFetch(url, init, resolvedCustom.addresses);
        }
        return deps.upstreamFetch(url, init);
    };
    return {
        ok: true,
        state: {
            branch: 'byok',
            provider: provider as ChatCompletionsByokProviderId,
            originalModel: params.serverRequest.model,
            serverRequest: params.serverRequest,
            callUpstream,
            redact: (text) => redactUpstreamText(text, [apiKey]),
            inStreamErrorCode: 'byok_upstream_error',
        },
    };
}

async function streamBranchTurn(params: {
    branch: GatewayBranchState;
    uid: string;
    res: InferenceProxyResponseLike;
    signal: AbortSignal;
    isDisconnected: () => boolean;
    markCompleted: () => void;
    fireUsage: (outcome: 'completed' | 'aborted', usage?: Record<string, unknown>) => Promise<void>;
    releaseReservation: (reason: string) => Promise<void>;
}): Promise<void> {
    const { branch, res } = params;
    const adapter = createChatCompletionsAdapter({
        callUpstream: branch.callUpstream,
        inStreamErrorCode: branch.inStreamErrorCode,
        redact: branch.redact,
    });
    let headersSent = false;
    let sawGeneration = false;
    let completed = false;
    let inStreamError = false;
    let usageEvent: EnclaveTurnUsage | undefined;
    let drainResolve: (() => void) | undefined;
    const wakeOnDrain = (): void => {
        const resolve = drainResolve;
        drainResolve = undefined;
        resolve?.();
    };
    res.on('drain', wakeOnDrain);

    const ensureHeaders = (): void => {
        if (headersSent) return;
        headersSent = true;
        res.writeHead(200, {
            'Content-Type': 'text/event-stream',
            'Cache-Control': 'no-cache',
        });
    };
    const writeEvent = async (event: ServerTurnStreamEvent): Promise<void> => {
        ensureHeaders();
        const canContinue = res.write(
            serializeEnclaveTurnStreamEvent(toEnclaveTurnStreamEvent(event)),
        );
        if (!canContinue && !params.isDisconnected()) {
            await new Promise<void>((resolve) => {
                drainResolve = resolve;
            });
        }
    };

    try {
        for await (const event of adapter.streamTurn(branch.serverRequest, params.signal)) {
            if (event.type === 'usage') {
                usageEvent = event.usage;
                sawGeneration = true;
            } else if (
                event.type === 'text_delta' ||
                event.type === 'thinking_delta' ||
                event.type === 'tool_call_delta' ||
                event.type === 'tool_call'
            ) {
                sawGeneration = true;
            }
            await writeEvent(event);
            if (event.type === 'error') {
                inStreamError = true;
                break;
            }
            if (event.type === 'done') {
                completed = true;
            }
            if (params.isDisconnected()) {
                break;
            }
        }
    } catch (error) {
        if (error instanceof GatewayUpstreamHttpError && !headersSent) {
            const code =
                branch.branch === 'provided'
                    ? classifyProvidedUpstreamErrorCode(error.response.status)
                    : classifyByokUpstreamErrorCode(error.response.status);
            await params.releaseReservation(code);
            await respondWithUpstreamError({
                res,
                upstream: error.response,
                uid: params.uid,
                branch: branch.branch,
                fallbackCode: code,
                redact: branch.redact,
                logMeta:
                    branch.branch === 'byok'
                        ? { provider: branch.provider }
                        : { model: branch.originalModel },
                isDisconnected: params.isDisconnected,
                signal: params.signal,
            });
            return;
        }
        if (error instanceof GatewayKeyNotProvisionedError && !headersSent) {
            await params.releaseReservation('provided_key_not_provisioned');
            sendError(res, 403, 'provided_key_not_provisioned', 'Inference key not provisioned.');
            return;
        }
        if (params.isDisconnected() || params.signal.aborted) {
            // Settlement below decides release vs aborted settle.
        } else if (headersSent && !completed && !inStreamError) {
            await writeEvent({
                type: 'error',
                code: branch.inStreamErrorCode,
                message: 'Upstream provider error.',
            });
            inStreamError = true;
        } else if (!headersSent) {
            throw error;
        }
    }

    if (branch.branch === 'provided') {
        if (completed) {
            params.markCompleted();
            await params.fireUsage('completed', rawUsageFromEnclaveUsage(usageEvent));
        } else if (sawGeneration) {
            await params.fireUsage('aborted', rawUsageFromEnclaveUsage(usageEvent));
        } else {
            await params.releaseReservation(
                inStreamError ? 'in_stream_error' : 'disconnected_before_generation',
            );
        }
    }
    if (headersSent) {
        params.markCompleted();
        res.end();
    }
}

function defaultInferenceGatewayDeps(): InferenceGatewayDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        upstreamKey: getDefaultUpstreamKeyResolver(),
        ensureInferenceKey: async (uid) => {
            await handleEnsureInferenceKey(uid, createDefaultKeyProvisioningDeps());
        },
        providedLiveCatalog: getDefaultProvidedLiveModelResolver(),
        upstreamFetch: fetch,
        onUsage: defaultOnUsage,
        usageMeter: getDefaultUsageMeter(),
        nowMs: () => Date.now(),
        byokStore: getDefaultByokStore(),
        byokKms: getDefaultByokKms(),
        pinnedFetch: (url, init, addresses) => fetchPinnedHttps(url, init, addresses),
        resolveCustomBaseUrl: (value) => resolveCustomBaseUrlDefault(value),
    };
}

export const inferenceGateway = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        timeoutSeconds: 900,
        serviceAccount: GATEWAY_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    async (req, res) => {
        await handleInferenceGatewayRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            defaultInferenceGatewayDeps(),
        );
    },
);
