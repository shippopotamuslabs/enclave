import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { defineSecret } from 'firebase-functions/params';
import { assertUserEntitled } from '../entitlement/assertEntitled';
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
import { getDefaultUsageMeter, UsageMeter } from './usageMeter';

/**
 * ENC-1157: one-shot provided cloud transcription. The app POSTs one
 * buffered utterance as raw audio bytes (WAV); this endpoint runs the
 * proxy gates (revocation-checked token -> entitlement -> rate limit),
 * reserves Compute-kind usage at a fixed placeholder estimate, forwards
 * the audio once to the server-held-key upstream, then settles on
 * success or releases + 502 on upstream failure. Audio bytes are never
 * persisted or logged; only status/outcome metadata is.
 *
 * Gates in order: method/size/content-type (400) -> token (401) ->
 * entitlement (403) -> rate limit (429) -> secret configured (503, no
 * charge) -> reserve (402 before upstream) -> upstream -> settle /
 * release+502.
 */
export const providedTranscriptionApiKey = defineSecret('OPENAI_API_KEY');

const OPENAI_TRANSCRIPTIONS_URL = 'https://api.openai.com/v1/audio/transcriptions';
const UPSTREAM_MODEL = 'whisper-1';
// whisper-1 list price placeholder: $0.006/minute = 100 micro-USD/second.
export const TRANSCRIPTION_MICRO_USD_PER_SECOND = 100;
// Fixed placeholder reserve: one minute of audio, settled down to the
// upstream-reported duration on success.
export const TRANSCRIPTION_RESERVE_MICRO_USD = 6_000;
export const MAX_AUDIO_BYTES = 25 * 1024 * 1024;
const UPSTREAM_FILENAME = 'utterance.wav';

export interface ProvidedTranscriptionUpstreamResult {
    text: string;
    language?: string;
    durationSeconds?: number;
}

export interface ProvidedTranscriptionDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: {
        assertAndRecord(uid: string, nowMs: number): Promise<void>;
    };
    usageMeter: UsageMeter;
    getApiKey: () => string | undefined;
    upstreamFetch: typeof fetch;
    nowMs: () => number;
}

export function transcriptionCostMicroUsd(durationSeconds: number | undefined): number {
    if (durationSeconds === undefined || !Number.isFinite(durationSeconds) || durationSeconds <= 0) {
        return TRANSCRIPTION_RESERVE_MICRO_USD;
    }
    return Math.ceil(durationSeconds) * TRANSCRIPTION_MICRO_USD_PER_SECOND;
}

function isAcceptableAudioContentType(contentType: string | undefined): boolean {
    if (!contentType) {
        return false;
    }
    const mediaType = contentType.split(';')[0].trim().toLowerCase();
    return mediaType.startsWith('audio/') || mediaType === 'application/octet-stream';
}

export async function handleProvidedTranscriptionRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedTranscriptionDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const audio = rawBodyFromRequest(req);
    const contentTypeHeader = req.headers['content-type'];
    const contentType = Array.isArray(contentTypeHeader) ? contentTypeHeader[0] : contentTypeHeader;
    if (audio.byteLength === 0 || audio.byteLength > MAX_AUDIO_BYTES || !isAcceptableAudioContentType(contentType)) {
        sendError(res, 400, 'invalid_audio', 'Audio body is missing, oversized, or has an unsupported content type.');
        return;
    }

    const gate = await runHttpProxyGate({
        authorization: req.headers.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: {
            assertAndRecord: (gateUid, nowMs) => deps.rateLimiter.assertAndRecord(gateUid, nowMs),
        },
        nowMs: deps.nowMs,
    });
    if (!gate.ok) {
        if (gate.code === 'unauthenticated') {
            sendError(res, 401, 'unauthenticated', 'User must be logged in to use transcription.');
        } else if (gate.code === 'permission-denied') {
            sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
        } else {
            sendError(res, 429, 'rate_limited', 'Transcription rate limit exceeded. Please try again later.');
        }
        return;
    }
    const uid = gate.uid;

    const apiKey = deps.getApiKey();
    if (!apiKey) {
        sendError(res, 503, 'transcription_unavailable', 'Cloud transcription is not configured.');
        return;
    }

    let reserveResult;
    try {
        reserveResult = await deps.usageMeter.reserveCompute({
            uid,
            note: 'transcription',
            estimatedMicroUsd: TRANSCRIPTION_RESERVE_MICRO_USD,
            nowMs: deps.nowMs(),
        });
    } catch {
        logger.warn('provided transcription: usage reserve failed', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
        return;
    }
    if (!reserveResult.ok) {
        sendError(res, 402, 'allowance_exhausted', 'Monthly allowance exhausted.');
        return;
    }
    const { reservationId, periodKey } = reserveResult;

    const release = async (reason: string): Promise<void> => {
        try {
            await deps.usageMeter.releaseUsage({
                uid,
                periodKey,
                reservationId,
                nowMs: deps.nowMs(),
            });
        } catch {
            logger.warn('provided transcription: usage release failed', { uid, reservationId, reason });
        }
    };

    let upstreamText: string;
    let upstreamLanguage: string | undefined;
    let upstreamDuration: number | undefined;
    try {
        const form = new FormData();
        form.append('model', UPSTREAM_MODEL);
        form.append('response_format', 'verbose_json');
        form.append('file', new Blob([new Uint8Array(audio)], { type: 'audio/wav' }), UPSTREAM_FILENAME);
        const upstream = await deps.upstreamFetch(OPENAI_TRANSCRIPTIONS_URL, {
            method: 'POST',
            headers: { Authorization: `Bearer ${apiKey}` },
            body: form,
        });
        if (upstream.status < 200 || upstream.status >= 300) {
            logger.warn('provided transcription: upstream error', { uid, status: upstream.status });
            await release('upstream_error');
            sendError(res, 502, 'upstream_error', 'Upstream transcription provider error.');
            return;
        }
        const parsed: unknown = await upstream.json();
        if (!parsed || typeof parsed !== 'object' || typeof (parsed as { text?: unknown }).text !== 'string') {
            logger.warn('provided transcription: upstream malformed response', { uid });
            await release('upstream_malformed');
            sendError(res, 502, 'upstream_error', 'Upstream transcription provider error.');
            return;
        }
        const body = parsed as { text: string; language?: unknown; duration?: unknown };
        upstreamText = body.text;
        upstreamLanguage = typeof body.language === 'string' ? body.language : undefined;
        upstreamDuration = typeof body.duration === 'number' && Number.isFinite(body.duration) ? body.duration : undefined;
    } catch {
        logger.warn('provided transcription: upstream call failed', { uid });
        await release('upstream_exception');
        sendError(res, 502, 'upstream_error', 'Upstream transcription provider error.');
        return;
    }

    try {
        await deps.usageMeter.settleUsage({
            uid,
            periodKey,
            reservationId,
            actualMicroUsd: transcriptionCostMicroUsd(upstreamDuration),
            outcome: 'completed',
            nowMs: deps.nowMs(),
        });
    } catch {
        logger.error('provided transcription: usage settle failed; reaper will convert orphaned hold', {
            uid,
            reservationId,
        });
    }

    res.status(200).json({
        ok: true,
        text: upstreamText,
        ...(upstreamLanguage ? { language: upstreamLanguage } : {}),
        ...(upstreamDuration !== undefined ? { durationSeconds: upstreamDuration } : {}),
    });
}

function defaultProvidedTranscriptionDeps(): ProvidedTranscriptionDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: (uid) => assertUserEntitled(uid),
        rateLimiter: {
            assertAndRecord: (uid, nowMs) =>
                enforceCallableRateLimit(uid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        usageMeter: getDefaultUsageMeter(),
        getApiKey: () => providedTranscriptionApiKey.value() || undefined,
        upstreamFetch: (input, init) => fetch(input, init),
        nowMs: () => Date.now(),
    };
}

// Same dedicated identity as providedUsage: revocation-checked token
// verification needs roles/firebaseauth.viewer; the ledger writes ride
// the usage meter's Firestore access under this SA.
export const providedTranscription = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
        secrets: [providedTranscriptionApiKey],
    },
    async (req, res) => {
        await handleProvidedTranscriptionRequest(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultProvidedTranscriptionDeps(),
        );
    },
);
