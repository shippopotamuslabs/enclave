import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import { parseBearerToken } from '../telemetry/otelProxy';
import { resolveCatalogModel } from './catalog';
import { createFirestoreKeyProvisioningRepository, KeyProvisioningRepository } from './keyProvisioning';
import { createSecretManagerUserKeyStore, UserKeySecretStore } from './userKeyStore';

/**
 * ENC-740: authenticated per-user-key inference proxy.
 *
 * The app POSTs an OpenAI-shaped chat completion request with its Firebase
 * ID token. The function verifies the token, asserts entitlement, rate
 * limits per user, resolves the model against the server catalog, reads the
 * caller's own OpenRouter key from Secret Manager (never a shared key, and
 * the Management key is never attached to this function), and forwards the
 * request — streaming SSE chunks through incrementally. Usage is retained
 * only as structured logs here; settlement is the ENC-741 seam
 * (`deps.onUsage`), not a ledger write in this module.
 */

export const PROXY_SERVICE_ACCOUNT =
    'enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com';

// Frozen error vocabulary: every non-2xx body is exactly {error:{code,message}}.
// allowance_exhausted (402) is contracted for ENC-741 and deliberately not
// emitted by this ticket.
export const INFERENCE_PROXY_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'key_not_provisioned',
    'rate_limited',
    'invalid_request',
    'model_not_in_catalog',
    'method_not_allowed',
    'upstream_error',
    'internal',
    'allowance_exhausted',
] as const;
export type InferenceProxyErrorCode = (typeof INFERENCE_PROXY_ERROR_CODES)[number];

const OPENROUTER_CHAT_COMPLETIONS_URL = 'https://openrouter.ai/api/v1/chat/completions';
const UPSTREAM_ERROR_MESSAGE = 'Upstream provider error.';

export type InferenceProvider = 'openrouter';

export interface ResolvedUpstreamKey {
    rawKey: string;
    fromCache: boolean;
}

export interface UpstreamKeyOptions {
    forceRefresh?: boolean;
}

export type UpstreamKeyResolver = (
    uid: string,
    provider: InferenceProvider,
    options?: UpstreamKeyOptions,
) => Promise<ResolvedUpstreamKey>;

export class KeyNotProvisionedError extends Error {
    readonly code: InferenceProxyErrorCode = 'key_not_provisioned';

    constructor() {
        super('Inference key not provisioned.');
        this.name = 'KeyNotProvisionedError';
    }
}

export interface InferenceUsageEvent {
    uid: string;
    model: string;
    usage?: Record<string, unknown>;
    latencyMs: number;
    outcome: 'completed' | 'aborted';
}

export interface InferenceProxyRequestLike {
    method?: string;
    headers: { authorization?: string | string[] };
    body?: unknown;
    rawBody?: unknown;
}

export interface InferenceProxyResponseLike {
    status(code: number): InferenceProxyResponseLike;
    json(body: unknown): void;
    set?(name: string, value: string): void;
    writeHead?(status: number, headers: Record<string, string>): void;
    write?(chunk: Uint8Array | string): boolean;
    end?(): void;
    on?: (event: string, listener: (...args: unknown[]) => void) => void;
    headersSent?: boolean;
}

export interface InferenceProxyDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    upstreamKey: UpstreamKeyResolver;
    upstreamFetch: typeof fetch;
    onUsage: (event: InferenceUsageEvent) => void | Promise<void>;
    nowMs: () => number;
}

/**
 * Default per-user key resolver: metadata is read on every call (revoke and
 * rotation propagate immediately); only the Secret Manager fetch is skipped
 * while the instance-memory cache still matches the metadata keyHash.
 * `forceRefresh` evicts that cache entry and re-reads the secret.
 */
export function createDefaultUpstreamKeyResolver(deps: {
    repo: KeyProvisioningRepository;
    secretStore: UserKeySecretStore;
}): UpstreamKeyResolver {
    const cache = new Map<string, { keyHash: string; rawKey: string }>();
    return async (uid, _provider, options) => {
        const metadata = await deps.repo.get(uid);
        if (!metadata || metadata.status !== 'active') {
            throw new KeyNotProvisionedError();
        }
        const cached = cache.get(uid);
        if (!options?.forceRefresh && cached && cached.keyHash === metadata.keyHash) {
            return { rawKey: cached.rawKey, fromCache: true };
        }
        const rawKey = await deps.secretStore.get(uid, metadata.keyHash);
        if (rawKey === undefined) {
            cache.delete(uid);
            logger.warn('inference proxy: provisioned key secret missing', { uid });
            throw new Error('Upstream key unavailable.');
        }
        cache.set(uid, { keyHash: metadata.keyHash, rawKey });
        return { rawKey, fromCache: false };
    };
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function errorCodeOf(error: unknown): string | undefined {
    return (error as { code?: string } | null | undefined)?.code;
}

function sendError(
    res: InferenceProxyResponseLike,
    status: number,
    code: InferenceProxyErrorCode,
    message: string,
): void {
    if (res.headersSent) {
        return;
    }
    res.status(status).json({ error: { code, message } });
}

function parseRequestJson(req: InferenceProxyRequestLike): Record<string, unknown> | undefined {
    const raw = Buffer.isBuffer(req.rawBody)
        ? req.rawBody
        : Buffer.isBuffer(req.body)
          ? req.body
          : null;
    if (raw) {
        try {
            const parsed: unknown = JSON.parse(raw.toString('utf8'));
            return isRecord(parsed) ? parsed : undefined;
        } catch {
            return undefined;
        }
    }
    if (typeof req.body === 'string') {
        try {
            const parsed: unknown = JSON.parse(req.body);
            return isRecord(parsed) ? parsed : undefined;
        } catch {
            return undefined;
        }
    }
    return isRecord(req.body) ? req.body : undefined;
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

/**
 * Incremental SSE usage extractor: consumes decoded text as it arrives,
 * splits on newlines, parses `data:` lines (ignoring `[DONE]` and
 * unparseable lines), and retains the last object carrying a usage field.
 */
class SseUsageExtractor {
    usage?: Record<string, unknown>;
    private buffer = '';

    feed(text: string): void {
        this.buffer += text;
        let newline = this.buffer.indexOf('\n');
        while (newline >= 0) {
            this.processLine(this.buffer.slice(0, newline));
            this.buffer = this.buffer.slice(newline + 1);
            newline = this.buffer.indexOf('\n');
        }
    }

    flush(): void {
        if (this.buffer.length > 0) {
            this.processLine(this.buffer);
            this.buffer = '';
        }
    }

    private processLine(line: string): void {
        const trimmed = line.trim();
        if (!trimmed.startsWith('data:')) {
            return;
        }
        const payload = trimmed.slice('data:'.length).trim();
        if (payload === '[DONE]' || payload.length === 0) {
            return;
        }
        let parsed: unknown;
        try {
            parsed = JSON.parse(payload);
        } catch {
            return;
        }
        if (isRecord(parsed) && isRecord(parsed.usage)) {
            this.usage = parsed.usage;
        }
    }
}

function defaultOnUsage(event: InferenceUsageEvent): void {
    const fields: Record<string, unknown> = {
        uid: event.uid,
        model: event.model,
        latencyMs: event.latencyMs,
        outcome: event.outcome,
    };
    if (event.usage) {
        if (typeof event.usage.prompt_tokens === 'number') {
            fields.promptTokens = event.usage.prompt_tokens;
        }
        if (typeof event.usage.completion_tokens === 'number') {
            fields.completionTokens = event.usage.completion_tokens;
        }
        if (typeof event.usage.total_tokens === 'number') {
            fields.totalTokens = event.usage.total_tokens;
        }
        if (typeof event.usage.cost === 'number') {
            fields.cost = event.usage.cost;
        }
    }
    logger.info('inference proxy: usage', fields);
}

/**
 * Pure inference proxy handler: method/auth/entitlement/rate-limit gates,
 * catalog resolution, per-user key resolution, then a streaming or
 * buffered forward to OpenRouter. `onUsage` fires exactly once on every
 * 2xx path and never on pre-upstream rejections or upstream non-2xx.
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
    const controller = new AbortController();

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
    res.on?.('close', onDisconnect);
    res.on?.('error', onDisconnect);

    try {
        if (req.method !== 'POST') {
            sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
            return;
        }

        const authorization = Array.isArray(req.headers.authorization)
            ? req.headers.authorization[0]
            : req.headers.authorization;
        const idToken = parseBearerToken(authorization);
        if (idToken === null) {
            sendError(res, 401, 'unauthenticated', 'User must be logged in to use inference.');
            return;
        }
        try {
            uid = (await deps.verifyIdToken(idToken)).uid;
        } catch {
            sendError(res, 401, 'unauthenticated', 'User must be logged in to use inference.');
            return;
        }

        try {
            await deps.assertEntitled(uid);
        } catch (error) {
            if (errorCodeOf(error) === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
                return;
            }
            throw error;
        }

        try {
            await deps.rateLimiter.assertAndRecord(uid, INFERENCE_PROXY_RATE_LIMIT, deps.nowMs());
        } catch (error) {
            if (errorCodeOf(error) === 'resource-exhausted') {
                sendError(
                    res,
                    429,
                    'rate_limited',
                    'Inference rate limit exceeded. Please try again later.',
                );
                return;
            }
            throw error;
        }

        const callerBody = parseRequestJson(req);
        if (
            !callerBody ||
            typeof callerBody.model !== 'string' ||
            callerBody.model.length === 0 ||
            callerBody.messages === undefined ||
            callerBody.messages === null
        ) {
            sendError(res, 400, 'invalid_request', 'Invalid request.');
            return;
        }
        model = callerBody.model;
        const catalogModel = resolveCatalogModel(model);
        if (!catalogModel) {
            sendError(res, 400, 'model_not_in_catalog', 'Model not in catalog.');
            return;
        }

        const stream = callerBody.stream === true;
        const upstreamBody: Record<string, unknown> = {
            ...callerBody,
            model: catalogModel.upstreamId,
            stream,
        };
        if (stream) {
            const callerStreamOptions = isRecord(callerBody.stream_options)
                ? callerBody.stream_options
                : {};
            upstreamBody.stream_options = { ...callerStreamOptions, include_usage: true };
        }

        let resolvedKey: ResolvedUpstreamKey;
        try {
            resolvedKey = await deps.upstreamKey(uid, 'openrouter');
        } catch (error) {
            if (error instanceof KeyNotProvisionedError || errorCodeOf(error) === 'key_not_provisioned') {
                sendError(res, 403, 'key_not_provisioned', 'Inference key not provisioned.');
                return;
            }
            throw error;
        }

        const callUpstream = (rawKey: string): Promise<Response> =>
            deps.upstreamFetch(OPENROUTER_CHAT_COMPLETIONS_URL, {
                method: 'POST',
                headers: {
                    Authorization: `Bearer ${rawKey}`,
                    'Content-Type': 'application/json',
                },
                body: JSON.stringify(upstreamBody),
                signal: controller.signal,
            });

        let upstream: Response;
        try {
            upstream = await callUpstream(resolvedKey.rawKey);
        } catch (error) {
            if (clientDisconnected || controller.signal.aborted) {
                return;
            }
            throw error;
        }

        // A cached key rejected by upstream may be stale (rotated since it
        // was cached): evict, re-resolve fresh, and retry exactly once —
        // only before any response bytes have been written.
        if ((upstream.status === 401 || upstream.status === 403) && resolvedKey.fromCache) {
            try {
                await upstream.body?.cancel();
            } catch {
                // Discarding the rejected attempt's body is best-effort.
            }
            let freshKey: ResolvedUpstreamKey;
            try {
                freshKey = await deps.upstreamKey(uid, 'openrouter', { forceRefresh: true });
            } catch (error) {
                if (
                    error instanceof KeyNotProvisionedError ||
                    errorCodeOf(error) === 'key_not_provisioned'
                ) {
                    sendError(res, 403, 'key_not_provisioned', 'Inference key not provisioned.');
                    return;
                }
                throw error;
            }
            resolvedKey = freshKey;
            try {
                upstream = await callUpstream(resolvedKey.rawKey);
            } catch (error) {
                if (clientDisconnected || controller.signal.aborted) {
                    return;
                }
                throw error;
            }
        }

        if (upstream.status < 200 || upstream.status >= 300) {
            const bodyText = await upstream.text();
            logger.warn('inference proxy: upstream error', { uid, model, status: upstream.status });
            sendError(res, upstream.status, 'upstream_error', upstreamErrorMessage(bodyText));
            return;
        }

        if (stream) {
            await streamUpstreamResponse(upstream, res, {
                fireUsage,
                isDisconnected: () => clientDisconnected,
                markStreamCompleted: () => {
                    streamCompleted = true;
                },
            });
            return;
        }

        const responseText = await upstream.text();
        let parsed: unknown;
        try {
            parsed = JSON.parse(responseText);
        } catch {
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        const usage = isRecord(parsed) && isRecord(parsed.usage) ? parsed.usage : undefined;
        await fireUsage('completed', usage);
        if (!res.headersSent && !clientDisconnected) {
            res.status(upstream.status).json(parsed);
        }
    } catch (error) {
        if (clientDisconnected || controller.signal.aborted || res.headersSent) {
            return;
        }
        logger.warn('inference proxy: unexpected error', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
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
    if (typeof res.writeHead === 'function') {
        res.writeHead(200, {
            'Content-Type': 'text/event-stream',
            'Cache-Control': 'no-cache',
        });
    } else {
        res.status(200);
        res.set?.('Content-Type', 'text/event-stream');
        res.set?.('Cache-Control', 'no-cache');
    }

    if (!upstream.body) {
        hooks.markStreamCompleted();
        await hooks.fireUsage('completed', extractor.usage);
        res.end?.();
        return;
    }

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder();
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
                    res.write?.(value);
                }
            }
            if (hooks.isDisconnected()) {
                break;
            }
        }
    } catch {
        readerFailed = true;
    }
    extractor.flush();

    if (readerFailed || hooks.isDisconnected()) {
        await hooks.fireUsage('aborted', extractor.usage);
        res.end?.();
        return;
    }
    hooks.markStreamCompleted();
    await hooks.fireUsage('completed', extractor.usage);
    res.end?.();
}

let defaultUpstreamKeyResolver: UpstreamKeyResolver | undefined;

function getDefaultUpstreamKeyResolver(): UpstreamKeyResolver {
    if (!defaultUpstreamKeyResolver) {
        defaultUpstreamKeyResolver = createDefaultUpstreamKeyResolver({
            repo: createFirestoreKeyProvisioningRepository(admin.firestore()),
            secretStore: createSecretManagerUserKeyStore({
                projectId: process.env.GCLOUD_PROJECT ?? '',
            }),
        });
    }
    return defaultUpstreamKeyResolver;
}

function defaultInferenceProxyDeps(): InferenceProxyDeps {
    return {
        verifyIdToken: async (idToken) => {
            const decoded = await admin.auth().verifyIdToken(idToken);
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
