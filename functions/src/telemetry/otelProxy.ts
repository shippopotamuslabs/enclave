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

/**
 * ENC-482: authenticated OTLP/HTTP proxy.
 *
 * The app POSTs OTLP payloads (protobuf or JSON) to this Gen 2 HTTPS function
 * with its Firebase ID token. The function verifies the token, asserts the
 * caller's Stripe entitlement (the ENC-240 `assertUserEntitled` gate), rate
 * limits per user, and forwards the raw body + content type unchanged to
 * Grafana Cloud with the ingestion key from Secret Manager. The Grafana key
 * never ships in the APK. App Check is deliberately not used: Enclave is a
 * sideloaded app with no Play Integrity attestation (see callableGuard).
 */

export const MAX_OTLP_PROXY_BODY_BYTES = 256 * 1024;
export const OTEL_PROXY_RATE_LIMIT_WINDOW_MS = OTEL_PROXY_RATE_LIMIT.windowMs;
export const MAX_OTLP_PROXY_REQUESTS_PER_WINDOW = OTEL_PROXY_RATE_LIMIT.maxRequests;
export const OTLP_SIGNALS = ['logs', 'traces', 'metrics'] as const;
export type OtlpSignal = (typeof OTLP_SIGNALS)[number];

const OTLP_FORWARD_TIMEOUT_MS = 15_000;
const OTLP_CONTENT_TYPES: ReadonlySet<string> = new Set([
    'application/x-protobuf',
    'application/json',
]);

const grafanaApiKey = defineSecret('OTEL_EXPORTER_OTLP_API_KEY');
const otlpEndpoint = defineString('OTEL_EXPORTER_OTLP_ENDPOINT');

export interface OtlpProxyConfig {
    endpointBaseUrl: string;
    apiKey: string;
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
}

/**
 * Extracts the OTLP signal (`logs`/`traces`/`metrics`) from a request path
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
 */
export function buildOtlpAuthHeader(apiKey: string): string {
    const trimmed = apiKey.trim();
    if (trimmed.startsWith('Basic ') || trimmed.startsWith('Bearer ')) {
        return trimmed;
    }
    if (trimmed.startsWith('glc_')) {
        try {
            const base64Part = trimmed.slice('glc_'.length);
            const decoded = Buffer.from(base64Part, 'base64').toString('utf8');
            let instanceId: string | undefined;
            try {
                const parsed = JSON.parse(decoded) as { o?: unknown };
                if (typeof parsed.o === 'string' && parsed.o.length > 0) {
                    instanceId = parsed.o;
                }
            } catch {
                const match = /"o"\s*:\s*"([^"]+)"/.exec(decoded);
                instanceId = match?.[1];
            }
            if (instanceId) {
                const encoded = Buffer.from(`${instanceId}:${trimmed}`, 'utf8').toString('base64');
                return `Basic ${encoded}`;
            }
            return `Bearer ${trimmed}`;
        } catch {
            return `Bearer ${trimmed}`;
        }
    }
    return `Basic ${trimmed}`;
}

export function parseBearerToken(authorization: string | undefined): string | null {
    if (!authorization) {
        return null;
    }
    const match = /^Bearer\s+(.+)$/i.exec(authorization.trim());
    const token = match?.[1]?.trim();
    return token && token.length > 0 ? token : null;
}

function errorResponse(status: number, message: string): OtlpProxyResponse {
    return { status, contentType: 'application/json', body: Buffer.from(JSON.stringify({ error: message })) };
}

function httpErrorCode(error: unknown): string | undefined {
    return (error as { code?: string } | null | undefined)?.code;
}

/**
 * Pure proxy handler: structural rejection (method/path/content-type/size),
 * then Firebase ID-token verification, the entitlement assert, per-user rate
 * limiting, and a near-passthrough forward of the raw body and content type.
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

    const idToken = parseBearerToken(request.authorization);
    if (idToken === null) {
        return errorResponse(401, 'User must be logged in to upload telemetry.');
    }
    let uid: string;
    try {
        uid = (await deps.verifyIdToken(idToken)).uid;
    } catch {
        return errorResponse(401, 'User must be logged in to upload telemetry.');
    }

    try {
        await deps.assertEntitled(uid);
    } catch (error) {
        if (httpErrorCode(error) === 'permission-denied') {
            return errorResponse(403, 'Enclave subscription required.');
        }
        throw error;
    }

    try {
        await deps.rateLimiter.assertAndRecord(uid, deps.nowMs);
    } catch (error) {
        if (httpErrorCode(error) === 'resource-exhausted') {
            return errorResponse(429, 'Telemetry upload rate limit exceeded. Please try again later.');
        }
        throw error;
    }

    let upstreamUrl: string;
    try {
        upstreamUrl = resolveOtlpSignalEndpoint(deps.config.endpointBaseUrl, signal);
    } catch {
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }
    const authHeader = buildOtlpAuthHeader(deps.config.apiKey);

    let upstream: OtlpRawForwardResponse;
    try {
        upstream = await deps.forwarder.post(upstreamUrl, authHeader, contentType, request.body);
    } catch {
        return errorResponse(502, 'Telemetry upstream upload failed.');
    }
    if (!upstream.ok) {
        return errorResponse(502, 'Telemetry upstream upload failed.');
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

type OtlpProxyDepsFactory = () => OtlpProxyDeps;

function defaultOtlpProxyDeps(): OtlpProxyDeps {
    return {
        config: {
            endpointBaseUrl: otlpEndpoint.value(),
            apiKey: grafanaApiKey.value(),
        },
        verifyIdToken: async (idToken) => {
            const decoded = await admin.auth().verifyIdToken(idToken);
            return { uid: decoded.uid };
        },
        assertEntitled: assertUserEntitled,
        rateLimiter: asOtlpProxyRateLimiter(createFirestoreCallableRateLimiter(admin.firestore())),
        forwarder: new FetchOtlpRawForwarder(),
        nowMs: Date.now(),
    };
}

let otlpProxyDepsFactory: OtlpProxyDepsFactory = defaultOtlpProxyDeps;

/** Test seam: swap dependencies constructed by the HTTPS wrapper. */
export function setOtelProxyDepsFactory(factory: OtlpProxyDepsFactory): void {
    otlpProxyDepsFactory = factory;
}

export function resetOtelProxyDepsFactory(): void {
    otlpProxyDepsFactory = defaultOtlpProxyDeps;
}

export const otelProxy = onRequest(
    {
        region: 'us-central1',
        invoker: 'public',
        secrets: [grafanaApiKey],
    },
    async (req, res) => {
        const rawBody = Buffer.isBuffer(req.rawBody)
            ? req.rawBody
            : Buffer.isBuffer(req.body)
              ? req.body
              : typeof req.body === 'string'
                ? Buffer.from(req.body)
                : req.body !== undefined && req.body !== null
                  ? Buffer.from(JSON.stringify(req.body))
                  : Buffer.alloc(0);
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
            otlpProxyDepsFactory(),
        );
        if (response.contentType) {
            res.set('Content-Type', response.contentType);
        }
        res.status(response.status).send(response.body);
    },
);
