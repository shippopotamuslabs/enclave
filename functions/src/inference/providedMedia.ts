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
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient } from './byokKms';
import {
    BYOK_MEDIA_PROVIDER_MATRIX,
    ByokMediaProviderId,
    byokMediaAuthHeader,
} from './byokProviderMatrix';
import { getDefaultByokKms, getDefaultByokStore, isRecord } from './byokShared';
import { ByokVaultStore } from './byokVaultStore';
import type { FalMediaPricingResolver } from './falPricingBuilder';
import type { FalPricingKind } from './falPricingStore';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';
import { UsageLedgerRepository } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';
import {
    handleProvidedRequest,
    ProvidedPipelineDeps,
    secretValue,
} from './providedPipeline';

/**
 * ENC-1164: Provided image/video generation (fal.ai) through the
 * proxy, with the established internal key-source branch (ENC-1161
 * chat / ENC-1162 search semantics). The shared gate/metering
 * skeleton lives in `providedPipeline.ts`; this module owns the
 * media-specific validation, charges, and per-provider runners.
 *
 * - BYOK branch (`credentialId` present): the caller's vaulted
 *   credential for the operation's pinned provider is decrypted
 *   in-process and the generation runs on the user's own quota —
 *   free-form (shape-valid) models allowed, NOTHING metered. Still
 *   fully entitlement + rate-limit gated.
 * - Provided branch (absent `credentialId`): the generation runs on
 *   the server-held `FAL_API_KEY` Gen 2 secret and is metered per
 *   unit. The caller picks the model, but ENC-1101 gates it: only
 *   models with a live unit price of the operation's kind in the
 *   cached Fal pricing blob (built from Fal's pricing API by
 *   `falPricingBuilder.ts`) are accepted. Models absent from the
 *   cache, cross-operation mismatches (a video model submitted to
 *   `fal_image`, an image model submitted to `fal_video`),
 *   non-USD prices, billing units that cannot map to the request
 *   (per-second, per-megapixel, GPU/compute-time), and a missing
 *   cache blob (cold start) are all rejected with 400 before any
 *   reserve or upstream call — never estimated, never charged at
 *   a fallback rate. Image calls validate `num_images` to the
 *   Android client's 1..10 clamp and charge unit price x count;
 *   video calls charge the per-video unit price.
 *
 * Upstream shape mirrors the Android fal clients (`FalService` queue
 * flow + `FalQueuePoller` completion rules): POST
 * `{queueBase}/{model}` submits a queue job, `status_url` is polled
 * with Android-style scaled backoff, and the completed payload is
 * resolved from status/result with error-field and media-presence
 * checks — all server-side, so neither key reaches the device. A
 * still-live queue job is cancelled (best-effort DELETE) when
 * polling fails or times out, mirroring the Android poller. The
 * successful response body is the final fal result JSON, passed
 * through untouched. Upstream failures map to the shared 502
 * `upstream_error` envelope (status only is logged; bodies dropped).
 *
 * Provider seam: each operation pins its provider id, and execution
 * dispatches through `MEDIA_PROVIDER_RUNNERS` — the runner map
 * carries the provider's queue dialect (submit/poll/result/cancel
 * fields, trusted control-URL hosts, status vocabulary), while
 * `BYOK_MEDIA_PROVIDER_MATRIX` carries connection facts (base URL,
 * auth header). Only the fal runner exists today; a future provider
 * (e.g. Higgsfield) joins as a matrix row + runner entry + operation
 * pin, without new gate/metering code.
 *
 * The secret value is a placeholder until it is created and filled
 * in GCP Secret Manager (Sean, 2026-12-22 direction).
 */
const falApiKey = defineSecret('FAL_API_KEY');

export const FAL_API_KEY_SECRET = falApiKey;

const MAX_MODEL_CHARS = 256;
const MAX_PROMPT_CHARS = 10_000;
// Mirrors Android `ImageGenerationSettings.MAX_GENERATION_COUNT`.
const MAX_IMAGES_PER_CALL = 10;
// Sane bound for numeric video durations (seconds). String duration
// tokens (`"auto"`, `"8s"`) are forwarded after a shape check.
const MAX_VIDEO_DURATION_SECONDS = 60;
const MAX_DURATION_TOKEN_CHARS = 32;
// fal model ids are slash-separated paths (`fal-ai/flux-pro/kontext`,
// `bytedance/seedance-2.0`). The server builds the queue-submit URL
// from the model id, so the shape is validated strictly: no scheme,
// query, traversal, or empty segments can reach the URL join.
const MODEL_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._~/-]*$/;

interface ProvidedMediaOperation {
    kind: FalPricingKind;
    /** Vault/matrix provider this operation dispatches to. */
    providerId: ByokMediaProviderId;
}

export const PROVIDED_MEDIA_OPERATIONS = {
    fal_image: { kind: 'image', providerId: 'fal' },
    fal_video: { kind: 'video', providerId: 'fal' },
} satisfies Record<string, ProvidedMediaOperation>;

export type ProvidedMediaOperationId = keyof typeof PROVIDED_MEDIA_OPERATIONS;

/** Dependencies a media provider runner needs from the endpoint deps. */
export interface MediaProviderRunnerDeps {
    upstreamFetch: typeof fetch;
    /** Delay between queue-status polls (injected instant in tests). */
    sleep: (ms: number) => Promise<void>;
    /** Base poll delay; the runner scales backoff from it (capped). */
    pollDelayMs: number;
    maxPollAttempts: number;
    /** Per-fetch abort timeout for every upstream call. */
    upstreamTimeoutMs: number;
}

export interface ProvidedMediaDeps extends ProvidedPipelineDeps, MediaProviderRunnerDeps {
    /**
     * ENC-1101 live pricing resolver (cache-only). Consulted only
     * on the Provided branch; the BYOK branch never calls it.
     */
    pricingResolver: FalMediaPricingResolver;
    repo: Pick<UsageLedgerRepository, 'reserve' | 'settle' | 'release'>;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    /** Generic provider-secret accessor (the operation's pinned provider). */
    getProviderApiKey: () => string | undefined;
    byokStore?: ByokVaultStore;
    byokKms?: KmsEnvelopeClient;
}

interface MediaGenerationParams {
    provider: ByokMediaProviderId;
    apiKey: string;
    model: string;
    forwardBody: Record<string, unknown>;
}

type MediaGenerationOutcome =
    | { kind: 'success'; payload: Record<string, unknown> }
    | { kind: 'failure' };

interface MediaProviderRunner {
    runGeneration(
        deps: MediaProviderRunnerDeps,
        logCtx: { uid: string; operationId: string },
        params: MediaGenerationParams,
    ): Promise<MediaGenerationOutcome>;
}

export function isValidFalModelId(model: string): boolean {
    if (model.length === 0 || model.length > MAX_MODEL_CHARS) {
        return false;
    }
    if (!MODEL_ID_PATTERN.test(model)) {
        return false;
    }
    return model
        .split('/')
        .every((segment) => segment.length > 0 && segment !== '.' && segment !== '..');
}

interface ValidatedMediaParams {
    provider: ByokMediaProviderId;
    model: string;
    /** Request fields forwarded upstream (envelope fields stripped). */
    forwardBody: Record<string, unknown>;
    /** Provided-branch charge in micro-USD; 0 on BYOK (never charged). */
    costMicroUsd: number;
}

/**
 * Validates the caller-controlled cost drivers. `num_images` must be
 * an integer within the Android client's 1..10 clamp (absent means
 * 1); out-of-range values are rejected, never silently clamped, so
 * the forwarded count always equals the charged count.
 */
function validatedImageCount(value: unknown): number | undefined {
    if (value === undefined) {
        return 1;
    }
    if (
        typeof value !== 'number' ||
        !Number.isInteger(value) ||
        value < 1 ||
        value > MAX_IMAGES_PER_CALL
    ) {
        return undefined;
    }
    return value;
}

/**
 * Video duration shape: numeric seconds within a sane bound, or a
 * provider duration token (`"auto"`, `"8s"`) of bounded length.
 * Digit-only strings are treated as numeric seconds and bounded too.
 */
function isValidDuration(value: unknown): boolean {
    if (typeof value === 'number') {
        return (
            Number.isInteger(value) &&
            value >= 1 &&
            value <= MAX_VIDEO_DURATION_SECONDS
        );
    }
    if (typeof value !== 'string') {
        return false;
    }
    const token = value.trim();
    if (token.length === 0 || token.length > MAX_DURATION_TOKEN_CHARS) {
        return false;
    }
    if (/^\d+$/.test(token)) {
        const seconds = Number.parseInt(token, 10);
        return seconds >= 1 && seconds <= MAX_VIDEO_DURATION_SECONDS;
    }
    return /^[A-Za-z0-9][A-Za-z0-9._-]*$/.test(token);
}

interface MediaParamsShape {
    provider: ByokMediaProviderId;
    model: string;
    forwardBody: Record<string, unknown>;
}

function validateMediaShape(
    body: Record<string, unknown> | undefined,
    operationId: ProvidedMediaOperationId,
): MediaParamsShape | undefined {
    if (!body) {
        return undefined;
    }
    const operation: ProvidedMediaOperation = PROVIDED_MEDIA_OPERATIONS[operationId];
    const model = body.model;
    if (typeof model !== 'string' || !isValidFalModelId(model)) {
        return undefined;
    }
    const prompt = body.prompt;
    if (
        typeof prompt !== 'string' ||
        prompt.trim().length === 0 ||
        prompt.length > MAX_PROMPT_CHARS
    ) {
        return undefined;
    }
    // The operation pins its provider; a caller-supplied provider
    // field may only restate the pin (anything else is invalid).
    if (body.provider !== undefined && body.provider !== operation.providerId) {
        return undefined;
    }
    const {
        credentialId: _envelope,
        provider: _providerField,
        model: _modelField,
        ...forwardBody
    } = body;
    return { provider: operation.providerId, model, forwardBody };
}

function applyValidatedCountAndDuration(
    body: Record<string, unknown> | undefined,
    operationId: ProvidedMediaOperationId,
    shape: MediaParamsShape,
    unitCostMicroUsd: number | undefined,
): ValidatedMediaParams | undefined {
    const operation: ProvidedMediaOperation = PROVIDED_MEDIA_OPERATIONS[operationId];
    if (!body) {
        return undefined;
    }
    let costMicroUsd = 0;
    if (operation.kind === 'image') {
        const count = validatedImageCount(body.num_images);
        if (count === undefined) {
            return undefined;
        }
        shape.forwardBody.num_images = count;
        if (unitCostMicroUsd !== undefined) {
            costMicroUsd = unitCostMicroUsd * count;
        }
    } else {
        if (body.duration !== undefined && !isValidDuration(body.duration)) {
            return undefined;
        }
        if (unitCostMicroUsd !== undefined) {
            costMicroUsd = unitCostMicroUsd;
        }
    }
    return { provider: shape.provider, model: shape.model, forwardBody: shape.forwardBody, costMicroUsd };
}

/** BYOK branch: free-form models, unmetered — the pricing resolver is never consulted. */
function validateByokMediaParams(
    body: Record<string, unknown> | undefined,
    operationId: ProvidedMediaOperationId,
): ValidatedMediaParams | undefined {
    const shape = validateMediaShape(body, operationId);
    if (!shape) {
        return undefined;
    }
    return applyValidatedCountAndDuration(body, operationId, shape, undefined);
}

/**
 * ENC-1101 Provided branch: the unit price comes from the live
 * Fal pricing cache via the resolver, never a stored or flat
 * rate. An unpriced model, a cross-operation mismatch, a
 * non-USD price, an unmappable billing unit, or a missing cache
 * blob all resolve to undefined and fail closed here, so the
 * pipeline answers 400 before any reserve or upstream call.
 */
async function validateProvidedMediaParams(
    body: Record<string, unknown> | undefined,
    operationId: ProvidedMediaOperationId,
    pricingResolver: FalMediaPricingResolver,
): Promise<ValidatedMediaParams | undefined> {
    const shape = validateMediaShape(body, operationId);
    if (!shape) {
        return undefined;
    }
    const operation: ProvidedMediaOperation = PROVIDED_MEDIA_OPERATIONS[operationId];
    const unitCostMicroUsd = await pricingResolver.resolveUnitPriceMicroUsd(shape.model, operation.kind);
    if (unitCostMicroUsd === undefined) {
        return undefined;
    }
    return applyValidatedCountAndDuration(body, operationId, shape, unitCostMicroUsd);
}

// ---------------------------------------------------------------------------
// fal queue dialect (the only media runner today). Field spellings,
// status vocabulary, trusted control-URL hosts, and completed-payload
// resolution mirror the Android `FalService` / `FalQueuePoller` /
// `FalResponseMediaUrlWalker` / `FalMediaResponseDiagnostics`.
// ---------------------------------------------------------------------------

const QUEUE_TERMINAL_STATUSES = new Set(['completed', 'complete', 'done']);
const QUEUE_FAILURE_STATUSES = new Set(['failed', 'error', 'cancelled']);
const QUEUE_PENDING_STATUSES = new Set(['in_queue', 'in_progress', 'processing']);
// Unknown poll statuses are tolerated briefly (upstream vocabulary
// drift), then fail rather than polling forever — mirrors the
// Android `FalQueuePoller` unknown-status guard.
const MAX_CONSECUTIVE_UNKNOWN_STATUSES = 5;
// Android poll backoff cap; with the 120-attempt budget the worst
// case stays well inside the 900s function timeout.
const MAX_POLL_DELAY_MS = 5_000;
const ERROR_MESSAGE_KEYS = ['error', 'detail', 'message', 'error_message', 'reason', 'title'] as const;

/**
 * Queue control URLs come from the upstream submit response and are
 * then fetched with a provider key attached, so they must stay on
 * fal hosts over https with no userinfo — the same trust boundary as
 * the Android `FalUrlValidator`.
 */
function isTrustedFalQueueUrl(value: string): boolean {
    let url: URL;
    try {
        url = new URL(value);
    } catch {
        return false;
    }
    if (url.protocol !== 'https:' || url.username.length > 0 || url.password.length > 0) {
        return false;
    }
    const hostname = url.hostname.toLowerCase();
    return (
        hostname === 'queue.fal.run' ||
        hostname === 'fal.run' ||
        hostname === 'fal.ai' ||
        hostname.endsWith('.fal.ai')
    );
}

function deriveResponseUrl(statusUrl: string): string | undefined {
    const trimmed = statusUrl.replace(/\/+$/, '');
    return trimmed.toLowerCase().endsWith('/status')
        ? trimmed.slice(0, trimmed.length - '/status'.length)
        : undefined;
}

function queueStatusValue(payload: Record<string, unknown>): string | undefined {
    // Mirrors the Android `queueStatusValue` field spellings.
    for (const key of ['status', 'state', 'queue_status']) {
        const value = payload[key];
        if (typeof value === 'string' && value.trim().length > 0) {
            return value.trim().toLowerCase();
        }
    }
    return undefined;
}

/** Mirrors Android `directErrorMessage` (recursive error-field probe). */
function directErrorMessage(value: unknown): string | undefined {
    if (typeof value === 'string') {
        return value.trim().length > 0 ? value : undefined;
    }
    if (Array.isArray(value)) {
        for (const element of value) {
            const found = firstArrayErrorMessage(element);
            if (found !== undefined) {
                return found;
            }
        }
        return undefined;
    }
    if (isRecord(value)) {
        for (const key of ERROR_MESSAGE_KEYS) {
            if (key in value) {
                const found = directErrorMessage(value[key]);
                if (found !== undefined) {
                    return found;
                }
            }
        }
    }
    return undefined;
}

function firstArrayErrorMessage(element: unknown): string | undefined {
    if (typeof element === 'string') {
        return element.trim().length > 0 ? element : undefined;
    }
    if (isRecord(element)) {
        for (const key of ['msg', 'message']) {
            const value = element[key];
            if (typeof value === 'string' && value.trim().length > 0) {
                return value;
            }
        }
        return directErrorMessage(element);
    }
    return undefined;
}

/** Mirrors Android `extractPayloadErrorMessage`. Message text is never logged. */
function payloadErrorMessage(payload: Record<string, unknown>): string | undefined {
    return (
        directErrorMessage(payload) ??
        (isRecord(payload.error) ? directErrorMessage(payload.error) : undefined) ??
        (typeof payload.error === 'string' && payload.error.trim().length > 0
            ? payload.error
            : undefined)
    );
}

const QUEUE_CONTROL_URL_KEYS = new Set(['status_url', 'response_url', 'cancel_url']);
const KNOWN_MEDIA_URL_KEYS = new Set([
    'video_url',
    'image_url',
    'audio_url',
    'music_url',
    'file_url',
    'url',
    'href',
    'download_url',
    'output_url',
    'media_url',
    'signed_url',
]);
const KNOWN_MEDIA_CONTAINER_KEYS = new Set([
    'video',
    'videos',
    'image',
    'images',
    'audio',
    'file',
    'output',
    'result',
]);
const MEDIA_ARTIFACT_KEYS = new Set(['video', 'videos', 'image', 'images', 'audio', 'music']);

function isMediaUrlString(value: string): boolean {
    return (
        value.startsWith('http://') ||
        value.startsWith('https://') ||
        value.startsWith('data:') ||
        value.startsWith('//') ||
        value.toLowerCase().includes('fal.media')
    );
}

/** Mirrors the Android walker priorities (primary media is < 100). */
function mediaUrlPriority(lowerKey: string): number {
    if (
        lowerKey === 'video_url' ||
        lowerKey === 'audio_url' ||
        lowerKey === 'music_url' ||
        lowerKey === 'file_url'
    ) {
        return 0;
    }
    if (lowerKey === 'image_url') {
        return 30;
    }
    if (lowerKey === 'url') {
        return 10;
    }
    if (
        lowerKey.includes('preview') ||
        lowerKey.includes('thumbnail') ||
        lowerKey.includes('poster')
    ) {
        return 100;
    }
    return 50;
}

interface MediaCandidate {
    url: string;
    priority: number;
}

/**
 * Deep-scan for media URL candidates with the Android walker's key
 * semantics (known/`_url` keys, container keys, artifact objects).
 * Queue-control URLs never count as media.
 */
function collectMediaCandidates(root: unknown): MediaCandidate[] {
    const candidates: MediaCandidate[] = [];
    const visit = (value: unknown): void => {
        if (Array.isArray(value)) {
            for (const element of value) {
                visit(element);
            }
            return;
        }
        if (!isRecord(value)) {
            return;
        }
        for (const [key, entry] of Object.entries(value)) {
            const lower = key.toLowerCase();
            if (!QUEUE_CONTROL_URL_KEYS.has(lower)) {
                if (typeof entry === 'string' && isMediaUrlString(entry)) {
                    if (KNOWN_MEDIA_URL_KEYS.has(lower) || lower.endsWith('_url')) {
                        candidates.push({ url: entry, priority: mediaUrlPriority(lower) });
                    } else if (KNOWN_MEDIA_CONTAINER_KEYS.has(lower)) {
                        candidates.push({ url: entry, priority: 0 });
                    }
                }
                if (MEDIA_ARTIFACT_KEYS.has(lower)) {
                    if (
                        isRecord(entry) &&
                        typeof entry.url === 'string' &&
                        isMediaUrlString(entry.url)
                    ) {
                        candidates.push({ url: entry.url, priority: 0 });
                    } else if (Array.isArray(entry)) {
                        for (const element of entry) {
                            if (
                                isRecord(element) &&
                                typeof element.url === 'string' &&
                                isMediaUrlString(element.url)
                            ) {
                                candidates.push({ url: element.url, priority: 0 });
                            }
                        }
                    }
                }
            }
            visit(entry);
        }
    };
    visit(root);
    return candidates;
}

function hasPrimaryMedia(candidates: MediaCandidate[]): boolean {
    return candidates.some((candidate) => candidate.priority < 100);
}

async function parseUpstreamJson(response: Response): Promise<Record<string, unknown> | undefined> {
    try {
        const parsed: unknown = JSON.parse(await response.text());
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

async function discardUpstreamBody(
    response: Response,
    logCtx: { uid: string; operationId: string; stage: string },
): Promise<void> {
    try {
        await response.body?.cancel();
    } catch {
        // Best-effort discard: the failure is logged scrubbed (stage
        // only, never body content) rather than swallowed silently.
        logger.warn('provided media: upstream body discard failed', { ...logCtx });
    }
}

/**
 * Best-effort fal queue cancellation (DELETE the trusted cancel URL
 * with the same key auth). Cancellation failure never masks the
 * original generation failure; it is logged scrubbed (stage/status
 * only) and swallowed.
 */
async function cancelFalQueueJob(params: {
    deps: MediaProviderRunnerDeps;
    logCtx: { uid: string; operationId: string };
    cancelUrl: string;
    authHeaders: Record<string, string>;
}): Promise<void> {
    const { deps, logCtx } = params;
    try {
        const response = await deps.upstreamFetch(params.cancelUrl, {
            method: 'DELETE',
            headers: params.authHeaders,
            redirect: 'error',
            signal: AbortSignal.timeout(deps.upstreamTimeoutMs),
        });
        if (response.status < 200 || response.status >= 300) {
            logger.warn('provided media: upstream cancel failed', {
                ...logCtx,
                stage: 'cancel_status',
                status: response.status,
            });
        }
        await discardUpstreamBody(response, { ...logCtx, stage: 'cancel_body' });
    } catch {
        logger.warn('provided media: upstream cancel failed', {
            ...logCtx,
            stage: 'cancel_network',
        });
    }
}

/**
 * Runs one fal queue generation end-to-end (submit -> poll status ->
 * resolve completed payload), mirroring `FalQueuePoller` completion
 * rules: error fields on terminal/result payloads fail the
 * generation; the result payload is preferred when it carries the
 * primary media, then the status payload; a failed result fetch
 * falls back to a media-bearing status payload; a payload with no
 * media anywhere fails. Still-live jobs are cancelled on poll
 * failure/timeout exits. Logs stage/status only — never the key,
 * the prompt, or upstream bodies.
 */
async function runFalGeneration(
    deps: MediaProviderRunnerDeps,
    logCtx: { uid: string; operationId: string },
    params: MediaGenerationParams,
): Promise<MediaGenerationOutcome> {
    const spec = BYOK_MEDIA_PROVIDER_MATRIX[params.provider];
    const authHeaders: Record<string, string> = {
        Accept: 'application/json',
        ...byokMediaAuthHeader(params.provider, params.apiKey),
    };
    const bounded = (init: RequestInit): RequestInit => ({
        ...init,
        redirect: 'error',
        signal: AbortSignal.timeout(deps.upstreamTimeoutMs),
    });
    const fail = (stage: string, status?: number): MediaGenerationOutcome => {
        logger.warn('provided media: upstream generation failed', {
            ...logCtx,
            stage,
            ...(status === undefined ? {} : { status }),
        });
        return { kind: 'failure' };
    };

    let submitResponse: Response;
    try {
        submitResponse = await deps.upstreamFetch(
            `${spec.baseUrl}/${params.model}`,
            bounded({
                method: 'POST',
                headers: { 'Content-Type': 'application/json', ...authHeaders },
                body: JSON.stringify(params.forwardBody),
            }),
        );
    } catch {
        return fail('submit_network');
    }
    if (submitResponse.status < 200 || submitResponse.status >= 300) {
        const status = submitResponse.status;
        await discardUpstreamBody(submitResponse, { ...logCtx, stage: 'submit_status' });
        return fail('submit_status', status);
    }
    const submitBody = await parseUpstreamJson(submitResponse);
    const statusUrl = submitBody?.status_url;
    if (typeof statusUrl !== 'string' || !isTrustedFalQueueUrl(statusUrl)) {
        return fail('submit_malformed');
    }
    const responseUrl = submitBody?.response_url;
    if (
        responseUrl !== undefined &&
        (typeof responseUrl !== 'string' || !isTrustedFalQueueUrl(responseUrl))
    ) {
        return fail('submit_malformed');
    }
    const cancelUrl = submitBody?.cancel_url;
    if (
        cancelUrl !== undefined &&
        (typeof cancelUrl !== 'string' || !isTrustedFalQueueUrl(cancelUrl))
    ) {
        return fail('submit_malformed');
    }
    const cancelLiveJob = async (): Promise<void> => {
        await cancelFalQueueJob({
            deps,
            logCtx,
            cancelUrl: typeof cancelUrl === 'string' ? cancelUrl : statusUrl,
            authHeaders,
        });
    };

    let lastStatusPayload: Record<string, unknown> | undefined;
    let completed = false;
    let consecutiveUnknown = 0;
    for (let attempt = 0; attempt < deps.maxPollAttempts; attempt++) {
        if (attempt > 0) {
            // Android scaled backoff: (attempt) x base, capped at 5s.
            await deps.sleep(Math.min(deps.pollDelayMs * attempt, MAX_POLL_DELAY_MS));
        }
        let pollResponse: Response;
        try {
            pollResponse = await deps.upstreamFetch(statusUrl, bounded({ method: 'GET', headers: authHeaders }));
        } catch {
            await cancelLiveJob();
            return fail('poll_network');
        }
        if (pollResponse.status === 429 || pollResponse.status === 503) {
            await discardUpstreamBody(pollResponse, { ...logCtx, stage: 'poll_transient' });
            continue;
        }
        if (pollResponse.status < 200 || pollResponse.status >= 300) {
            const status = pollResponse.status;
            await discardUpstreamBody(pollResponse, { ...logCtx, stage: 'poll_status' });
            await cancelLiveJob();
            return fail('poll_status', status);
        }
        const pollBody = await parseUpstreamJson(pollResponse);
        if (!pollBody) {
            await cancelLiveJob();
            return fail('poll_malformed');
        }
        lastStatusPayload = pollBody;
        const statusValue = queueStatusValue(pollBody);
        if (statusValue !== undefined && QUEUE_TERMINAL_STATUSES.has(statusValue)) {
            completed = true;
            break;
        }
        if (statusValue !== undefined && QUEUE_FAILURE_STATUSES.has(statusValue)) {
            return fail('queue_failed_status');
        }
        if (statusValue !== undefined && QUEUE_PENDING_STATUSES.has(statusValue)) {
            consecutiveUnknown = 0;
            continue;
        }
        // Unknown status vocabulary: a media-bearing payload counts
        // as completed (Android poller behavior); otherwise tolerate
        // only a short streak before failing (and cancelling).
        if (collectMediaCandidates(pollBody).length > 0) {
            completed = true;
            break;
        }
        consecutiveUnknown += 1;
        if (consecutiveUnknown >= MAX_CONSECUTIVE_UNKNOWN_STATUSES) {
            await cancelLiveJob();
            return fail('queue_unknown_status');
        }
    }
    if (!completed || lastStatusPayload === undefined) {
        await cancelLiveJob();
        return fail('poll_timeout');
    }

    // Completed-payload resolution (Android `resolveCompletedPayload`).
    if (payloadErrorMessage(lastStatusPayload) !== undefined) {
        return fail('queue_error_payload');
    }
    const statusCandidates = collectMediaCandidates(lastStatusPayload);
    const derivedUrl = deriveResponseUrl(statusUrl);
    const resultUrl =
        responseUrl ??
        (statusCandidates.length === 0 ? derivedUrl : undefined);

    let chosen = lastStatusPayload;
    if (resultUrl !== undefined) {
        let resultBody: Record<string, unknown> | undefined;
        let resultStatus: number | undefined;
        try {
            const resultResponse = await deps.upstreamFetch(
                resultUrl,
                bounded({ method: 'GET', headers: authHeaders }),
            );
            if (resultResponse.status >= 200 && resultResponse.status < 300) {
                resultBody = await parseUpstreamJson(resultResponse);
            } else {
                resultStatus = resultResponse.status;
                await discardUpstreamBody(resultResponse, { ...logCtx, stage: 'result_status' });
            }
        } catch {
            resultBody = undefined;
        }
        if (resultBody === undefined) {
            if (statusCandidates.length === 0) {
                return fail('result_fetch_failed', resultStatus);
            }
            chosen = lastStatusPayload;
        } else {
            const resultCandidates = collectMediaCandidates(resultBody);
            if (hasPrimaryMedia(resultCandidates)) {
                chosen = resultBody;
            } else if (hasPrimaryMedia(statusCandidates)) {
                chosen = lastStatusPayload;
            } else if (resultCandidates.length > 0) {
                chosen = resultBody;
            } else {
                chosen = lastStatusPayload;
            }
        }
    }

    if (payloadErrorMessage(chosen) !== undefined) {
        return fail('result_error_payload');
    }
    if (collectMediaCandidates(chosen).length === 0) {
        return fail('result_no_media');
    }
    return { kind: 'success', payload: chosen };
}

/** Per-provider queue dialects; dispatch key is the operation's pinned provider. */
export const MEDIA_PROVIDER_RUNNERS: Record<ByokMediaProviderId, MediaProviderRunner> = {
    fal: { runGeneration: runFalGeneration },
};

async function runMediaWithRunner(
    deps: ProvidedMediaDeps,
    uid: string,
    operationId: ProvidedMediaOperationId,
    validated: ValidatedMediaParams,
    apiKey: string,
): Promise<MediaGenerationOutcome> {
    const runner = MEDIA_PROVIDER_RUNNERS[validated.provider];
    return runner.runGeneration(deps, { uid, operationId }, {
        provider: validated.provider,
        apiKey,
        model: validated.model,
        forwardBody: validated.forwardBody,
    });
}

export async function handleProvidedMediaRequest(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ProvidedMediaDeps,
    operationId: ProvidedMediaOperationId,
): Promise<void> {
    await handleProvidedRequest(req, res, deps, {
        label: 'provided media',
        operationId,
        unauthenticatedMessage: 'User must be logged in to generate media.',
        rateLimitedMessage: 'Media generation rate limit exceeded. Please try again later.',
        notConfiguredCode: 'media_not_configured',
        notConfiguredMessage: 'Media generation is not configured.',
        getSecret: (d) => d.getProviderApiKey(),
        validateProvided: (body) => validateProvidedMediaParams(body, operationId, deps.pricingResolver),
        validateByok: (body) => validateByokMediaParams(body, operationId),
        chargeMicroUsd: (validated) => validated.costMicroUsd,
        byokProviderIdFor: (validated) => validated.provider,
        runProvided: async (d, uid, validated, secret) => {
            const outcome = await runMediaWithRunner(d, uid, operationId, validated, secret);
            return outcome.kind === 'success'
                ? { kind: 'success', body: outcome.payload }
                : { kind: 'failure', releaseReason: 'upstream_failure' };
        },
        runByok: async (d, res2, uid, validated, _body, apiKey) => {
            const outcome = await runMediaWithRunner(d, uid, operationId, validated, apiKey);
            if (outcome.kind === 'failure') {
                sendError(res2, 502, 'upstream_error', 'Upstream provider error.');
                return;
            }
            res2.status(200).json(outcome.payload);
        },
    });
}

function defaultProvidedMediaDeps(): Omit<ProvidedMediaDeps, 'pricingResolver'> {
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
        getProviderApiKey: () => secretValue(falApiKey),
        nowMs: () => Date.now(),
        newReservationId: () => randomUUID(),
        sleep: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
        pollDelayMs: 2_000,
        maxPollAttempts: 120,
        upstreamTimeoutMs: 30_000,
        byokStore: getDefaultByokStore(),
        // Lazy delegate: constructing the real KMS client needs
        // GCLOUD_PROJECT, which the Provided-only path must not require.
        byokKms: {
            wrapDek: (dek) => getDefaultByokKms().wrapDek(dek),
            unwrapDek: (wrapped) => getDefaultByokKms().unwrapDek(wrapped),
        },
    };
}

// Same dedicated identity as providedSearch/providedUsage: this
// endpoint verifies revocation-checked ID tokens
// (roles/firebaseauth.viewer, already granted), reads entitlement
// docs + the usage ledger (roles/datastore.user), and reads its one
// provider secret. The secret-accessor grant lands when the secret
// is created. The long timeout covers server-side queue polling for
// video generations; the internal poll budget (120 attempts with
// backoff capped at 5s, worst case ~10 minutes) stays under it.
function makeProvidedMediaFunction(operationId: ProvidedMediaOperationId) {
    return onRequest(
        {
            region: 'us-central1',
            invoker: 'public',
            serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
            secrets: [falApiKey],
            timeoutSeconds: 900,
        },
        async (req, res) => {
            // Lazy load (ENC-1101): `providedFalPricing.ts` imports
            // `falModelCatalog.ts`, which imports this module for
            // the shared secret and model-id validator. A static
            // import would cycle at module init; by request time
            // this module is fully initialized and the pricing
            // wiring module is memoized by the loader.
            const { getDefaultFalPricingResolver } = await import('./providedFalPricing.js');
            await handleProvidedMediaRequest(
                req as unknown as HttpProxyRequestLike,
                res as unknown as HttpProxyResponseLike,
                { ...defaultProvidedMediaDeps(), pricingResolver: getDefaultFalPricingResolver() },
                operationId,
            );
        },
    );
}

export const providedImageGeneration = makeProvidedMediaFunction('fal_image');
export const providedVideoGeneration = makeProvidedMediaFunction('fal_video');
