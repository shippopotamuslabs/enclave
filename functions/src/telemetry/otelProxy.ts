import * as admin from 'firebase-admin';
import { onRequest } from 'firebase-functions/v2/https';
import { defineSecret, defineString } from 'firebase-functions/params';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    createFirestoreCallableRateLimiter,
    InMemoryCallableRateLimiter,
    OTEL_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import { parseBearerToken, rawBodyFromRequest, runHttpProxyGate, verifyIdTokenRevocationChecked } from '../security/httpProxyGuard';
import {
    buildProxyDropCounterPayload,
    filterStaleLogs,
    filterStaleTraces,
    OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
    OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
    OUTBOX_DROP_SOURCE_PROXY,
    OUTBOX_DROPPED_INSTRUMENT,
    OutboxDropReason,
    ProxyDropCounterAccumulator,
    STALE_RECORD_MAX_AGE_MS,
} from './staleOutboxFilter';

export {
    OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
    OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
    OUTBOX_DROP_SOURCE_PROXY,
    OUTBOX_DROPPED_INSTRUMENT,
    parseBearerToken,
    ProxyDropCounterAccumulator,
    rawBodyFromRequest,
    STALE_RECORD_MAX_AGE_MS,
};

const defaultDropCounterAccumulator = new ProxyDropCounterAccumulator();
const defaultTraceDropCounterAccumulator = new ProxyDropCounterAccumulator();

export function resetProxyDropCounterForTests(): void {
    defaultDropCounterAccumulator.reset();
    defaultTraceDropCounterAccumulator.reset();
}

/**
 * ENC-482: authenticated OTLP/HTTP proxy.
 *
 * The app POSTs OTLP payloads (protobuf or JSON) to this Gen 2 HTTPS function
 * with its Firebase ID token. The function verifies the token, asserts the
 * caller's Stripe entitlement (the ENC-240 `assertUserEntitled` gate), rate
 * limits per user, drops stale `/v1/logs` records past the Loki horizon with
 * a cumulative bounded-enum `/v1/metrics` drop counter (ENC-1291), drops stale
 * `/v1/traces` spans past the same horizon with the same counter mechanics
 * (ENC-1293), and forwards metrics, non-stale logs, and non-stale traces to
 * Grafana Cloud with the ingestion key from Secret Manager. The Grafana key
 * never ships in the APK. App Check is
 * deliberately not used: Enclave is a sideloaded app with no Play Integrity
 * attestation (see callableGuard).
 */

export const MAX_OTLP_PROXY_BODY_BYTES = 256 * 1024;
export const MAX_OTLP_PROXY_REQUESTS_PER_WINDOW = OTEL_PROXY_RATE_LIMIT.maxRequests;
// ENC-1293 accepts traces alongside logs and metrics. The proxy does not
// sample: head-based sampling stays at the client (ENC-1294); the proxy
// discards only stale spans past the horizon. Traces forward verbatim to
// the Tempo `/v1/traces` path on the same configured OTLP gateway endpoint
// and credentials as logs/metrics; spans never touch the Loki path.
export const OTLP_SIGNALS = ['logs', 'metrics', 'traces'] as const;
export type OtlpSignal = (typeof OTLP_SIGNALS)[number];

const OTLP_FORWARD_TIMEOUT_MS = 15_000;
const OTLP_CONTENT_TYPES: ReadonlySet<string> = new Set([
    'application/x-protobuf',
    'application/json',
]);

const grafanaApiKey = defineSecret('OTEL_EXPORTER_OTLP_API_KEY');
const otlpEndpoint = defineString('OTEL_EXPORTER_OTLP_ENDPOINT');
const otlpInstanceId = defineString('OTEL_EXPORTER_OTLP_INSTANCE_ID');

/**
 * Dedicated least-privilege identity for this function (ENC-1037). Without a
 * pin, Gen 2 functions run as the Compute default service account, which
 * holds roles/editor on the project. This SA needs only datastore.user
 * (rate-limit docs) plus accessor on the OTEL exporter secret.
 */
export const OTEL_PROXY_SERVICE_ACCOUNT =
    'enclave-otel-proxy@enclave-497101.iam.gserviceaccount.com';

export interface OtlpProxyConfig {
    endpointBaseUrl: string;
    apiKey: string;
    instanceId: string;
}

export interface OtlpProxyRequest {
    method: string;
    path: string;
    contentType: string | undefined;
    contentLength: number | undefined;
    authorization: string | undefined;
    body: Buffer;
}

export interface OtlpProxyResponse {
    status: number;
    contentType?: string;
    body?: Buffer;
}

export interface OtlpProxyRateLimiter {
    assertAndRecord(uid: string, nowMs: number): Promise<void>;
}

export interface OtlpRawForwardResponse {
    ok: boolean;
    status: number;
    contentType?: string;
    body?: Buffer;
}

export interface OtlpRawForwarder {
    post(
        url: string,
        authHeader: string,
        contentType: string,
        body: Buffer,
    ): Promise<OtlpRawForwardResponse>;
}

export interface OtlpProxyDeps {
    config: OtlpProxyConfig;
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: OtlpProxyRateLimiter;
    forwarder: OtlpRawForwarder;
    nowMs: number;
    dropCounterAccumulator?: ProxyDropCounterAccumulator;
    traceDropCounterAccumulator?: ProxyDropCounterAccumulator;
}

/**
 * Extracts the OTLP signal (`logs`/`metrics`/`traces`) from a request path
 * ending in `/v1/<signal>`, or returns null for non-OTLP paths.
 */
export function otlpSignalFromPath(path: string): OtlpSignal | null {
    const trimmed = path.endsWith('/') && path.length > 1 ? path.slice(0, -1) : path;
    for (const signal of OTLP_SIGNALS) {
        if (trimmed.endsWith('/v1/' + signal)) {
            return signal;
        }
    }
    return null;
}

/**
 * Resolves the upstream Grafana `/v1/<signal>` endpoint from the configured
 * base endpoint, tolerating a base that already ends in a signal path.
 */
export function resolveOtlpSignalEndpoint(endpointBaseUrl: string, signal: OtlpSignal): string {
    const trimmed = endpointBaseUrl.trim().replace(/\/+$/, '');
    let parsed: URL;
    try {
        parsed = new URL(trimmed);
    } catch {
        throw new Error('Telemetry upload is not configured.');
    }
    if (parsed.protocol !== 'https:' || parsed.hostname.length === 0) {
        throw new Error('Telemetry upload is not configured.');
    }
    let base = trimmed;
    for (const candidate of OTLP_SIGNALS) {
        const suffix = '/v1/' + candidate;
        if (base.endsWith(suffix)) {
            base = base.slice(0, -suffix.length);
            break;
        }
    }
    return base + '/v1/' + signal;
}

/**
 * Constructs the upstream Authorization header for OTLP HTTP export,
 * converting Grafana Cloud `glc_` tokens to `Basic base64(<instanceId>:<token>)`.
 *
 * The instance ID is the Grafana Cloud stack ID from the configured
 * `OTEL_EXPORTER_OTLP_INSTANCE_ID` param, never a value parsed out of the
 * token: a `glc_` token's payload carries the organization ID, and Grafana
 * rejects it as the Basic username (ENC-1143). Throws when a `glc_` token is
 * presented without a configured instance ID so the handler fails closed
 * instead of sending a username Grafana will never accept.
 */
export function buildOtlpAuthHeader(apiKey: string, instanceId: string): string {
    const trimmed = apiKey.trim();
    if (trimmed.startsWith('Basic ') || trimmed.startsWith('Bearer ')) {
        return trimmed;
    }
    if (trimmed.startsWith('glc_')) {
        const configuredInstanceId = instanceId.trim();
        if (configuredInstanceId.length === 0) {
            throw new Error('Telemetry upload is not configured.');
        }
        const encoded = Buffer.from(`${configuredInstanceId}:${trimmed}`, 'utf8').toString('base64');
        return `Basic ${encoded}`;
    }
    return `Basic ${trimmed}`;
}

const GATE_REJECTION_RESPONSES: Record<
    import('../security/httpProxyGuard').HttpProxyGateRejectionCode,
    { status: number; message: string }
> = {
    unauthenticated: { status: 401, message: 'User must be logged in to upload telemetry.' },
    'permission-denied': { status: 403, message: 'Enclave subscription required.' },
    'resource-exhausted': {
        status: 429,
        message: 'Telemetry upload rate limit exceeded. Please try again later.',
    },
};

/**
 * Forward failures were silent before ENC-1143: every branch returned a bare
 * 502 with no log line, which kept a 100% upload failure invisible for a
 * week. Log the failure class (and the upstream status when there is one);
 * never log the endpoint credentials or the request body.
 */
function logOtlpForwardFailure(
    signal: OtlpSignal,
    failureClass: string,
    upstreamStatus?: number,
): void {
    console.error(
        JSON.stringify({
            event: 'otel_proxy_forward_failed',
            signal,
            failureClass,
            ...(upstreamStatus !== undefined ? { upstreamStatus } : {}),
        }),
    );
}

function errorResponse(status: number, message: string): OtlpProxyResponse {
    return { status, contentType: 'application/json', body: Buffer.from(JSON.stringify({ error: message })) };
}

async function postDropCounter(
    snapshot: ReturnType<ProxyDropCounterAccumulator['record']>,
    dropReason: OutboxDropReason,
    deps: OtlpProxyDeps,
    authHeader: string,
): Promise<void> {
    try {
        const metricsUrl = resolveOtlpSignalEndpoint(deps.config.endpointBaseUrl, 'metrics');
        const counterPayload = buildProxyDropCounterPayload(snapshot, dropReason);
        const counterResponse = await deps.forwarder.post(
            metricsUrl,
            authHeader,
            'application/json',
            counterPayload,
        );
        if (!counterResponse.ok) {
            logOtlpForwardFailure('metrics', 'drop_counter_error_status', counterResponse.status);
        }
    } catch {
        logOtlpForwardFailure('metrics', 'drop_counter_request_failed');
    }
}

interface StaleDropPolicy {
    event: string;
    dropReason: OutboxDropReason;
    accumulator: ProxyDropCounterAccumulator;
}

function staleDropPolicyFor(signal: OtlpSignal, deps: OtlpProxyDeps): StaleDropPolicy | null {
    if (signal === 'logs') {
        return {
            event: 'otel_proxy_stale_logs_dropped',
            dropReason: OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
            accumulator: deps.dropCounterAccumulator ?? defaultDropCounterAccumulator,
        };
    }
    if (signal === 'traces') {
        return {
            event: 'otel_proxy_stale_spans_dropped',
            dropReason: OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
            accumulator: deps.traceDropCounterAccumulator ?? defaultTraceDropCounterAccumulator,
        };
    }
    return null;
}

async function emitStaleDropCounter(
    policy: StaleDropPolicy,
    droppedCount: number,
    forwardedCount: number,
    deps: OtlpProxyDeps,
    authHeader: string,
): Promise<void> {
    console.warn(
        JSON.stringify({
            event: policy.event,
            droppedCount,
            dropReason: policy.dropReason,
            forwardedCount,
        }),
    );
    const snapshot = policy.accumulator.record(droppedCount, deps.nowMs);
    await postDropCounter(snapshot, policy.dropReason, deps, authHeader);
}

/**
 * Pure proxy handler: structural rejection (method/path/content-type/size),
 * then Firebase ID-token verification, the entitlement assert, per-user rate
 * limiting, stale `/v1/logs` filtering with a cumulative drop counter
 * (ENC-1291), stale `/v1/traces` span filtering with the same counter
 * mechanics (ENC-1293), and forwarding of metrics, non-stale logs, and
 * non-stale traces to Grafana Cloud.
 */
export async function handleOtlpProxyRequest(
    request: OtlpProxyRequest,
    deps: OtlpProxyDeps,
): Promise<OtlpProxyResponse> {
    if (request.method !== 'POST') {
        return errorResponse(405, 'Method not allowed.');
    }
    const signal = otlpSignalFromPath(request.path);
    if (signal === null) {
        return errorResponse(404, 'Unknown OTLP path.');
    }
    const contentType = request.contentType?.split(';')[0].trim().toLowerCase() ?? '';
    if (!OTLP_CONTENT_TYPES.has(contentType)) {
        return errorResponse(415, 'Unsupported media type.');
    }
    if (
        (request.contentLength !== undefined && request.contentLength > MAX_OTLP_PROXY_BODY_BYTES) ||
        request.body.byteLength > MAX_OTLP_PROXY_BODY_BYTES
    ) {
        return errorResponse(413, 'Payload too large.');
    }
    if (request.body.byteLength === 0) {
        return errorResponse(400, 'Empty payload.');
    }

    const gate = await runHttpProxyGate({
        authorization: request.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: deps.rateLimiter,
        nowMs: () => deps.nowMs,
    });
    if (!gate.ok) {
        const { status, message } = GATE_REJECTION_RESPONSES[gate.code];
        // Token-free diagnostic: never log Authorization header or token material.
        console.warn(
            JSON.stringify({
                event: 'otel_proxy_gate_rejected',
                signal,
                status,
                gateCode: gate.code,
                reason: gate.code === 'unauthenticated' ? gate.reason : gate.code,
                ...(gate.code === 'unauthenticated' && gate.authErrorCode
                    ? { authErrorCode: gate.authErrorCode }
                    : {}),
            }),
        );
        return errorResponse(status, message);
    }

    let upstreamUrl: string;
    try {
        upstreamUrl = resolveOtlpSignalEndpoint(deps.config.endpointBaseUrl, signal);
    } catch {
        logOtlpForwardFailure(signal, 'endpoint_not_configured');
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }
    let authHeader: string;
    try {
        authHeader = buildOtlpAuthHeader(deps.config.apiKey, deps.config.instanceId);
    } catch {
        logOtlpForwardFailure(signal, 'instance_id_not_configured');
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }

    let forwardBody = request.body;
    let droppedCount = 0;
    let keptCount = 0;
    const dropPolicy = staleDropPolicyFor(signal, deps);
    if (dropPolicy !== null) {
        const filterResult =
            signal === 'logs'
                ? filterStaleLogs(request.body, contentType, deps.nowMs)
                : filterStaleTraces(request.body, contentType, deps.nowMs);
        droppedCount = filterResult.droppedCount;
        keptCount = filterResult.keptCount;
        if (droppedCount > 0) {
            if (filterResult.isEmpty) {
                await emitStaleDropCounter(dropPolicy, droppedCount, keptCount, deps, authHeader);
                return { status: 200 };
            }
            forwardBody = filterResult.body;
        }
    }

    let upstream: OtlpRawForwardResponse;
    try {
        upstream = await deps.forwarder.post(upstreamUrl, authHeader, contentType, forwardBody);
    } catch {
        logOtlpForwardFailure(signal, 'upstream_request_failed');
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }
    if (!upstream.ok) {
        logOtlpForwardFailure(signal, 'upstream_error_status', upstream.status);
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }
    if (droppedCount > 0 && dropPolicy !== null) {
        await emitStaleDropCounter(dropPolicy, droppedCount, keptCount, deps, authHeader);
    }
    return { status: upstream.status, contentType: upstream.contentType, body: upstream.body };
}

function asOtlpProxyRateLimiter(limiter: CallableRateLimiter): OtlpProxyRateLimiter {
    return {
        assertAndRecord(uid: string, nowMs: number): Promise<void> {
            return limiter.assertAndRecord(uid, OTEL_PROXY_RATE_LIMIT, nowMs);
        },
    };
}

export class InMemoryOtlpProxyRateLimiter implements OtlpProxyRateLimiter {
    private readonly delegate = new InMemoryCallableRateLimiter();

    assertAndRecord(uid: string, nowMs: number): Promise<void> {
        return this.delegate.assertAndRecord(uid, OTEL_PROXY_RATE_LIMIT, nowMs);
    }
}

export class FetchOtlpRawForwarder implements OtlpRawForwarder {
    async post(
        url: string,
        authHeader: string,
        contentType: string,
        body: Buffer,
    ): Promise<OtlpRawForwardResponse> {
        const response = await fetch(url, {
            method: 'POST',
            headers: {
                Authorization: authHeader,
                'Content-Type': contentType,
            },
            body: new Uint8Array(body),
            redirect: 'error',
            signal: AbortSignal.timeout(OTLP_FORWARD_TIMEOUT_MS),
        });
        const responseBody = response.body ? Buffer.from(await response.arrayBuffer()) : undefined;
        return {
            ok: response.ok,
            status: response.status,
            contentType: response.headers.get('content-type') ?? undefined,
            body: responseBody,
        };
    }
}

function defaultOtlpProxyDeps(): OtlpProxyDeps {
    return {
        config: {
            endpointBaseUrl: otlpEndpoint.value(),
            apiKey: grafanaApiKey.value(),
            instanceId: otlpInstanceId.value(),
        },
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: asOtlpProxyRateLimiter(createFirestoreCallableRateLimiter(admin.firestore())),
        forwarder: new FetchOtlpRawForwarder(),
        nowMs: Date.now(),
        dropCounterAccumulator: defaultDropCounterAccumulator,
        traceDropCounterAccumulator: defaultTraceDropCounterAccumulator,
    };
}

export const otelProxy = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        serviceAccount: OTEL_PROXY_SERVICE_ACCOUNT,
        secrets: [grafanaApiKey],
    },
    async (req, res) => {
        const rawBody = rawBodyFromRequest(req);
        const response = await handleOtlpProxyRequest(
            {
                method: req.method ?? '',
                path: req.path ?? '',
                contentType: req.headers['content-type'],
                contentLength:
                    req.headers['content-length'] !== undefined
                        ? Number(req.headers['content-length'])
                        : undefined,
                authorization: req.headers.authorization,
                body: rawBody,
            },
            defaultOtlpProxyDeps(),
        );
        if (response.contentType) {
            res.set('Content-Type', response.contentType);
        }
        res.status(response.status).send(response.body);
    },
);
