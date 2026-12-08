import * as functions from 'firebase-functions/v1';
import * as admin from 'firebase-admin';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import { assertAppCheckIfEnforced } from '../security/callableGuard';

export const MAX_TELEMETRY_PAYLOAD_BYTES = 256 * 1024;
export const MAX_TELEMETRY_RESOURCE_LOGS = 200;
export const TELEMETRY_RATE_LIMIT_WINDOW_MS = 60 * 60 * 1000;
export const MAX_TELEMETRY_BATCHES_PER_WINDOW = 60;
const OTLP_FORWARD_TIMEOUT_MS = 15_000;

const TELEMETRY_SECRETS = ['OTEL_EXPORTER_OTLP_API_KEY'];

export interface TelemetryOtlpConfig {
    endpointUrl: string;
    apiKey: string;
}

export interface TelemetryRateLimiter {
    assertAndRecord(uid: string, nowMs: number): Promise<void>;
}

export interface OtlpForwardResponse {
    ok: boolean;
    status: number;
}

export interface OtlpHttpForwarder {
    postLogs(url: string, authHeader: string, payload: string): Promise<OtlpForwardResponse>;
}

export interface UploadTelemetryBatchDeps {
    config: TelemetryOtlpConfig;
    rateLimiter: TelemetryRateLimiter;
    forwarder: OtlpHttpForwarder;
    nowMs: number;
}

export interface UploadTelemetryBatchResult {
    accepted: true;
}

/**
 * Validates that the client-supplied telemetry request payload is a bounded,
 * non-empty OTLP JSON ExportLogsServiceRequest document.
 */
export function validateTelemetryPayload(payload: unknown): string {
    if (typeof payload !== 'string' || payload.trim().length === 0) {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'Telemetry payload must be a non-empty JSON string.',
        );
    }
    if (Buffer.byteLength(payload, 'utf8') > MAX_TELEMETRY_PAYLOAD_BYTES) {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'Telemetry payload exceeds maximum allowed size.',
        );
    }
    let parsed: unknown;
    try {
        parsed = JSON.parse(payload);
    } catch {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'Telemetry payload must be valid JSON.',
        );
    }
    if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'Telemetry payload must be a JSON object.',
        );
    }
    const resourceLogs = (parsed as { resourceLogs?: unknown }).resourceLogs;
    if (
        !Array.isArray(resourceLogs) ||
        resourceLogs.length === 0 ||
        resourceLogs.length > MAX_TELEMETRY_RESOURCE_LOGS
    ) {
        throw new functions.https.HttpsError(
            'invalid-argument',
            'Telemetry payload must include bounded resourceLogs.',
        );
    }
    return payload;
}

/**
 * Resolves and validates the upstream OTLP `/v1/logs` HTTPS endpoint.
 */
export function resolveOtlpLogsEndpoint(endpointUrl: string): string {
    const trimmed = endpointUrl.trim().replace(/\/+$/, '');
    let parsed: URL;
    try {
        parsed = new URL(trimmed);
    } catch {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'Telemetry upload is not configured.',
        );
    }
    if (parsed.protocol !== 'https:' || parsed.hostname.length === 0) {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'Telemetry upload is not configured.',
        );
    }
    if (trimmed.endsWith('/v1/logs')) {
        return trimmed;
    }
    return `${trimmed}/v1/logs`;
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

export function readTelemetryOtlpConfig(
    env: NodeJS.ProcessEnv = process.env,
): TelemetryOtlpConfig {
    const rawEndpoint = (env.OTEL_EXPORTER_OTLP_ENDPOINT ?? '').trim();
    const apiKey = (env.OTEL_EXPORTER_OTLP_API_KEY ?? '').trim();
    if (rawEndpoint === '' || apiKey === '') {
        throw new functions.https.HttpsError(
            'failed-precondition',
            'Telemetry upload is not configured.',
        );
    }
    const endpointUrl = resolveOtlpLogsEndpoint(rawEndpoint);
    return { endpointUrl, apiKey };
}

function pruneWindow(timestamps: unknown, nowMs: number): number[] {
    if (!Array.isArray(timestamps)) return [];
    return timestamps.filter(
        (ts): ts is number =>
            typeof ts === 'number' &&
            Number.isFinite(ts) &&
            ts <= nowMs + 60_000 &&
            nowMs - ts < TELEMETRY_RATE_LIMIT_WINDOW_MS,
    );
}

export class InMemoryTelemetryRateLimiter implements TelemetryRateLimiter {
    private readonly windows = new Map<string, number[]>();

    async assertAndRecord(uid: string, nowMs: number): Promise<void> {
        const recent = pruneWindow(this.windows.get(uid), nowMs);
        if (recent.length >= MAX_TELEMETRY_BATCHES_PER_WINDOW) {
            throw new functions.https.HttpsError(
                'resource-exhausted',
                'Telemetry upload rate limit exceeded. Please try again later.',
            );
        }
        this.windows.set(uid, [...recent, nowMs]);
    }
}

export function createFirestoreTelemetryRateLimiter(
    firestore: admin.firestore.Firestore,
): TelemetryRateLimiter {
    return {
        async assertAndRecord(uid: string, nowMs: number): Promise<void> {
            const rateLimitRef = firestore.collection('telemetry_rate_limits').doc(uid);
            await firestore.runTransaction(async (tx) => {
                const snap = await tx.get(rateLimitRef);
                const recent = pruneWindow(
                    snap.exists ? snap.data()?.recentTimestamps : undefined,
                    nowMs,
                );
                if (recent.length >= MAX_TELEMETRY_BATCHES_PER_WINDOW) {
                    throw new functions.https.HttpsError(
                        'resource-exhausted',
                        'Telemetry upload rate limit exceeded. Please try again later.',
                    );
                }
                tx.set(rateLimitRef, { recentTimestamps: [...recent, nowMs], updatedAt: nowMs });
            });
        },
    };
}

export class FetchOtlpHttpForwarder implements OtlpHttpForwarder {
    async postLogs(
        url: string,
        authHeader: string,
        payload: string,
    ): Promise<OtlpForwardResponse> {
        const response = await fetch(url, {
            method: 'POST',
            headers: {
                Authorization: authHeader,
                'Content-Type': 'application/json',
            },
            body: payload,
            redirect: 'error',
            signal: AbortSignal.timeout(OTLP_FORWARD_TIMEOUT_MS),
        });
        return { ok: response.ok, status: response.status };
    }
}

/**
 * Pure handler: validates payload, enforces per-user rate limit, resolves
 * server-side OTLP endpoint + secret Authorization header, and forwards the batch.
 */
export async function handleUploadTelemetryBatch(
    uid: string,
    data: unknown,
    deps: UploadTelemetryBatchDeps,
): Promise<UploadTelemetryBatchResult> {
    const validatedPayload = validateTelemetryPayload(
        (data as { payload?: unknown } | null | undefined)?.payload,
    );
    await deps.rateLimiter.assertAndRecord(uid, deps.nowMs);

    const url = resolveOtlpLogsEndpoint(deps.config.endpointUrl);
    const authHeader = buildOtlpAuthHeader(deps.config.apiKey);

    let response: OtlpForwardResponse;
    try {
        response = await deps.forwarder.postLogs(url, authHeader, validatedPayload);
    } catch {
        throw new functions.https.HttpsError(
            'unavailable',
            'Telemetry upstream upload failed.',
        );
    }
    if (!response.ok) {
        throw new functions.https.HttpsError(
            'unavailable',
            'Telemetry upstream upload failed.',
        );
    }
    return { accepted: true };
}

type TelemetryUploadDepsFactory = () => UploadTelemetryBatchDeps;

let telemetryUploadDepsFactory: TelemetryUploadDepsFactory = () => ({
    config: readTelemetryOtlpConfig(),
    rateLimiter: createFirestoreTelemetryRateLimiter(admin.firestore()),
    forwarder: new FetchOtlpHttpForwarder(),
    nowMs: Date.now(),
});

/** Test seam: swap dependencies constructed by the callable wrapper. */
export function setTelemetryUploadDepsFactory(factory: TelemetryUploadDepsFactory): void {
    telemetryUploadDepsFactory = factory;
}

export function resetTelemetryUploadDepsFactory(): void {
    telemetryUploadDepsFactory = () => ({
        config: readTelemetryOtlpConfig(),
        rateLimiter: createFirestoreTelemetryRateLimiter(admin.firestore()),
        forwarder: new FetchOtlpHttpForwarder(),
        nowMs: Date.now(),
    });
}

export const uploadTelemetryBatch = functions
    .runWith({ secrets: TELEMETRY_SECRETS })
    .https.onCall(async (data, context) => {
        assertAppCheckIfEnforced(context);
        if (!context.auth) {
            throw new functions.https.HttpsError(
                'unauthenticated',
                'User must be logged in to upload telemetry.',
            );
        }
        await assertUserEntitled(context.auth.uid);
        return handleUploadTelemetryBatch(
            context.auth.uid,
            data,
            telemetryUploadDepsFactory(),
        );
    });
