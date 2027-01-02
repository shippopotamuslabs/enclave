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
    effectiveOpenAiApiMode,
    supportsCustomBaseUrl,
} from './byokProviderMatrix';
import { getDefaultByokKms, getDefaultByokStore } from './byokShared';
import { ByokVaultCredentialRecord, ByokVaultStore } from './byokVaultStore';
import { CustomBaseUrl, fetchPinnedHttps, ResolvedCustomBaseUrl } from './customBaseUrl';
import {
    GatewayErrorCode,
    GatewayProviderAdapter,
    GatewayUpstreamAttempt,
    GatewayUpstreamHttpError,
    parseEnclaveTurnRequest,
    ServerTurnRequest,
    ServerTurnStreamEvent,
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
import {
    createReservationSession,
    settleMicroUsdFromCounts,
    usageRecordFromNormalizedUsage,
} from './reservationSession';
import { waitForDrain } from './sseLineFeed';
import { getDefaultUpstreamKeyResolver, UpstreamKeyResolver } from './upstreamKeyResolver';
import { getDefaultUsageMeter, UsageMeter } from './usageMeter';
import { usdToMicro } from './usageLedger';
import { defaultOnUsage } from './usageLogging';
import {
    buildChatCompletionsBody,
    createChatCompletionsAdapter,
    ChatCompletionsAdapterConfig,
} from './chatCompletionsAdapter';
import { NormalizedUpstreamUsage } from './adapterShared';
import {
    buildResponsesBody,
    buildResponsesSessionHeaders,
    createResponsesAdapter,
    ResponsesAdapterConfig,
} from './responsesAdapter';
import {
    AnthropicAdapterConfig,
    buildAnthropicBody,
    createAnthropicAdapter,
    joinAnthropicMessagesUrl,
} from './anthropicAdapter';
import {
    buildGeminiBody,
    createGeminiAdapter,
    GeminiAdapterConfig,
    joinGeminiUrl,
} from './geminiAdapter';
import {
    classifyByokUpstreamErrorCode,
    classifyProvidedUpstreamErrorCode,
    callUpstreamWithRetry,
    redactUpstreamText,
    respondWithUpstreamError,
} from './upstreamForwarding';

export {
    buildAnthropicBody,
    buildChatCompletionsBody,
    buildGeminiBody,
    buildResponsesBody,
    createAnthropicAdapter,
    createChatCompletionsAdapter,
    createGeminiAdapter,
    createResponsesAdapter,
    GatewayUpstreamHttpError,
    joinAnthropicMessagesUrl,
    joinGeminiUrl,
};
export type {
    AnthropicAdapterConfig,
    ChatCompletionsAdapterConfig,
    GatewayUpstreamAttempt,
    GeminiAdapterConfig,
    ResponsesAdapterConfig,
};

export const GATEWAY_SERVICE_ACCOUNT = INFERENCE_PROXY_SERVICE_ACCOUNT;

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

export type GatewayByokProviderId = ChatCompletionsByokProviderId | 'anthropic' | 'google';

export function isGatewayByokProvider(provider: string): provider is GatewayByokProviderId {
    return provider === 'anthropic' || provider === 'google' || isChatCompletionsByokProvider(provider);
}

export type GatewayAdapterKind = 'chat-completions' | 'responses' | 'anthropic' | 'gemini';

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
    pinnedFetch?: (
        base: ResolvedCustomBaseUrl,
        pathSuffix: string,
        init: RequestInit,
    ) => Promise<Response>;
    resolveCustomBaseUrl?: (value: unknown) => Promise<ResolvedCustomBaseUrl | undefined>;
}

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

type GatewayBranchState =
    | {
          branch: 'provided';
          catalogModel: CatalogModel;
          wireBody: Record<string, unknown>;
          originalModel: string;
          serverRequest: ServerTurnRequest;
          callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
          inStreamErrorCode: GatewayErrorCode;
      }
    | {
          branch: 'byok';
          provider: GatewayByokProviderId;
          adapterKind: GatewayAdapterKind;
          record: ByokVaultCredentialRecord;
          originalModel: string;
          serverRequest: ServerTurnRequest;
          callUpstream: (serializedBody: string, signal?: AbortSignal) => Promise<GatewayUpstreamAttempt>;
          inStreamErrorCode: GatewayErrorCode;
      };

export async function handleInferenceGatewayRequest(
    req: InferenceProxyRequestLike,
    res: InferenceProxyResponseLike,
    deps: InferenceGatewayDeps,
): Promise<void> {
    const startedAt = deps.nowMs();
    let uid = '';
    let clientDisconnected = false;
    let streamCompleted = false;
    let catalogModel: CatalogModel | undefined;
    let providedModel = '';
    const controller = new AbortController();

    const session = createReservationSession({
        usageMeter: deps.usageMeter,
        onUsage: deps.onUsage,
        nowMs: deps.nowMs,
        uid: () => uid,
        model: () => providedModel,
        startedAtMs: () => startedAt,
        label: 'inference gateway',
    });
    const releaseReservation = (reason: string): Promise<void> => session.release(reason);

    const fireUsage = async (
        outcome: 'completed' | 'aborted',
        normalizedUsage?: NormalizedUpstreamUsage,
    ): Promise<void> => {
        const upstreamCostMicroUsd =
            normalizedUsage?.costUsd !== undefined
                ? usdToMicro(normalizedUsage.costUsd)
                : undefined;
        const actualMicroUsd = settleMicroUsdFromCounts(
            catalogModel,
            'live',
            normalizedUsage
                ? {
                      ...(normalizedUsage.inputTokens !== undefined
                          ? { inputTokens: normalizedUsage.inputTokens }
                          : {}),
                      ...(normalizedUsage.outputTokens !== undefined
                          ? { outputTokens: normalizedUsage.outputTokens }
                          : {}),
                      ...(normalizedUsage.cachedTokens !== undefined
                          ? { cachedTokens: normalizedUsage.cachedTokens }
                          : {}),
                      ...(normalizedUsage.reasoningTokens !== undefined
                          ? { reasoningTokens: normalizedUsage.reasoningTokens }
                          : {}),
                  }
                : undefined,
            upstreamCostMicroUsd,
        );
        const tokens: {
            inputTokens?: number;
            outputTokens?: number;
            reasoningTokens?: number;
        } = {};
        if (normalizedUsage) {
            if (normalizedUsage.inputTokens !== undefined) {
                tokens.inputTokens = normalizedUsage.inputTokens;
            }
            if (normalizedUsage.outputTokens !== undefined) {
                tokens.outputTokens = normalizedUsage.outputTokens;
            }
            if (normalizedUsage.reasoningTokens !== undefined) {
                tokens.reasoningTokens = normalizedUsage.reasoningTokens;
            }
        }
        await session.fireUsage(
            outcome,
            usageRecordFromNormalizedUsage(normalizedUsage),
            actualMicroUsd,
            tokens,
        );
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
                model: branch.catalogModel,
                messages: branch.wireBody.messages,
                maxTokens: branch.serverRequest.sampling.maxTokens,
                reasoningMaxTokens: branch.serverRequest.sampling.reasoningBudget,
                tools: branch.wireBody.tools,
                toolChoice: branch.wireBody.tool_choice,
            });
            let reserveResult;
            try {
                reserveResult = await session.reserve(estimatedMicroUsd);
            } catch {
                logger.warn('inference gateway: usage reserve failed', { uid });
                sendError(res, 500, 'internal', 'Internal error.');
                return;
            }
            if (!reserveResult.ok) {
                sendError(res, 402, 'allowance_exceeded', 'Monthly inference allowance exhausted.');
                return;
            }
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
            dataCollection: catalogModel.requiresDataCollection ? 'allow' : 'deny',
        },
    };
    const wireBody = buildChatCompletionsBody(serverRequest, {
        includeProviderRouting: true,
        endpointKind: 'openrouter',
    });
    const callUpstream = async (
        serializedBody: string,
        signal?: AbortSignal,
    ): Promise<GatewayUpstreamAttempt> => {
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
        return { response: outcome.response, redact: outcome.redactKey };
    };
    return {
        ok: true,
        state: {
            branch: 'provided',
            catalogModel,
            wireBody,
            originalModel,
            serverRequest,
            callUpstream,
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
    if (!isGatewayByokProvider(provider)) {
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
            ((value: unknown) => CustomBaseUrl.resolve(value));
        resolvedCustom = await resolver(record.baseUrl);
        if (!resolvedCustom) {
            sendError(res, 400, 'invalid_request', 'BYOK credential is invalid.');
            return { ok: false };
        }
    }
    const spec = BYOK_PROVIDER_MATRIX[provider as ByokProviderId];
    // Google always uses the canonical base (the custom-base gate
    // above already rejected a google baseUrl), so its URL is
    // computed once here and reused below.
    const geminiUrl =
        provider === 'google'
            ? joinGeminiUrl(spec.baseUrl, params.serverRequest.model)
            : undefined;
    if (provider === 'google' && geminiUrl === undefined) {
        sendError(res, 400, 'invalid_request', 'Model id is invalid.');
        return { ok: false };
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
    const adapterKind: GatewayAdapterKind =
        provider === 'anthropic'
            ? 'anthropic'
            : provider === 'google'
              ? 'gemini'
              : provider === 'openai' &&
                  effectiveOpenAiApiMode(record.openaiApiMode) === 'responses'
                ? 'responses'
                : 'chat-completions';
    const geminiUrl =
        adapterKind === 'gemini'
            ? joinGeminiUrl(spec.baseUrl, params.serverRequest.model)
            : undefined;
    if (adapterKind === 'gemini' && geminiUrl === undefined) {
        sendError(res, 400, 'invalid_request', 'Model id is invalid.');
        return { ok: false };
    }
    const pathSuffix =
        adapterKind === 'anthropic'
            ? (resolvedCustom !== undefined
                  ? joinAnthropicMessagesUrl(resolvedCustom.url).slice(resolvedCustom.url.length)
                  : joinAnthropicMessagesUrl(spec.baseUrl).slice(spec.baseUrl.length))
            : adapterKind === 'gemini'
              ? (geminiUrl as string).slice(spec.baseUrl.length)
              : adapterKind === 'responses'
                ? '/responses'
                : '/chat/completions';
    const pinnedFetch = deps.pinnedFetch ?? fetchPinnedHttps;
    const redact = (text: string): string => redactUpstreamText(text, [apiKey]);
    const callUpstream = async (
        serializedBody: string,
        signal?: AbortSignal,
    ): Promise<GatewayUpstreamAttempt> => {
        const init: RequestInit = {
            method: 'POST',
            headers: {
                ...spec.fixedHeaders,
                ...byokAuthHeader(provider as ByokProviderId, apiKey),
                'Content-Type': 'application/json',
                ...(adapterKind === 'responses'
                    ? buildResponsesSessionHeaders(params.serverRequest, {
                          customBaseUrl: resolvedCustom !== undefined,
                      })
                    : {}),
            },
            body: serializedBody,
            redirect: 'manual',
            signal: signal ?? params.signal,
        };
        const response = resolvedCustom
            ? await pinnedFetch(resolvedCustom, pathSuffix, init)
            : await deps.upstreamFetch(`${spec.baseUrl}${pathSuffix}`, init);
        return { response, redact };
    };
    return {
        ok: true,
        state: {
            branch: 'byok',
            provider: provider as GatewayByokProviderId,
            adapterKind,
            record,
            originalModel: params.serverRequest.model,
            serverRequest: params.serverRequest,
            callUpstream,
            inStreamErrorCode: 'byok_upstream_error',
        },
    };
}

function createBranchAdapter(branch: GatewayBranchState): GatewayProviderAdapter {
    switch (branch.branch) {
        case 'provided':
            return createChatCompletionsAdapter({
                callUpstream: branch.callUpstream,
                inStreamErrorCode: branch.inStreamErrorCode,
                preparedBody: branch.wireBody,
                includeProviderRouting: true,
                endpointKind: 'openrouter',
            });
        case 'byok':
            switch (branch.adapterKind) {
                case 'responses':
                    return createResponsesAdapter({
                        callUpstream: branch.callUpstream,
                        inStreamErrorCode: branch.inStreamErrorCode,
                    });
                case 'anthropic':
                    return createAnthropicAdapter({
                        callUpstream: branch.callUpstream,
                        inStreamErrorCode: branch.inStreamErrorCode,
                    });
                case 'gemini':
                    return createGeminiAdapter({
                        callUpstream: branch.callUpstream,
                        inStreamErrorCode: branch.inStreamErrorCode,
                    });
                case 'chat-completions':
                    return createChatCompletionsAdapter({
                        callUpstream: branch.callUpstream,
                        inStreamErrorCode: branch.inStreamErrorCode,
                        includeProviderRouting: branch.provider === 'openrouter',
                        endpointKind:
                            branch.provider === 'openrouter' ? 'openrouter' : 'canonical',
                    });
            }
    }
}

async function streamBranchTurn(params: {
    branch: GatewayBranchState;
    uid: string;
    res: InferenceProxyResponseLike;
    signal: AbortSignal;
    isDisconnected: () => boolean;
    markCompleted: () => void;
    fireUsage: (
        outcome: 'completed' | 'aborted',
        usage?: NormalizedUpstreamUsage,
    ) => Promise<void>;
    releaseReservation: (reason: string) => Promise<void>;
}): Promise<void> {
    const { branch, res } = params;
    const adapter = createBranchAdapter(branch);
    let headersSent = false;
    let sawGeneration = false;
    let completed = false;
    let inStreamError = false;
    let usageEvent: NormalizedUpstreamUsage | undefined;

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
            await waitForDrain(res, params.signal);
        }
    };

    try {
        for await (const event of adapter.streamTurn(branch.serverRequest, params.signal)) {
            let clientEvent = event;
            if (event.type === 'usage') {
                usageEvent = { ...event.usage };
                sawGeneration = true;
                clientEvent = {
                    type: 'usage',
                    usage: {
                        inputTokens: event.usage.inputTokens ?? 0,
                        outputTokens: event.usage.outputTokens ?? 0,
                        ...(event.usage.cachedTokens !== undefined
                            ? { cachedTokens: event.usage.cachedTokens }
                            : {}),
                        ...(event.usage.reasoningTokens !== undefined
                            ? { reasoningTokens: event.usage.reasoningTokens }
                            : {}),
                        ...(event.usage.costUsd !== undefined
                            ? { costUsd: event.usage.costUsd }
                            : {}),
                    },
                };
            } else if (
                event.type === 'text_delta' ||
                event.type === 'thinking_delta' ||
                event.type === 'tool_call_delta' ||
                event.type === 'tool_call'
            ) {
                sawGeneration = true;
            }
            await writeEvent(clientEvent);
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
                redact: error.redact,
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
            await params.fireUsage('completed', usageEvent);
        } else if (inStreamError) {
            await params.releaseReservation('in_stream_error');
        } else if (sawGeneration) {
            await params.fireUsage('aborted', usageEvent);
        } else {
            await params.releaseReservation('disconnected_before_generation');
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
        pinnedFetch: (base, pathSuffix, init) => fetchPinnedHttps(base, pathSuffix, init),
        resolveCustomBaseUrl: (value) => CustomBaseUrl.resolve(value),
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
