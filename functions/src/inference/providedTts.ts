import { randomUUID } from 'node:crypto';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import {
    assertUserEntitled,
    EntitlementDocs,
    getEntitlementDocs,
} from '../entitlement/assertEntitled';
import {
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    runHttpProxyGate,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';
import { UsageLedgerRepository } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';
import { resolveUsagePeriod, USAGE_HOLD_TTL_MS } from './usageMeter';

/**
 * ENC-1158: Provided streaming cloud TTS through the proxy.
 *
 * User-authed HTTPS endpoint mirroring the Android BYOK OpenAI TTS
 * clients (`OpenAiTtsService` batch MP3, `OpenAiStreamingTtsService`
 * PCM, `OpenAiMediaStreamService` MP3 stream) so a signed-in user can
 * pick "Provided" as the TTS provider and read aloud without a
 * per-user OpenAI key. Local/no-assignment read-aloud is untouched;
 * Provided is an explicit assignment the user picks in settings.
 *
 * Gate order mirrors `inferenceProxy` / `providedSearch`:
 * revocation-checked ID token (401) -> entitlement (403
 * entitlement_required) -> shared proxy rate-limit bucket (429) ->
 * request validation (400) -> server-secret presence (503
 * tts_not_configured, no charge) -> allowance reserve against the
 * shared pool (402 allowance_exhausted when the reserve fails,
 * before upstream). The upstream call runs only after a successful
 * reserve.
 *
 * Streaming/settlement rule: audio bytes are piped to the caller as
 * they arrive (never buffered whole server-side). A stream that
 * completes settles the fixed per-call Compute charge. A failure
 * before the first byte (upstream unreachable, upstream error
 * status, client gone) releases the hold with no charge — never
 * charge for pre-first-byte failures. A failure after bytes have
 * flowed (mid-stream upstream error or client disconnect) settles
 * at the same fixed charge with outcome `aborted`: the upstream
 * has already metered those bytes, so the pool pays for what was
 * delivered. Settlement happens exactly once per call.
 *
 * The provider key is a Gen 2 secret held server-side only; it is
 * never logged and never echoed (upstream error bodies are
 * dropped). Synthesized text is never logged. The secret value is
 * a placeholder until it is created and filled in GCP Secret
 * Manager (Sean, 2026-12-22 direction).
 */
const openAiApiKey = defineSecret('OPENAI_API_KEY');

export const OPENAI_API_KEY_SECRET = openAiApiKey;

/**
 * Fixed per-call charge against the shared allowance pool, in
 * micro-USD, kind `compute`. Placeholder near OpenAI `tts-1` list
 * pricing ($15 / 1M characters ≈ $0.015 per 1,000 characters);
 * retune when real provider pricing is confirmed. A $20 monthly
 * allowance therefore covers roughly 1,300 TTS calls.
 */
export const PROVIDED_TTS_COST_MICRO_USD = 15_000;

/** Ledger model label for Provided TTS reservations. */
export const PROVIDED_TTS_MODEL = 'provided-tts';

const OPENAI_SPEECH_URL = 'https://api.openai.com/v1/audio/speech';

/** Mirrors `TtsVoices.openAiVoices` on Android; keep in lockstep. */
export const PROVIDED_TTS_VOICE_ALLOWLIST: readonly string[] = [
    'alloy',
    'echo',
    'fable',
    'onyx',
    'nova',
    'shimmer',
];

/** Upstream models the proxy will call; anything else is a 400. */
export const PROVIDED_TTS_MODEL_ALLOWLIST: readonly string[] = ['tts-1', 'tts-1-hd'];

/** Response formats the Android TTS seams consume (MP3 media, PCM streaming). */
export const PROVIDED_TTS_FORMAT_ALLOWLIST: readonly string[] = ['mp3', 'pcm'];

export const PROVIDED_TTS_DEFAULT_VOICE = 'alloy';
export const PROVIDED_TTS_DEFAULT_MODEL = 'tts-1';
export const PROVIDED_TTS_DEFAULT_FORMAT = 'mp3';

/** OpenAI speech-input cap; also bounds the per-call charge rationale. */
const MAX_TEXT_CHARS = 4096;

interface ValidatedTtsParams {
    text: string;
    voice: string;
    model: string;
    responseFormat: string;
}

export interface ProvidedTtsDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    repo: Pick<UsageLedgerRepository, 'reserve' | 'settle' | 'release'>;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    upstreamFetch: typeof fetch;
    getSecret: () => string | undefined;
    nowMs: () => number;
    newReservationId: () => string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRequestJson(
    req: HttpProxyRequestLike,
): Record<string, unknown> | undefined {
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

function validateTtsParams(
    body: Record<string, unknown> | undefined,
): ValidatedTtsParams | undefined {
    const text = body?.input ?? body?.text;
    if (
        typeof text !== 'string' ||
        text.trim().length === 0 ||
        text.length > MAX_TEXT_CHARS
    ) {
        return undefined;
    }
    const voice = body?.voice ?? PROVIDED_TTS_DEFAULT_VOICE;
    if (typeof voice !== 'string' || !PROVIDED_TTS_VOICE_ALLOWLIST.includes(voice)) {
        return undefined;
    }
    const model = body?.model ?? PROVIDED_TTS_DEFAULT_MODEL;
    if (typeof model !== 'string' || !PROVIDED_TTS_MODEL_ALLOWLIST.includes(model)) {
        return undefined;
    }
    const responseFormat = body?.response_format ?? PROVIDED_TTS_DEFAULT_FORMAT;
    if (
        typeof responseFormat !== 'string' ||
        !PROVIDED_TTS_FORMAT_ALLOWLIST.includes(responseFormat)
    ) {
        return undefined;
    }
    return { text, voice, model, responseFormat };
}

type ProvidedTtsReserveResult =
    | { ok: true; reservationId: string; periodKey: string }
    | { ok: false };

export async function handleProvidedTtsRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedTtsDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }

    let uid: string;
    try {
        const gate = await runHttpProxyGate({
            authorization: req.headers.authorization,
            verifyIdToken: deps.verifyIdToken,
            assertEntitled: deps.assertEntitled,
            rateLimiter: deps.rateLimiter,
            nowMs: deps.nowMs,
        });
        if (!gate.ok) {
            if (gate.code === 'unauthenticated') {
                sendError(res, 401, 'unauthenticated', 'User must be logged in to use text-to-speech.');
            } else if (gate.code === 'permission-denied') {
                sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
            } else {
                sendError(
                    res,
                    429,
                    'rate_limited',
                    'Text-to-speech rate limit exceeded. Please try again later.',
                );
            }
            return;
        }
        uid = gate.uid;
    } catch {
        logger.error('provided tts: gate failed');
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }

    const params = validateTtsParams(parseRequestJson(req));
    if (params === undefined) {
        sendError(res, 400, 'invalid_request', 'Invalid request.');
        return;
    }

    let secret: string | undefined;
    try {
        secret = deps.getSecret();
    } catch {
        secret = undefined;
    }
    if (secret === undefined || secret.trim().length === 0) {
        // Distinct server-configuration failure: never crash, never
        // charge, and never reach upstream without a provider key.
        logger.error('provided tts: provider secret not configured');
        sendError(res, 503, 'tts_not_configured', 'Text-to-speech is not configured.');
        return;
    }

    const nowMs = deps.nowMs();
    let reservation: ProvidedTtsReserveResult;
    try {
        const docs = await deps.getEntitlementDocs(uid);
        const period = resolveUsagePeriod(docs, nowMs);
        if (!period) {
            // Entitled but no finite allowance period: fail closed
            // like the proxy meter. Never serve unmetered.
            logger.warn('provided tts: allowance unresolved', { uid });
            sendError(res, 500, 'internal', 'Internal error.');
            return;
        }
        const reserveResult = await deps.repo.reserve({
            uid,
            period,
            kind: 'compute',
            model: PROVIDED_TTS_MODEL,
            estimatedMicroUsd: PROVIDED_TTS_COST_MICRO_USD,
            nowMs,
            holdTtlMs: USAGE_HOLD_TTL_MS,
            reservationId: deps.newReservationId(),
        });
        reservation = reserveResult.ok
            ? {
                  ok: true,
                  reservationId: reserveResult.reservationId,
                  periodKey: reserveResult.periodKey,
              }
            : { ok: false };
    } catch {
        logger.error('provided tts: usage reserve failed', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (!reservation.ok) {
        sendError(res, 402, 'allowance_exhausted', 'Monthly allowance exhausted.');
        return;
    }
    const reservationId = reservation.reservationId;
    const periodKey = reservation.periodKey;

    // Exactly-once settlement: the first terminal path wins; later
    // attempts (e.g. close racing a completed stream) are no-ops.
    let settled = false;
    let released = false;
    const settleHold = async (outcome: 'completed' | 'aborted'): Promise<void> => {
        if (settled || released) {
            return;
        }
        settled = true;
        try {
            await deps.repo.settle({
                uid,
                periodKey,
                reservationId,
                actualMicroUsd: PROVIDED_TTS_COST_MICRO_USD,
                outcome,
                nowMs: deps.nowMs(),
            });
        } catch {
            // The reaper converts the orphaned hold at its estimate
            // (the same fixed cost), so the client response must not
            // fail because settlement failed after bytes flowed.
            logger.error('provided tts: usage settle failed; reaper will convert hold', {
                uid,
                reservationId,
            });
        }
    };
    const releaseHold = async (reason: string): Promise<void> => {
        if (settled || released) {
            return;
        }
        released = true;
        try {
            await deps.repo.release({
                uid,
                periodKey,
                reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('provided tts: usage release failed', {
                uid,
                reservationId,
                reason,
            });
        }
    };

    const controller = new AbortController();
    let streamFinished = false;
    res.on('close', () => {
        if (!streamFinished) {
            controller.abort();
        }
    });

    let upstreamResponse: Response;
    try {
        upstreamResponse = await deps.upstreamFetch(OPENAI_SPEECH_URL, {
            method: 'POST',
            headers: {
                Authorization: `Bearer ${secret}`,
                'Content-Type': 'application/json',
            },
            body: JSON.stringify({
                model: params.model,
                input: params.text,
                voice: params.voice,
                response_format: params.responseFormat,
            }),
            signal: controller.signal,
        });
    } catch {
        await releaseHold('upstream_network_error');
        if (!controller.signal.aborted) {
            logger.warn('provided tts: upstream fetch failed', { uid });
            sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        }
        return;
    }

    if (upstreamResponse.status < 200 || upstreamResponse.status >= 300) {
        await releaseHold('upstream_error');
        try {
            await upstreamResponse.body?.cancel();
        } catch {
            // Discarding the rejected body is best-effort.
        }
        // Status only: the upstream body is never echoed or logged.
        logger.warn('provided tts: upstream error', {
            uid,
            status: upstreamResponse.status,
        });
        if (!controller.signal.aborted) {
            sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        }
        return;
    }

    const body = upstreamResponse.body;
    if (body === null) {
        await releaseHold('upstream_empty_body');
        logger.warn('provided tts: upstream empty body', { uid });
        sendError(res, 502, 'upstream_error', 'Upstream provider error.');
        return;
    }

    res.writeHead(200, {
        'Content-Type':
            params.responseFormat === 'pcm'
                ? 'audio/pcm; rate=24000'
                : 'audio/mpeg',
        'Cache-Control': 'no-store',
    });

    const reader = body.getReader();
    let bytesFlowed = 0;
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            if (value.byteLength > 0) {
                bytesFlowed += value.byteLength;
                res.write(Buffer.from(value));
            }
        }
        streamFinished = true;
        await settleHold('completed');
    } catch {
        // Mid-stream rule: bytes already delivered were metered
        // upstream, so settle as aborted; nothing delivered yet
        // means no charge (release).
        if (bytesFlowed > 0) {
            logger.warn('provided tts: mid-stream failure after bytes flowed', {
                uid,
                bytesFlowed,
            });
            await settleHold('aborted');
        } else {
            await releaseHold('midstream_before_first_byte');
        }
    } finally {
        streamFinished = true;
        try {
            reader.releaseLock();
        } catch {
            // Lock release after a failed read is best-effort.
        }
        res.end();
    }
}

function secretValue(secret: ReturnType<typeof defineSecret>): string | undefined {
    try {
        const value = secret.value();
        return value === undefined ? undefined : value;
    } catch {
        return undefined;
    }
}

function defaultProvidedTtsDeps(): ProvidedTtsDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: (uid) => assertUserEntitled(uid),
        rateLimiter: {
            assertAndRecord: (uid, nowMs) =>
                enforceCallableRateLimit(uid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        repo: createFirestoreUsageLedgerRepository(admin.firestore()),
        getEntitlementDocs,
        upstreamFetch: fetch,
        getSecret: () => secretValue(openAiApiKey),
        nowMs: () => Date.now(),
        newReservationId: () => randomUUID(),
    };
}

// Same dedicated identity as providedSearch/providedUsage: this
// endpoint verifies revocation-checked ID tokens
// (roles/firebaseauth.viewer, already granted), reads entitlement
// docs + the usage ledger (roles/datastore.user), and reads its one
// provider secret. The secret-accessor grant lands when the secret
// is created.
export const providedTts = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
        secrets: [openAiApiKey],
    },
    async (req, res) => {
        await handleProvidedTtsRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedTtsDeps(),
        );
    },
);
