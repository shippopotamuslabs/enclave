import { isValidCredentialId } from './credentialId';
import type { InferenceProxyErrorCode } from './inferenceProxyContract';
import { MAX_PROVIDER_SLUGS, sanitizeProviderSlugList } from './providerRouting';

export const INFERENCE_GATEWAY_FUNCTION_NAME = 'inferenceGateway';

export type GatewayErrorCode = InferenceProxyErrorCode;

export type EnclaveTurnRole = 'user' | 'assistant' | 'system' | 'tool';

export type EnclaveTurnContentPart =
    | { type: 'text'; text: string }
    | { type: 'image'; url?: string; data?: string; mimeType?: string };

export interface EnclaveTurnToolCall {
    id: string;
    name: string;
    arguments: string;
    /**
     * Opaque provider thought signature captured on a streamed
     * `tool_call`, replayed verbatim on the next turn (Gemini
     * `thoughtSignature`); absent on every other wire.
     */
    thoughtSignature?: string;
}

export interface EnclaveTurnMessage {
    role: EnclaveTurnRole;
    content?: string;
    parts?: EnclaveTurnContentPart[];
    toolCalls?: EnclaveTurnToolCall[];
    toolCallId?: string;
    reasoningContent?: string;
}

export interface EnclaveTurnToolDefinition {
    name: string;
    description?: string;
    parameters: Record<string, unknown>;
}

export type EnclaveTurnToolChoice =
    | 'auto'
    | 'none'
    | 'required'
    | { type: 'function'; name: string };

export const ENCLAVE_REASONING_EFFORTS = ['none', 'low', 'medium', 'high', 'xhigh'] as const;
export type EnclaveReasoningEffort = (typeof ENCLAVE_REASONING_EFFORTS)[number];

export interface EnclaveTurnRoutingPreferences {
    order?: string[];
    only?: string[];
    allowFallbacks?: boolean;
    requireParameters?: boolean;
    zdr?: boolean;
    dataCollection?: 'allow' | 'deny';
    sort?: 'price' | 'latency' | 'throughput';
}

export interface EnclaveTurnRequest {
    model: string;
    credentialId?: string;
    systemPrompt?: string;
    volatileContext?: string;
    messages: EnclaveTurnMessage[];
    tools?: EnclaveTurnToolDefinition[];
    toolChoice?: EnclaveTurnToolChoice;
    temperature?: number;
    topP?: number;
    topK?: number;
    maxTokens?: number;
    reasoningEffort?: EnclaveReasoningEffort;
    reasoningBudget?: number;
    includeReasoningContent?: boolean;
    openRouterRouting?: EnclaveTurnRoutingPreferences;
    threadId?: string;
    stream: boolean;
}

export type ServerTurnRole = EnclaveTurnRole;
export type ServerTurnContentPart = EnclaveTurnContentPart;
export type ServerTurnToolCall = EnclaveTurnToolCall;
export type ServerTurnMessage = EnclaveTurnMessage;
export type ServerTurnToolDefinition = EnclaveTurnToolDefinition;
export type ServerTurnToolChoice = EnclaveTurnToolChoice;
export type ServerReasoningEffort = EnclaveReasoningEffort;

export interface ServerTurnSampling {
    temperature?: number;
    topP?: number;
    topK?: number;
    maxTokens?: number;
    reasoningEffort?: ServerReasoningEffort;
    reasoningBudget?: number;
    includeReasoningContent?: boolean;
}

export type ServerTurnRoutingPreferences = EnclaveTurnRoutingPreferences;

export interface ServerTurnRequest {
    model: string;
    credentialId?: string;
    systemPrompt?: string;
    volatileContext?: string;
    messages: ServerTurnMessage[];
    tools: ServerTurnToolDefinition[];
    toolChoice?: ServerTurnToolChoice;
    sampling: ServerTurnSampling;
    openRouterRouting?: ServerTurnRoutingPreferences;
    threadId?: string;
    stream: boolean;
}

export const ENCLAVE_FINISH_REASONS = ['stop', 'tool_use', 'max_tokens', 'other'] as const;
export type EnclaveFinishReason = (typeof ENCLAVE_FINISH_REASONS)[number];

export interface EnclaveTurnUsage {
    inputTokens: number;
    outputTokens: number;
    cachedTokens?: number;
    reasoningTokens?: number;
    costUsd?: number;
}

export type EnclaveTurnStreamEvent =
    | { type: 'text_delta'; text: string }
    | { type: 'thinking_delta'; text: string }
    | {
          type: 'tool_call_delta';
          index: number;
          id?: string;
          name?: string;
          argumentsDelta?: string;
          thoughtSignature?: string;
      }
    | {
          type: 'tool_call';
          id: string;
          name: string;
          arguments: string;
          thoughtSignature?: string;
      }
    | { type: 'usage'; usage: EnclaveTurnUsage }
    | { type: 'done'; finishReason: EnclaveFinishReason; resolvedModelId?: string }
    | { type: 'error'; code: GatewayErrorCode; message: string };

export type ServerFinishReason = EnclaveFinishReason;

export type ServerTurnUsage = EnclaveTurnUsage;

export type ServerTurnStreamEvent = EnclaveTurnStreamEvent;

export interface GatewayProviderAdapter {
    readonly id: string;
    streamTurn(
        request: ServerTurnRequest,
        signal?: AbortSignal,
    ): AsyncIterable<ServerTurnStreamEvent>;
}

export interface GatewayUpstreamAttempt {
    response: Response;
    redact: (text: string) => string;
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

export class InvalidEnclaveTurnRequestError extends Error {
    readonly code: 'invalid_request' = 'invalid_request';
    readonly status: 400 = 400;

    constructor(message: string) {
        super(message);
        this.name = 'InvalidEnclaveTurnRequestError';
    }
}

export type ParseEnclaveTurnRequestResult =
    | { ok: true; request: EnclaveTurnRequest }
    | { ok: false; status: 400; code: 'invalid_request'; message: string };

export function parseEnclaveTurnRequest(value: unknown): ParseEnclaveTurnRequestResult {
    try {
        return { ok: true, request: parseOrThrow(value) };
    } catch (error) {
        if (error instanceof InvalidEnclaveTurnRequestError) {
            return { ok: false, status: 400, code: 'invalid_request', message: error.message };
        }
        throw error;
    }
}

export function parseEnclaveTurnRequestOrThrow(value: unknown): EnclaveTurnRequest {
    return parseOrThrow(value);
}

function fail(message: string): never {
    throw new InvalidEnclaveTurnRequestError(message);
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isNonBlankString(value: unknown): value is string {
    return typeof value === 'string' && value.trim().length > 0;
}

const ROLES: ReadonlySet<string> = new Set(['user', 'assistant', 'system', 'tool']);

function parseContentPart(raw: unknown, path: string): EnclaveTurnContentPart {
    if (!isRecord(raw)) {
        fail(`${path} must be an object.`);
    }
    if (raw.type === 'text') {
        if (typeof raw.text !== 'string') {
            fail(`${path}.text must be a string.`);
        }
        return { type: 'text', text: raw.text };
    }
    if (raw.type === 'image') {
        const hasUrl = raw.url !== undefined;
        const hasData = raw.data !== undefined;
        if (hasUrl === hasData) {
            fail(`${path} must carry exactly one of url or data.`);
        }
        if (hasUrl && !isNonBlankString(raw.url)) {
            fail(`${path}.url must be a non-empty string.`);
        }
        if (hasData && !isNonBlankString(raw.data)) {
            fail(`${path}.data must be a non-empty string.`);
        }
        if (raw.mimeType !== undefined && !isNonBlankString(raw.mimeType)) {
            fail(`${path}.mimeType must be a non-empty string.`);
        }
        const part: EnclaveTurnContentPart = { type: 'image' };
        if (hasUrl) {
            part.url = raw.url as string;
        }
        if (hasData) {
            part.data = raw.data as string;
        }
        if (raw.mimeType !== undefined) {
            part.mimeType = raw.mimeType as string;
        }
        return part;
    }
    fail(`${path}.type is invalid.`);
}

function parseToolCall(raw: unknown, path: string): EnclaveTurnToolCall {
    if (!isRecord(raw)) {
        fail(`${path} must be an object.`);
    }
    if (!isNonBlankString(raw.id)) {
        fail(`${path}.id must be a non-empty string.`);
    }
    if (!isNonBlankString(raw.name)) {
        fail(`${path}.name must be a non-empty string.`);
    }
    if (typeof raw.arguments !== 'string') {
        fail(`${path}.arguments must be a string.`);
    }
    if (raw.thoughtSignature !== undefined && !isNonBlankString(raw.thoughtSignature)) {
        fail(`${path}.thoughtSignature must be a non-empty string.`);
    }
    const call: EnclaveTurnToolCall = {
        id: (raw.id as string).trim(),
        name: (raw.name as string).trim(),
        arguments: raw.arguments,
    };
    if (raw.thoughtSignature !== undefined) {
        call.thoughtSignature = raw.thoughtSignature as string;
    }
    return call;
}

function parseMessage(raw: unknown, path: string): EnclaveTurnMessage {
    if (!isRecord(raw)) {
        fail(`${path} must be an object.`);
    }
    if (typeof raw.role !== 'string' || !ROLES.has(raw.role)) {
        fail(`${path}.role is invalid.`);
    }
    const role = raw.role as EnclaveTurnRole;
    if (raw.content !== undefined && typeof raw.content !== 'string') {
        fail(`${path}.content must be a string.`);
    }
    let parts: EnclaveTurnContentPart[] | undefined;
    if (raw.parts !== undefined) {
        if (!Array.isArray(raw.parts)) {
            fail(`${path}.parts must be an array.`);
        }
        parts = raw.parts.map((part, i) => parseContentPart(part, `${path}.parts[${i}]`));
    }
    let toolCalls: EnclaveTurnToolCall[] | undefined;
    if (raw.toolCalls !== undefined) {
        if (role !== 'assistant') {
            fail(`${path}.toolCalls is only valid on assistant messages.`);
        }
        if (!Array.isArray(raw.toolCalls) || raw.toolCalls.length === 0) {
            fail(`${path}.toolCalls must be a non-empty array.`);
        }
        toolCalls = raw.toolCalls.map((call, i) => parseToolCall(call, `${path}.toolCalls[${i}]`));
    }
    if (raw.toolCallId !== undefined) {
        if (role !== 'tool') {
            fail(`${path}.toolCallId is only valid on tool messages.`);
        }
        if (!isNonBlankString(raw.toolCallId)) {
            fail(`${path}.toolCallId must be a non-empty string.`);
        }
    }
    if (raw.reasoningContent !== undefined) {
        if (role !== 'assistant') {
            fail(`${path}.reasoningContent is only valid on assistant messages.`);
        }
        if (typeof raw.reasoningContent !== 'string') {
            fail(`${path}.reasoningContent must be a string.`);
        }
    }
    if (role === 'tool' && raw.toolCallId === undefined) {
        fail(`${path}.toolCallId is required on tool messages.`);
    }
    const hasBody =
        (typeof raw.content === 'string' && (raw.content.length > 0 || role === 'tool')) ||
        (parts !== undefined && parts.length > 0) ||
        toolCalls !== undefined;
    if (!hasBody) {
        fail(`${path} must carry content, parts, or toolCalls.`);
    }
    const message: EnclaveTurnMessage = { role };
    if (raw.content !== undefined) {
        message.content = raw.content as string;
    }
    if (parts !== undefined) {
        message.parts = parts;
    }
    if (toolCalls !== undefined) {
        message.toolCalls = toolCalls;
    }
    if (raw.toolCallId !== undefined) {
        message.toolCallId = (raw.toolCallId as string).trim();
    }
    if (raw.reasoningContent !== undefined) {
        message.reasoningContent = raw.reasoningContent as string;
    }
    return message;
}

function parseToolDefinition(raw: unknown, path: string): EnclaveTurnToolDefinition {
    if (!isRecord(raw)) {
        fail(`${path} must be an object.`);
    }
    if (!isNonBlankString(raw.name)) {
        fail(`${path}.name must be a non-empty string.`);
    }
    if (raw.description !== undefined && typeof raw.description !== 'string') {
        fail(`${path}.description must be a string.`);
    }
    if (!isRecord(raw.parameters)) {
        fail(`${path}.parameters must be an object.`);
    }
    let parameters: Record<string, unknown>;
    try {
        parameters = structuredClone(raw.parameters);
    } catch {
        fail(`${path}.parameters must be JSON data.`);
    }
    const tool: EnclaveTurnToolDefinition = {
        name: (raw.name as string).trim(),
        parameters,
    };
    if (raw.description !== undefined) {
        tool.description = raw.description as string;
    }
    return tool;
}

function parseToolChoice(raw: unknown, path: string): EnclaveTurnToolChoice {
    if (raw === 'auto' || raw === 'none' || raw === 'required') {
        return raw;
    }
    if (isRecord(raw) && raw.type === 'function' && isNonBlankString(raw.name)) {
        return { type: 'function', name: raw.name.trim() };
    }
    fail(`${path} is invalid.`);
}

function parseOptionalString(raw: unknown, path: string): string | undefined {
    if (raw === undefined) {
        return undefined;
    }
    if (typeof raw !== 'string') {
        fail(`${path} must be a string.`);
    }
    return raw;
}

function parseFiniteNumber(raw: unknown, path: string): number | undefined {
    if (raw === undefined) {
        return undefined;
    }
    if (typeof raw !== 'number' || !Number.isFinite(raw)) {
        fail(`${path} must be a finite number.`);
    }
    return raw;
}

function parseInteger(raw: unknown, path: string): number | undefined {
    if (raw === undefined) {
        return undefined;
    }
    if (typeof raw !== 'number' || !Number.isInteger(raw)) {
        fail(`${path} must be an integer.`);
    }
    return raw;
}

function parseBoolean(raw: unknown, path: string): boolean | undefined {
    if (raw === undefined) {
        return undefined;
    }
    if (typeof raw !== 'boolean') {
        fail(`${path} must be a boolean.`);
    }
    return raw;
}

function parseSlugList(raw: unknown, path: string): string[] | undefined {
    if (raw === undefined) {
        return undefined;
    }
    const result = sanitizeProviderSlugList(raw);
    if (!result.ok) {
        fail(`${path} must be an array of 1 to ${MAX_PROVIDER_SLUGS} valid provider slugs.`);
    }
    return result.value;
}

function parseRouting(raw: unknown, path: string): EnclaveTurnRoutingPreferences | undefined {
    if (raw === undefined) {
        return undefined;
    }
    if (!isRecord(raw)) {
        fail(`${path} must be an object.`);
    }
    const out: EnclaveTurnRoutingPreferences = {};
    const order = parseSlugList(raw.order, `${path}.order`);
    if (order !== undefined) {
        out.order = order;
    }
    const only = parseSlugList(raw.only, `${path}.only`);
    if (only !== undefined) {
        out.only = only;
    }
    for (const key of ['allowFallbacks', 'requireParameters', 'zdr'] as const) {
        const value = parseBoolean(raw[key], `${path}.${key}`);
        if (value !== undefined) {
            out[key] = value;
        }
    }
    if (raw.dataCollection !== undefined) {
        if (raw.dataCollection !== 'allow' && raw.dataCollection !== 'deny') {
            fail(`${path}.dataCollection is invalid.`);
        }
        out.dataCollection = raw.dataCollection;
    }
    if (raw.sort !== undefined) {
        if (raw.sort !== 'price' && raw.sort !== 'latency' && raw.sort !== 'throughput') {
            fail(`${path}.sort is invalid.`);
        }
        out.sort = raw.sort;
    }
    return Object.keys(out).length > 0 ? out : undefined;
}

function parseOrThrow(value: unknown): EnclaveTurnRequest {
    if (!isRecord(value)) {
        fail('Request body must be an object.');
    }
    if (!isNonBlankString(value.model)) {
        fail('model must be a non-empty string.');
    }
    const model = value.model.trim();
    const credentialId =
        value.credentialId === undefined
            ? undefined
            : typeof value.credentialId === 'string'
              ? value.credentialId.trim()
              : value.credentialId;
    if (credentialId !== undefined && !isValidCredentialId(credentialId)) {
        fail('credentialId is invalid.');
    }
    const systemPrompt = parseOptionalString(value.systemPrompt, 'systemPrompt');
    const volatileContext = parseOptionalString(value.volatileContext, 'volatileContext');
    if (!Array.isArray(value.messages) || value.messages.length === 0) {
        fail('messages must be a non-empty array.');
    }
    const messages = value.messages.map((m, i) => parseMessage(m, `messages[${i}]`));

    let tools: EnclaveTurnToolDefinition[] | undefined;
    if (value.tools !== undefined) {
        if (!Array.isArray(value.tools)) {
            fail('tools must be an array.');
        }
        tools = value.tools.map((t, i) => parseToolDefinition(t, `tools[${i}]`));
        const names = new Set<string>();
        for (const tool of tools) {
            if (names.has(tool.name)) {
                fail('tools contains a duplicate name.');
            }
            names.add(tool.name);
        }
    }
    const toolChoice =
        value.toolChoice === undefined ? undefined : parseToolChoice(value.toolChoice, 'toolChoice');
    if (toolChoice === 'required' && (tools === undefined || tools.length === 0)) {
        fail('toolChoice required needs at least one declared tool.');
    }
    if (typeof toolChoice === 'object' && toolChoice !== undefined) {
        if (tools === undefined || !tools.some((tool) => tool.name === toolChoice.name)) {
            fail('toolChoice names a tool that is not declared in tools.');
        }
    }

    const temperature = parseFiniteNumber(value.temperature, 'temperature');
    if (temperature !== undefined && temperature < 0) {
        fail('temperature must be >= 0.');
    }
    const topP = parseFiniteNumber(value.topP, 'topP');
    if (topP !== undefined && (topP < 0 || topP > 1)) {
        fail('topP must be between 0 and 1.');
    }
    const topK = parseInteger(value.topK, 'topK');
    if (topK !== undefined && topK < 1) {
        fail('topK must be >= 1.');
    }
    const maxTokens = parseInteger(value.maxTokens, 'maxTokens');
    if (maxTokens !== undefined && maxTokens < 1) {
        fail('maxTokens must be >= 1.');
    }
    let reasoningEffort: EnclaveReasoningEffort | undefined;
    if (value.reasoningEffort !== undefined) {
        if (
            typeof value.reasoningEffort !== 'string' ||
            !(ENCLAVE_REASONING_EFFORTS as readonly string[]).includes(value.reasoningEffort)
        ) {
            fail('reasoningEffort is invalid.');
        }
        reasoningEffort = value.reasoningEffort as EnclaveReasoningEffort;
    }
    const reasoningBudget = parseInteger(value.reasoningBudget, 'reasoningBudget');
    if (reasoningBudget !== undefined && reasoningBudget < 0) {
        fail('reasoningBudget must be >= 0.');
    }
    const includeReasoningContent = parseBoolean(
        value.includeReasoningContent,
        'includeReasoningContent',
    );
    const openRouterRouting = parseRouting(value.openRouterRouting, 'openRouterRouting');
    let threadId: string | undefined;
    if (value.threadId !== undefined) {
        if (!isNonBlankString(value.threadId)) {
            fail('threadId must be a non-empty string.');
        }
        threadId = value.threadId.trim();
    }
    const stream = parseBoolean(value.stream, 'stream');
    if (stream === false) {
        fail('stream must be true.');
    }

    const request: EnclaveTurnRequest = {
        model,
        messages,
        stream: stream ?? true,
    };
    if (credentialId !== undefined) {
        request.credentialId = credentialId as string;
    }
    if (systemPrompt !== undefined) {
        request.systemPrompt = systemPrompt;
    }
    if (volatileContext !== undefined) {
        request.volatileContext = volatileContext;
    }
    if (tools !== undefined) {
        request.tools = tools;
    }
    if (toolChoice !== undefined) {
        request.toolChoice = toolChoice;
    }
    if (temperature !== undefined) {
        request.temperature = temperature;
    }
    if (topP !== undefined) {
        request.topP = topP;
    }
    if (topK !== undefined) {
        request.topK = topK;
    }
    if (maxTokens !== undefined) {
        request.maxTokens = maxTokens;
    }
    if (reasoningEffort !== undefined) {
        request.reasoningEffort = reasoningEffort;
    }
    if (reasoningBudget !== undefined) {
        request.reasoningBudget = reasoningBudget;
    }
    if (includeReasoningContent !== undefined) {
        request.includeReasoningContent = includeReasoningContent;
    }
    if (openRouterRouting !== undefined) {
        request.openRouterRouting = openRouterRouting;
    }
    if (threadId !== undefined) {
        request.threadId = threadId;
    }
    return request;
}

function cloneMessage(message: EnclaveTurnMessage): EnclaveTurnMessage {
    const out: EnclaveTurnMessage = { ...message };
    if (message.parts !== undefined) {
        out.parts = message.parts.map((part) => ({ ...part }));
    }
    if (message.toolCalls !== undefined) {
        out.toolCalls = message.toolCalls.map((call) => ({ ...call }));
    }
    return out;
}

function cloneTools(
    tools: EnclaveTurnToolDefinition[] | undefined,
): EnclaveTurnToolDefinition[] {
    return (tools ?? []).map((tool) => structuredClone(tool));
}

function cloneToolChoice(
    choice: EnclaveTurnToolChoice | undefined,
): EnclaveTurnToolChoice | undefined {
    if (choice === undefined || typeof choice === 'string') {
        return choice;
    }
    return { ...choice };
}

function cloneRouting(
    routing: EnclaveTurnRoutingPreferences | undefined,
): EnclaveTurnRoutingPreferences | undefined {
    if (routing === undefined) {
        return undefined;
    }
    const out: EnclaveTurnRoutingPreferences = { ...routing };
    if (routing.order !== undefined) {
        out.order = [...routing.order];
    }
    if (routing.only !== undefined) {
        out.only = [...routing.only];
    }
    return out;
}

interface CommonTurnFields {
    model: string;
    credentialId?: string;
    systemPrompt?: string;
    volatileContext?: string;
    messages: EnclaveTurnMessage[];
    toolChoice?: EnclaveTurnToolChoice;
    openRouterRouting?: EnclaveTurnRoutingPreferences;
    threadId?: string;
}

function commonFields(source: CommonTurnFields): CommonTurnFields {
    const out: CommonTurnFields = {
        model: source.model,
        messages: source.messages.map(cloneMessage),
    };
    if (source.credentialId !== undefined) {
        out.credentialId = source.credentialId;
    }
    if (source.systemPrompt !== undefined) {
        out.systemPrompt = source.systemPrompt;
    }
    if (source.volatileContext !== undefined) {
        out.volatileContext = source.volatileContext;
    }
    const toolChoice = cloneToolChoice(source.toolChoice);
    if (toolChoice !== undefined) {
        out.toolChoice = toolChoice;
    }
    const routing = cloneRouting(source.openRouterRouting);
    if (routing !== undefined) {
        out.openRouterRouting = routing;
    }
    if (source.threadId !== undefined) {
        out.threadId = source.threadId;
    }
    return out;
}

const SAMPLING_KEYS = [
    'temperature',
    'topP',
    'topK',
    'maxTokens',
    'reasoningEffort',
    'reasoningBudget',
    'includeReasoningContent',
] as const;

function extractSampling(source: EnclaveTurnRequest): ServerTurnSampling {
    const out: ServerTurnSampling = {};
    const target = out as Record<string, unknown>;
    for (const key of SAMPLING_KEYS) {
        const value = source[key];
        if (value !== undefined) {
            target[key] = value;
        }
    }
    return out;
}

function applySampling(target: EnclaveTurnRequest, sampling: ServerTurnSampling): void {
    const source = sampling as Record<string, unknown>;
    for (const key of SAMPLING_KEYS) {
        const value = source[key];
        if (value !== undefined) {
            (target as unknown as Record<string, unknown>)[key] = value;
        }
    }
}

export function toServerTurnRequest(request: EnclaveTurnRequest): ServerTurnRequest {
    return {
        ...commonFields(request),
        tools: cloneTools(request.tools),
        sampling: extractSampling(request),
        stream: request.stream,
    };
}

export function toEnclaveTurnRequest(request: ServerTurnRequest): EnclaveTurnRequest {
    const boundary: EnclaveTurnRequest = {
        ...commonFields(request),
        stream: request.stream,
    };
    if (request.tools.length > 0) {
        boundary.tools = cloneTools(request.tools);
    }
    applySampling(boundary, request.sampling);
    return boundary;
}

export function toServerTurnStreamEvent(
    event: EnclaveTurnStreamEvent,
): ServerTurnStreamEvent {
    switch (event.type) {
        case 'usage':
            return { type: 'usage', usage: { ...event.usage } };
        default:
            return { ...event };
    }
}

export function toEnclaveTurnStreamEvent(
    event: ServerTurnStreamEvent,
): EnclaveTurnStreamEvent {
    switch (event.type) {
        case 'usage':
            return { type: 'usage', usage: { ...event.usage } };
        default:
            return { ...event };
    }
}

export function serializeEnclaveTurnStreamEvent(event: EnclaveTurnStreamEvent): string {
    return `event: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`;
}

export function serializeServerTurnStreamEvent(event: ServerTurnStreamEvent): string {
    return serializeEnclaveTurnStreamEvent(toEnclaveTurnStreamEvent(event));
}

