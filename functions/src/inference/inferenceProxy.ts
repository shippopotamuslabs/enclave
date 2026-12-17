import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import { httpErrorCode, rawBodyFromRequest, runHttpProxyGate } from '../security/httpProxyGuard';
import { CatalogModel, resolveCatalogModel } from './catalog';
import {
    InferenceProxyErrorCode,
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
    sendError,
} from './inferenceProxyContract';
import { createFirestoreKeyProvisioningRepository } from './keyProvisioning';
import { SseUsageExtractor } from './sseUsage';
import {
    createDefaultUpstreamKeyResolver,
    KeyNotProvisionedError,
    ResolvedUpstreamKey,
    UpstreamKeyResolver,
} from './upstreamKeyResolver';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
} from './userKeyStore';
import { estimateTokensRequestMicroUsd } from './reserveEstimator';
import { usdToMicro } from './usageLedger';
import { getDefaultUsageMeter, UsageMeter } from './usageMeter';
import { defaultOnUsage } from './usageLogging';

/**
 * ENC-740: authenticated per-user-key inference proxy.
 *
 * The app POSTs an OpenAI-shaped chat completion request with its Firebase
 * ID token. The function verifies the token, asserts entitlement, rate
 * limits per user, resolves the model against the server catalog, reads the
 * caller's own OpenRouter key from Secret Manager (never a shared key, and
 * the Management key is never attached to this function), and forwards the
 * request — streaming SSE chunks through incrementally. ENC-741 metering:
 * every validated request reserves an estimated hold before calling
 * upstream, then settles exactly once from the same guarded fireUsage path
 * (or releases the hold on pre-generation failure). The meter settle is
 * authoritative for the ledger; `deps.onUsage` still runs on that path for
 * log parity only.
 */

export const PROXY_SERVICE_ACCOUNT =
    'enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com';

const OPENROUTER_CHAT_COMPLETIONS_URL = 'https://openrouter.ai/api/v1/chat/completions';
const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

export interface InferenceProxyDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    upstreamKey: UpstreamKeyResolver;
    upstreamFetch: typeof fetch;
    onUsage: (event: InferenceUsageEvent) => void | Promise<void>;
    usageMeter: UsageMeter;
    nowMs: () => number;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRequestJson(req: InferenceProxyRequestLike): Record<string, unknown> | undefined {
    const raw = rawBodyFromRequest(req);
    if (raw.byteLength === 0) {
        return undefined;
    }
    try {
        const parsed: unknown = JSON.parse(raw.toString('utf8'));
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

function upstreamErrorMessage(bodyText: string): string {
    try {
        const parsed: unknown = JSON.parse(bodyText);
        if (isRecord(parsed)) {
            if (isRecord(parsed.error) && typeof parsed.error.message === 'string') {
                return parsed.error.message;
            }
            if (typeof parsed.message === 'string') {
                return parsed.message;
            }
        }
    } catch {
        // Non-JSON upstream body: fall through to the generic message.
    }
    return UPSTREAM_ERROR_MESSAGE;
}

export type ValidateCatalogRequestResult =
    | {
          ok: true;
          model: string;
          catalogModel: CatalogModel;
          stream: boolean;
          upstreamBody: Record<string, unknown>;
      }
    | { ok: false; status: 400; code: InferenceProxyErrorCode; message: string };

/**
 * Pure request validation and upstream-body construction: checks the
 * caller's model/messages shape, resolves the model against the catalog,
 * and builds the upstream body (routing fields stripped, streaming usage
 * requested). Never touches the response; the handler sends failures.
 */
export function validateCatalogRequest(
    callerBody: Record<string, unknown> | undefined,
): ValidateCatalogRequestResult {
    if (
        !callerBody ||
        typeof callerBody.model !== 'string' ||
        callerBody.model.length === 0 ||
        callerBody.messages === undefined ||
        callerBody.messages === null
    ) {
        return { ok: false, status: 400, code: 'invalid_request', message: 'Invalid request.' };
    }
    const model = callerBody.model;
    const catalogModel = resolveCatalogModel(model);
    if (!catalogModel) {
        return {
            ok: false,
            status: 400,
            code: 'model_not_in_catalog',
            message: 'Model not in catalog.',
        };
    }

    const stream = callerBody.stream === true;
    const upstreamBody: Record<string, unknown> = {
        ...callerBody,
        model: catalogModel.upstreamId,
        stream,
    };
    // Catalog allowlist pins routing; caller-supplied fallback/routing
    // fields are not forwarded.
    delete upstreamBody.models;
    delete upstreamBody.provider;
    if (stream) {
        const callerStreamOptions = isRecord(callerBody.stream_options)
            ? callerBody.stream_options
            : {};
        upstreamBody.stream_options = { ...callerStreamOptions, include_usage: true };
    }

    return { ok: true, model, catalogModel, stream, upstreamBody };
}

export type CallUpstreamOutcome =
    | { kind: 'response'; response: Response }
    | { kind: 'key_not_provisioned' }
    | { kind: 'disconnected' };

interface CallUpstreamWithRetryParams {
    upstreamKey: UpstreamKeyResolver;
    upstreamFetch: typeof fetch;
    uid: string;
    serializedUpstreamBody: string;
    signal: AbortSignal;
    isDisconnected: () => boolean;
}

/**
 * Resolves the caller's key and calls upstream, retrying exactly once with
 * a force-refreshed key when a cached key is rejected with 401/403 (the
 * cached secret may be stale after rotation). A cached-key rejection's
 * body is cancelled best-effort before the retry. Never touches the
 * response: key-not-provisioned and disconnect-aware failures return as
 * discriminated outcomes for the handler to map; unexpected errors throw.
 */
async function callUpstreamWithRetry(
    params: CallUpstreamWithRetryParams,
): Promise<CallUpstreamOutcome> {
    const resolveKey = async (
        forceRefresh: boolean,
    ): Promise<ResolvedUpstreamKey | undefined> => {
        try {
            return await params.upstreamKey(
                params.uid,
                forceRefresh ? { forceRefresh: true } : undefined,
            );
        } catch (error) {
            if (
                error instanceof KeyNotProvisionedError ||
                httpErrorCode(error) === 'key_not_provisioned'
            ) {
                return undefined;
            }
            throw error;
        }
    };

    const callUpstream = (rawKey: string): Promise<Response> =>
        params.upstreamFetch(OPENROUTER_CHAT_COMPLETIONS_URL, {
            method: 'POST',
            headers: {
                Authorization: `Bearer ${rawKey}`,
                'Content-Type': 'application/json',
            },
            body: params.serializedUpstreamBody,
            signal: params.signal,
        });

    const initialKey = await resolveKey(false);
    if (!initialKey) {
        return { kind: 'key_not_provisioned' };
    }

    let upstreamResponse: Response;
    try {
        upstreamResponse = await callUpstream(initialKey.rawKey);
    } catch (error) {
        if (params.isDisconnected() || params.signal.aborted) {
            return { kind: 'disconnected' };
        }
        throw error;
    }
    if (
        (upstreamResponse.status === 401 || upstreamResponse.status === 403) &&
        initialKey.fromCache
    ) {
        try {
            await upstreamResponse.body?.cancel();
        } catch {
            // Discarding the rejected attempt's body is best-effort.
        }
        const freshKey = await resolveKey(true);
        if (!freshKey) {
            return { kind: 'key_not_provisioned' };
        }
        try {
            upstreamResponse = await callUpstream(freshKey.rawKey);
        } catch (error) {
            if (params.isDisconnected() || params.signal.aborted) {
                return { kind: 'disconnected' };
            }
            throw error;
        }
    }
    return { kind: 'response', response: upstreamResponse };
}

/**
 * Pure inference proxy handler: method/auth/entitlement/rate-limit gates,
 * catalog resolution, usage reserve, per-user key resolution, then a
 * streaming or buffered forward to OpenRouter. The guarded fireUsage path
 * fires `onUsage` (log parity) and settles the reservation exactly once on
 * every 2xx path; pre-generation exits release the hold instead.
 */
export async function handleInferenceProxyRequest(
    req: InferenceProxyRequestLike,
    res: InferenceProxyResponseLike,
    deps: InferenceProxyDeps,
): Promise<void> {
    const startedAt = deps.nowMs();
    let uid = '';
    let model = '';
    let usageFired = false;
    let clientDisconnected = false;
    let streamCompleted = false;
    let reservation: { reservationId: string; periodKey: string } | undefined;
    let reservationReleased = false;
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
            logger.warn('inference proxy: usage release failed', {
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
        if (usageFired) {
            return;
        }
        usageFired = true;
        try {
            await deps.onUsage({
                uid,
                model,
                usage,
                latencyMs: Math.max(0, deps.nowMs() - startedAt),
                outcome,
            });
        } catch {
            logger.warn('inference proxy: usage recorder failed', { uid });
        }
        if (!reservation) {
            return;
        }
        try {
            const cost = usage?.cost;
            const actualMicroUsd =
                typeof cost === 'number' && Number.isFinite(cost)
                    ? usdToMicro(Math.max(0, cost))
                    : undefined;
            if (outcome === 'completed' && actualMicroUsd === undefined) {
                // Cost was incurred; settle at the estimate rather than 0.
                logger.warn(
                    'inference proxy: completed usage without numeric cost; settling at estimate',
                    { uid, reservationId: reservation.reservationId },
                );
            }
            const tokens: {
                inputTokens?: number;
                outputTokens?: number;
                reasoningTokens?: number;
            } = {};
            if (usage) {
                if (typeof usage.prompt_tokens === 'number') {
                    tokens.inputTokens = usage.prompt_tokens;
                }
                if (typeof usage.completion_tokens === 'number') {
                    tokens.outputTokens = usage.completion_tokens;
                }
                const details = usage.completion_tokens_details;
                if (
                    isRecord(details) &&
                    typeof details.reasoning_tokens === 'number'
                ) {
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
            // The reaper converts the orphaned hold at its estimate; that
            // is the designed recovery. The client response must not fail
            // because settlement failed after bytes flowed.
            logger.error('inference proxy: usage settle failed; reaper will convert orphaned hold', {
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
    // Response close only: on Gen2/Express, req "close" can fire as soon as
    // the JSON body is consumed (Firebase pre-parses it), which would abort
    // every streaming request at start. res "close" is the reliable
    // client-gone signal; streamCompleted/usageFired guards make the
    // post-end close harmless.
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
        if (!gate.ok) {
            if (gate.code === 'unauthenticated') {
                sendError(res, 401, 'unauthenticated', 'User must be logged in to use inference.');
            } else if (gate.code === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                sendError(
                    res,
                    429,
                    'rate_limited',
                    'Inference rate limit exceeded. Please try again later.',
                );
            }
            return;
        }
        uid = gate.uid;

        const callerBody = parseRequestJson(req);
        const validated = validateCatalogRequest(callerBody);
        if (!validated.ok) {
            sendError(res, validated.status, validated.code, validated.message);
            return;
        }
        model = validated.model;

        const estimatedMicroUsd = estimateTokensRequestMicroUsd({
            model: validated.catalogModel,
            messages: callerBody?.messages,
            maxCompletionTokens: callerBody?.max_completion_tokens,
            maxTokens: callerBody?.max_tokens,
            reasoningMaxTokens: isRecord(callerBody?.reasoning)
                ? callerBody.reasoning.max_tokens
                : undefined,
            n: callerBody?.n,
            tools: callerBody?.tools,
            toolChoice: callerBody?.tool_choice,
            responseFormat: callerBody?.response_format,
        });
        let reserveResult;
        try {
            reserveResult = await deps.usageMeter.reserveTokens({
                uid,
                model: validated.model,
                estimatedMicroUsd,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('inference proxy: usage reserve failed', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        if (!reserveResult.ok) {
            sendError(res, 402, 'allowance_exhausted', 'Monthly inference allowance exhausted.');
            return;
        }
        reservation = {
            reservationId: reserveResult.reservationId,
            periodKey: reserveResult.periodKey,
        };

        const upstreamOutcome = await callUpstreamWithRetry({
            upstreamKey: deps.upstreamKey,
            upstreamFetch: deps.upstreamFetch,
            uid,
            serializedUpstreamBody: JSON.stringify(validated.upstreamBody),
            signal: controller.signal,
            isDisconnected: () => clientDisconnected,
        });
        if (upstreamOutcome.kind === 'key_not_provisioned') {
            await releaseReservation('key_not_provisioned');
            sendError(res, 403, 'key_not_provisioned', 'Inference key not provisioned.');
            return;
        }
        if (upstreamOutcome.kind === 'disconnected') {
            await releaseReservation('disconnected_before_upstream_response');
            return;
        }
        const upstream = upstreamOutcome.response;

        if (upstream.status < 200 || upstream.status >= 300) {
            await releaseReservation('upstream_error');
            const bodyText = await upstream.text();
            logger.warn('inference proxy: upstream error', { uid, model, status: upstream.status });
            sendError(res, upstream.status, 'upstream_error', upstreamErrorMessage(bodyText));
            return;
        }

        if (validated.stream) {
            await streamUpstreamResponse(upstream, res, {
                fireUsage,
                isDisconnected: () => clientDisconnected,
                markStreamCompleted: () => {
                    streamCompleted = true;
                },
            });
            return;
        }

        await forwardBuffered(upstream, res, {
            fireUsage,
            isDisconnected: () => clientDisconnected,
            isAborted: () => controller.signal.aborted,
        });
    } catch (error) {
        // Best-effort release; the reaper is the backstop if this fails.
        await releaseReservation('unexpected_error');
        if (clientDisconnected || controller.signal.aborted || res.headersSent) {
            return;
        }
        logger.warn('inference proxy: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

interface BufferedForwardingHooks {
    fireUsage: (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ) => Promise<void>;
    isDisconnected: () => boolean;
    isAborted: () => boolean;
}

async function forwardBuffered(
    upstream: Response,
    res: InferenceProxyResponseLike,
    hooks: BufferedForwardingHooks,
): Promise<void> {
    let responseText: string;
    try {
        responseText = await upstream.text();
    } catch (error) {
        await hooks.fireUsage('aborted', undefined);
        if (hooks.isDisconnected() || hooks.isAborted()) {
            return;
        }
        throw error;
    }
    let parsed: unknown;
    try {
        parsed = JSON.parse(responseText);
    } catch {
        await hooks.fireUsage('completed', undefined);
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    const usage = isRecord(parsed) && isRecord(parsed.usage) ? parsed.usage : undefined;
    await hooks.fireUsage('completed', usage);
    if (!res.headersSent && !hooks.isDisconnected()) {
        res.status(upstream.status).json(parsed);
    }
}

interface StreamForwardingHooks {
    fireUsage: (
        outcome: 'completed' | 'aborted',
        usage?: Record<string, unknown>,
    ) => Promise<void>;
    isDisconnected: () => boolean;
    markStreamCompleted: () => void;
}

async function streamUpstreamResponse(
    upstream: Response,
    res: InferenceProxyResponseLike,
    hooks: StreamForwardingHooks,
): Promise<void> {
    const extractor = new SseUsageExtractor();
    res.writeHead(200, {
        'Content-Type': 'text/event-stream',
        'Cache-Control': 'no-cache',
    });

    if (!upstream.body) {
        hooks.markStreamCompleted();
        await hooks.fireUsage('completed', extractor.usage);
        res.end();
        return;
    }

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder();
    let drainResolve: (() => void) | undefined;
    const wakeOnDrain = (): void => {
        const resolve = drainResolve;
        drainResolve = undefined;
        resolve?.();
    };
    res.on('drain', wakeOnDrain);
    res.on('close', wakeOnDrain);
    res.on('error', wakeOnDrain);
    const waitForDrain = (): Promise<void> =>
        new Promise<void>((resolve) => {
            drainResolve = resolve;
        });
    let readerFailed = false;
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (value && value.byteLength > 0) {
                extractor.feed(decoder.decode(value, { stream: true }));
                if (!hooks.isDisconnected()) {
                    const canContinue = res.write(value);
                    if (!canContinue) {
                        await waitForDrain();
                    }
                }
            }
            if (hooks.isDisconnected()) {
                break;
            }
        }
    } catch {
        readerFailed = true;
    }
    const tail = decoder.decode();
    if (tail.length > 0) {
        extractor.feed(tail);
    }
    extractor.flush();

    if (readerFailed || hooks.isDisconnected()) {
        await hooks.fireUsage('aborted', extractor.usage);
        res.end();
        return;
    }
    hooks.markStreamCompleted();
    await hooks.fireUsage('completed', extractor.usage);
    res.end();
}

let defaultUpstreamKeyResolver: UpstreamKeyResolver | undefined;

function getDefaultUpstreamKeyResolver(): UpstreamKeyResolver {
    if (!defaultUpstreamKeyResolver) {
        defaultUpstreamKeyResolver = createDefaultUpstreamKeyResolver({
            repo: createFirestoreKeyProvisioningRepository(admin.firestore()),
            secretStore: createSecretManagerUserKeyStore({
                projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
            }),
        });
    }
    return defaultUpstreamKeyResolver;
}

function defaultInferenceProxyDeps(): InferenceProxyDeps {
    return {
        // Revocation-checked (the `true` argument), aligned with cacGateway
        // (ENC-1041): a revoked token must not spend against the ledger.
        verifyIdToken: async (idToken) => {
            const decoded = await admin.auth().verifyIdToken(idToken, true);
            return { uid: decoded.uid };
        },
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        upstreamKey: getDefaultUpstreamKeyResolver(),
        upstreamFetch: fetch,
        onUsage: defaultOnUsage,
        usageMeter: getDefaultUsageMeter(),
        nowMs: () => Date.now(),
    };
}

export const inferenceProxy = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        timeoutSeconds: 900,
        serviceAccount: PROXY_SERVICE_ACCOUNT,
    },
    async (req, res) => {
        await handleInferenceProxyRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            defaultInferenceProxyDeps(),
        );
    },
);
