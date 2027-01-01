import { expect } from 'chai';
import 'mocha';
import {
    assertUserEntitled,
    resetEntitlementFirestoreGetter,
    setEntitlementFirestoreGetter,
} from '../entitlement/assertEntitled';
import {
    buildOtlpAuthHeader,
    handleOtlpProxyRequest,
    InMemoryOtlpProxyRateLimiter,
    MAX_OTLP_PROXY_BODY_BYTES,
    MAX_OTLP_PROXY_REQUESTS_PER_WINDOW,
    OTEL_PROXY_SERVICE_ACCOUNT,
    OtlpProxyDeps,
    OtlpProxyRequest,
    OtlpRawForwarder,
    otlpSignalFromPath,
    OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
    OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
    OUTBOX_DROP_SOURCE_PROXY,
    OUTBOX_DROPPED_INSTRUMENT,
    parseBearerToken,
    ProxyDropCounterAccumulator,
    rawBodyFromRequest,
    resetProxyDropCounterForTests,
    resolveOtlpSignalEndpoint,
    STALE_RECORD_MAX_AGE_MS,
} from './otelProxy';

const SAMPLE_JSON_LOGS = Buffer.from(
    JSON.stringify({
        resourceLogs: [{ scopeLogs: [{ logRecords: [{ body: { stringValue: 'ok' } }] }] }],
    }),
    'utf8',
);
// Non-UTF8 bytes stand in for a protobuf body: forwarding must be byte-exact.
const SAMPLE_PROTOBUF_METRICS = Buffer.from([0x0a, 0x02, 0xff, 0xfe, 0x00, 0x7f]);

class RecordingForwarder implements OtlpRawForwarder {
    readonly calls: Array<{
        url: string;
        authHeader: string;
        contentType: string;
        body: Buffer;
    }> = [];
    nextStatus = 200;
    nextOk = true;
    nextError: Error | null = null;

    async post(url: string, authHeader: string, contentType: string, body: Buffer) {
        this.calls.push({ url, authHeader, contentType, body });
        if (this.nextError) {
            throw this.nextError;
        }
        return { ok: this.nextOk, status: this.nextStatus };
    }
}

function makeDeps(
    forwarder: RecordingForwarder,
    overrides: Partial<OtlpProxyDeps> = {},
): OtlpProxyDeps {
    return {
        config: {
            endpointBaseUrl: 'https://otlp-gateway.example.com/otlp',
            // The token's `o` field is the Grafana organization ID and must
            // never be used as the Basic username (ENC-1143); it deliberately
            // differs from the configured instance ID below.
            apiKey: `glc_${Buffer.from('{"o":"99999"}').toString('base64')}`,
            instanceId: '12345',
        },
        verifyIdToken: async (token) => {
            if (token === 'valid-token') {
                return { uid: 'alice' };
            }
            throw new Error('invalid token');
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryOtlpProxyRateLimiter(),
        forwarder,
        nowMs: 1_700_000_000_000,
        dropCounterAccumulator: new ProxyDropCounterAccumulator(),
        traceDropCounterAccumulator: new ProxyDropCounterAccumulator(),
        ...overrides,
    };
}

function makeRequest(overrides: Partial<OtlpProxyRequest> = {}): OtlpProxyRequest {
    return {
        method: 'POST',
        path: '/otelProxy/v1/logs',
        contentType: 'application/json',
        contentLength: SAMPLE_JSON_LOGS.byteLength,
        authorization: 'Bearer valid-token',
        body: SAMPLE_JSON_LOGS,
        ...overrides,
    };
}

const NANOS_PER_MS = BigInt(1_000_000);
const ONE = BigInt(1);
const NOW_MS = 1_700_000_000_000;
const CUTOFF_NS = BigInt(NOW_MS - STALE_RECORD_MAX_AGE_MS) * NANOS_PER_MS;
const FRESH_NS = BigInt(NOW_MS - 60_000) * NANOS_PER_MS;
const STALE_NS = CUTOFF_NS - NANOS_PER_MS;

function encodeVarint(value: number): Buffer {
    const bytes: number[] = [];
    let remaining = value;
    while (remaining >= 0x80) {
        bytes.push((remaining & 0x7f) | 0x80);
        remaining >>>= 7;
    }
    bytes.push(remaining);
    return Buffer.from(bytes);
}

function pbLen(fieldNumber: number, payload: Buffer): Buffer {
    return Buffer.concat([encodeVarint((fieldNumber << 3) | 2), encodeVarint(payload.byteLength), payload]);
}

function pbFixed64(fieldNumber: number, value: bigint): Buffer {
    const buf = Buffer.alloc(8);
    buf.writeBigUInt64LE(value, 0);
    return Buffer.concat([encodeVarint((fieldNumber << 3) | 1), buf]);
}

function pbString(fieldNumber: number, text: string): Buffer {
    return pbLen(fieldNumber, Buffer.from(text, 'utf8'));
}

function pbExport(resources: Array<{ items: Buffer[]; resourceMarker?: string }>): Buffer {
    const encoded = resources.map(({ items, resourceMarker }) => {
        const itemParts = items.map((item) => pbLen(2, item));
        const scope = pbLen(2, Buffer.concat(itemParts));
        const resourceParts: Buffer[] = [];
        if (resourceMarker !== undefined) {
            // Field 1 on the resource container is Resource; keep opaque
            // bytes to verify preservation.
            resourceParts.push(pbLen(1, pbString(1, resourceMarker)));
        }
        resourceParts.push(scope);
        return pbLen(1, Buffer.concat(resourceParts));
    });
    return Buffer.concat(encoded);
}

function pbExportLogs(resourceScopes: Array<{ records: Buffer[]; resourceMarker?: string }>): Buffer {
    return pbExport(
        resourceScopes.map(({ records, resourceMarker }) => ({ items: records, resourceMarker })),
    );
}

function pbExportTraces(resourceScopes: Array<{ spans: Buffer[]; resourceMarker?: string }>): Buffer {
    return pbExport(
        resourceScopes.map(({ spans, resourceMarker }) => ({ items: spans, resourceMarker })),
    );
}

function expectDropCounterCall(
    call: { url: string; contentType: string; body: Buffer },
    expectedCount: number,
    expectedStartMs: number,
    expectedNowMs = expectedStartMs,
    expectedReason: string = OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
): void {
    expect(call.url).to.equal('https://otlp-gateway.example.com/otlp/v1/metrics');
    expect(call.contentType).to.equal('application/json');
    const parsed = JSON.parse(call.body.toString('utf8'));
    const metric = parsed.resourceMetrics[0].scopeMetrics[0].metrics[0];
    expect(metric.name).to.equal(OUTBOX_DROPPED_INSTRUMENT);
    expect(metric.sum.aggregationTemporality).to.equal(2);
    expect(metric.sum.isMonotonic).to.equal(true);
    const dp = metric.sum.dataPoints[0];
    expect(dp.asInt).to.equal(String(expectedCount));
    const expectedStartNs = (BigInt(expectedStartMs) * NANOS_PER_MS).toString();
    const expectedNowNs = (BigInt(expectedNowMs) * NANOS_PER_MS).toString();
    expect(dp.startTimeUnixNano).to.equal(expectedStartNs);
    expect(dp.timeUnixNano).to.equal(expectedNowNs);
    expect(dp.attributes).to.deep.equal([
        { key: 'drop.reason', value: { stringValue: expectedReason } },
        { key: 'drop.source', value: { stringValue: OUTBOX_DROP_SOURCE_PROXY } },
    ]);
}

describe('otelProxy (ENC-482)', () => {
    afterEach(() => {
        resetEntitlementFirestoreGetter();
        resetProxyDropCounterForTests();
    });

    it('pins the dedicated least-privilege service account (ENC-1037)', () => {
        // Without this pin the function runs as the Compute default SA,
        // which holds roles/editor on the project.
        expect(OTEL_PROXY_SERVICE_ACCOUNT).to.equal(
            'enclave-otel-proxy@enclave-497101.iam.gserviceaccount.com',
        );
    });

    describe('auth and entitlement gate', () => {
        it('rejects callers without a Bearer token with 401 and never forwards', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ authorization: undefined }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(401);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('rejects callers whose ID token fails verification with 401', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ authorization: 'Bearer forged-token' }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(401);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('rejects a revoked ID token with 401 and never forwards (ENC-1041)', async () => {
            const forwarder = new RecordingForwarder();
            const revokedError = new Error('Firebase ID token has been revoked.') as Error & {
                code: string;
            };
            revokedError.code = 'auth/id-token-revoked';
            const response = await handleOtlpProxyRequest(
                makeRequest({ authorization: 'Bearer revoked-token' }),
                makeDeps(forwarder, {
                    verifyIdToken: async () => {
                        throw revokedError;
                    },
                }),
            );
            expect(response.status).to.equal(401);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('logs bounded token-free gate rejection reasons on 401 (ENC-1128)', async () => {
            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            try {
                const forwarder = new RecordingForwarder();
                await handleOtlpProxyRequest(
                    makeRequest({ authorization: undefined }),
                    makeDeps(forwarder),
                );
                const expiredError = new Error('expired') as Error & { code: string };
                expiredError.code = 'auth/id-token-expired';
                await handleOtlpProxyRequest(
                    makeRequest({ authorization: 'Bearer super-secret-jwt' }),
                    makeDeps(forwarder, {
                        verifyIdToken: async () => {
                            throw expiredError;
                        },
                    }),
                );
            } finally {
                console.warn = originalWarn;
            }
            expect(warnings).to.have.lengthOf(2);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_gate_rejected',
                signal: 'logs',
                status: 401,
                gateCode: 'unauthenticated',
                reason: 'missing_bearer',
            });
            expect(JSON.parse(warnings[1])).to.deep.equal({
                event: 'otel_proxy_gate_rejected',
                signal: 'logs',
                status: 401,
                gateCode: 'unauthenticated',
                reason: 'verify_failed',
                authErrorCode: 'auth/id-token-expired',
            });
            expect(warnings.join(' ')).to.not.include('super-secret-jwt');
        });

        it('rejects authenticated callers without entitlement with 403', async () => {
            setEntitlementFirestoreGetter(async () => undefined);
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest(),
                makeDeps(forwarder, { assertEntitled: assertUserEntitled }),
            );
            expect(response.status).to.equal(403);
            expect(response.body?.toString('utf8')).to.include('Enclave subscription required.');
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('forwards entitled JSON logs with the server-side Grafana auth header', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(makeRequest(), makeDeps(forwarder));
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/logs',
            );
            const token = `glc_${Buffer.from('{"o":"99999"}').toString('base64')}`;
            const expectedBasic = Buffer.from(`12345:${token}`, 'utf8').toString('base64');
            expect(forwarder.calls[0].authHeader).to.equal(`Basic ${expectedBasic}`);
            expect(forwarder.calls[0].contentType).to.equal('application/json');
            expect(forwarder.calls[0].body.equals(SAMPLE_JSON_LOGS)).to.equal(true);
        });

        it('forwards entitled protobuf metrics byte-for-byte without transcoding', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({
                    path: '/otelProxy/v1/metrics',
                    contentType: 'application/x-protobuf',
                    contentLength: SAMPLE_PROTOBUF_METRICS.byteLength,
                    body: SAMPLE_PROTOBUF_METRICS,
                }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/metrics',
            );
            expect(forwarder.calls[0].contentType).to.equal('application/x-protobuf');
            expect(forwarder.calls[0].body.equals(SAMPLE_PROTOBUF_METRICS)).to.equal(true);
        });

        it('accepts content types with parameters such as charset', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ contentType: 'application/json; charset=utf-8' }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls[0].contentType).to.equal('application/json');
        });
    });

    describe('structural rejection', () => {
        it('rejects non-POST methods with 405 before auth', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ method: 'GET', authorization: undefined }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(405);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('rejects non-OTLP paths with 404', async () => {
            const forwarder = new RecordingForwarder();
            for (const path of ['/', '/otelProxy', '/otelProxy/v1/foo', '/otelProxy/admin']) {
                const response = await handleOtlpProxyRequest(
                    makeRequest({ path }),
                    makeDeps(forwarder),
                );
                expect(response.status, path).to.equal(404);
            }
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('rejects unsupported content types with 415', async () => {
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ contentType: 'text/plain' }),
                makeDeps(forwarder),
            );
            expect(response.status).to.equal(415);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('rejects empty bodies with 400 and oversized bodies with 413', async () => {
            const forwarder = new RecordingForwarder();
            const empty = await handleOtlpProxyRequest(
                makeRequest({ contentLength: 0, body: Buffer.alloc(0) }),
                makeDeps(forwarder),
            );
            expect(empty.status).to.equal(400);

            const hugeByHeader = await handleOtlpProxyRequest(
                makeRequest({ contentLength: MAX_OTLP_PROXY_BODY_BYTES + 1 }),
                makeDeps(forwarder),
            );
            expect(hugeByHeader.status).to.equal(413);

            const hugeByBody = await handleOtlpProxyRequest(
                makeRequest({
                    contentLength: undefined,
                    body: Buffer.alloc(MAX_OTLP_PROXY_BODY_BYTES + 1),
                }),
                makeDeps(forwarder),
            );
            expect(hugeByBody.status).to.equal(413);
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('extracts signals only from /v1/logs|metrics|traces paths', () => {
            expect(otlpSignalFromPath('/v1/logs')).to.equal('logs');
            expect(otlpSignalFromPath('/otelProxy/v1/traces')).to.equal('traces');
            expect(otlpSignalFromPath('/otelProxy/v1/metrics/')).to.equal('metrics');
            expect(otlpSignalFromPath('/otelProxy/v1/logs/extra')).to.equal(null);
            expect(otlpSignalFromPath('/otelProxy/healthz')).to.equal(null);
        });

        it('parses Bearer tokens case-insensitively and rejects junk', () => {
            expect(parseBearerToken('Bearer abc.def')).to.equal('abc.def');
            expect(parseBearerToken('bearer abc')).to.equal('abc');
            expect(parseBearerToken('Basic abc')).to.equal(null);
            expect(parseBearerToken('')).to.equal(null);
            expect(parseBearerToken(undefined)).to.equal(null);
        });
    });

    describe('endpoint and auth header helpers', () => {
        it('resolves signal endpoints from a base URL and requires https', () => {
            expect(resolveOtlpSignalEndpoint('https://otlp.example.com/otlp/', 'logs')).to.equal(
                'https://otlp.example.com/otlp/v1/logs',
            );
            expect(
                resolveOtlpSignalEndpoint('https://otlp.example.com/otlp/v1/logs', 'metrics'),
            ).to.equal('https://otlp.example.com/otlp/v1/metrics');
            expect(resolveOtlpSignalEndpoint('https://otlp.example.com/otlp/', 'traces')).to.equal(
                'https://otlp.example.com/otlp/v1/traces',
            );
            expect(() => resolveOtlpSignalEndpoint('http://insecure.example.com', 'logs')).to.throw();
            expect(() => resolveOtlpSignalEndpoint('not-a-url', 'logs')).to.throw();
        });

        it('formats Basic, Bearer, and raw headers unchanged', () => {
            expect(buildOtlpAuthHeader('Basic abc', '12345')).to.equal('Basic abc');
            expect(buildOtlpAuthHeader('Bearer xyz', '12345')).to.equal('Bearer xyz');
            expect(buildOtlpAuthHeader('raw-b64', '12345')).to.equal('Basic raw-b64');
        });

        it('uses the configured instance ID as the glc_ Basic username, ignoring the token payload', () => {
            // `o` is the Grafana organization ID; Grafana rejects it as the
            // OTLP Basic username (ENC-1143). Whatever the token carries, the
            // configured instance ID is the username.
            const withOrg = `glc_${Buffer.from('{"o":"987"}').toString('base64')}`;
            expect(buildOtlpAuthHeader(withOrg, '1900043')).to.equal(
                `Basic ${Buffer.from(`1900043:${withOrg}`).toString('base64')}`,
            );
            const withoutOrg = `glc_${Buffer.from('{"n":"k"}').toString('base64')}`;
            expect(buildOtlpAuthHeader(withoutOrg, '1900043')).to.equal(
                `Basic ${Buffer.from(`1900043:${withoutOrg}`).toString('base64')}`,
            );
        });

        it('throws for a glc_ token when no instance ID is configured', () => {
            const token = `glc_${Buffer.from('{"o":"987"}').toString('base64')}`;
            expect(() => buildOtlpAuthHeader(token, '')).to.throw();
            expect(() => buildOtlpAuthHeader(token, '   ')).to.throw();
        });
    });

    describe('raw body extraction', () => {
        it('prefers rawBody bytes and falls back through body shapes', () => {
            const raw = Buffer.from([0x01, 0xff]);
            expect(rawBodyFromRequest({ rawBody: raw, body: 'ignored' }).equals(raw)).to.equal(true);
            expect(rawBodyFromRequest({ body: raw }).equals(raw)).to.equal(true);
            expect(rawBodyFromRequest({ body: 'text' }).toString('utf8')).to.equal('text');
            expect(rawBodyFromRequest({ body: { a: 1 } }).toString('utf8')).to.equal('{"a":1}');
            expect(rawBodyFromRequest({}).byteLength).to.equal(0);
            expect(rawBodyFromRequest({ body: null }).byteLength).to.equal(0);
        });
    });

    describe('rate limiting and upstream errors', () => {
        it('rate limits per user and recovers after the window', async () => {
            const forwarder = new RecordingForwarder();
            const rateLimiter = new InMemoryOtlpProxyRateLimiter();
            const t0 = 1_700_000_000_000;
            for (let i = 0; i < MAX_OTLP_PROXY_REQUESTS_PER_WINDOW; i++) {
                const response = await handleOtlpProxyRequest(
                    makeRequest(),
                    makeDeps(forwarder, { rateLimiter, nowMs: t0 + i * 1000 }),
                );
                expect(response.status).to.equal(200);
            }
            const limited = await handleOtlpProxyRequest(
                makeRequest(),
                makeDeps(forwarder, { rateLimiter, nowMs: t0 + 600_000 }),
            );
            expect(limited.status).to.equal(429);

            const otherUser = await handleOtlpProxyRequest(
                makeRequest(),
                makeDeps(forwarder, {
                    rateLimiter,
                    nowMs: t0 + 600_000,
                    verifyIdToken: async () => ({ uid: 'bob' }),
                }),
            );
            expect(otherUser.status).to.equal(200);
        });

        it('allows 600 requests per window per user and rejects the 601st with 429', async () => {
            const forwarder = new RecordingForwarder();
            const rateLimiter = new InMemoryOtlpProxyRateLimiter();
            const t0 = 1_700_000_000_000;
            expect(MAX_OTLP_PROXY_REQUESTS_PER_WINDOW).to.equal(600);
            for (let i = 0; i < 600; i++) {
                const response = await handleOtlpProxyRequest(
                    makeRequest(),
                    makeDeps(forwarder, { rateLimiter, nowMs: t0 + i * 1000 }),
                );
                expect(response.status, `request ${i + 1}`).to.equal(200);
            }
            const limited = await handleOtlpProxyRequest(
                makeRequest(),
                makeDeps(forwarder, { rateLimiter, nowMs: t0 + 600_000 }),
            );
            expect(limited.status).to.equal(429);
        });

        it('maps upstream failures to 502 without leaking the secret', async () => {
            const forwarder = new RecordingForwarder();
            forwarder.nextOk = false;
            forwarder.nextStatus = 429;
            const secretDeps = makeDeps(forwarder, {
                config: {
                    endpointBaseUrl: 'https://otlp.example.com/otlp',
                    apiKey: 'Bearer super-secret-glc-token',
                    instanceId: '12345',
                },
            });
            const failed = await handleOtlpProxyRequest(makeRequest(), secretDeps);
            expect(failed.status).to.equal(502);
            expect(failed.body?.toString('utf8')).to.equal(
                JSON.stringify({ error: 'Telemetry upstream upload failed.' }),
            );
            expect(failed.body?.toString('utf8')).to.not.include('super-secret');

            forwarder.nextError = new Error('connect ETIMEDOUT with super-secret-glc-token');
            const errored = await handleOtlpProxyRequest(makeRequest(), secretDeps);
            expect(errored.status).to.equal(502);
            expect(errored.body?.toString('utf8')).to.not.include('super-secret');
        });

        it('fails closed with a logged error when the instance ID is not configured (ENC-1143)', async () => {
            const errors: string[] = [];
            const originalError = console.error;
            console.error = (...args: unknown[]) => {
                errors.push(args.map(String).join(' '));
            };
            try {
                const forwarder = new RecordingForwarder();
                const response = await handleOtlpProxyRequest(
                    makeRequest(),
                    makeDeps(forwarder, {
                        config: {
                            endpointBaseUrl: 'https://otlp.example.com/otlp',
                            apiKey: `glc_${Buffer.from('{"o":"987"}').toString('base64')}`,
                            instanceId: '',
                        },
                    }),
                );
                expect(response.status).to.equal(502);
                expect(forwarder.calls).to.have.lengthOf(0);
            } finally {
                console.error = originalError;
            }
            expect(errors).to.have.lengthOf(1);
            expect(JSON.parse(errors[0])).to.deep.equal({
                event: 'otel_proxy_forward_failed',
                signal: 'logs',
                failureClass: 'instance_id_not_configured',
            });
        });

        it('logs the failure class on upstream error status and on forward throws (ENC-1143)', async () => {
            const errors: string[] = [];
            const originalError = console.error;
            console.error = (...args: unknown[]) => {
                errors.push(args.map(String).join(' '));
            };
            try {
                const forwarder = new RecordingForwarder();
                forwarder.nextOk = false;
                forwarder.nextStatus = 401;
                const failed = await handleOtlpProxyRequest(makeRequest(), makeDeps(forwarder));
                expect(failed.status).to.equal(502);

                forwarder.nextError = new Error('socket hang up');
                const errored = await handleOtlpProxyRequest(makeRequest(), makeDeps(forwarder));
                expect(errored.status).to.equal(502);
            } finally {
                console.error = originalError;
            }
            expect(errors).to.have.lengthOf(2);
            expect(JSON.parse(errors[0])).to.deep.equal({
                event: 'otel_proxy_forward_failed',
                signal: 'logs',
                failureClass: 'upstream_error_status',
                upstreamStatus: 401,
            });
            expect(JSON.parse(errors[1])).to.deep.equal({
                event: 'otel_proxy_forward_failed',
                signal: 'logs',
                failureClass: 'upstream_request_failed',
            });
        });
    });

    describe('stale outbox policy (ENC-1291)', () => {
        function pbLogRecord(opts: { timeNs?: bigint; observedNs?: bigint; severityText?: string }): Buffer {
            const parts: Buffer[] = [];
            if (opts.timeNs !== undefined) {
                parts.push(pbFixed64(1, opts.timeNs));
            }
            if (opts.observedNs !== undefined) {
                parts.push(pbFixed64(11, opts.observedNs));
            }
            if (opts.severityText !== undefined) {
                parts.push(pbString(3, opts.severityText));
            }
            return Buffer.concat(parts);
        }

        it('drops stale JSON log records, preserves fresh timestamps untouched, and emits drop counter', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale-1' } },
                                        { timeUnixNano: FRESH_NS.toString(), body: { stringValue: 'fresh-1' } },
                                        { timeUnixNano: CUTOFF_NS.toString(), body: { stringValue: 'boundary-keep' } },
                                    ],
                                },
                                {
                                    logRecords: [
                                        { timeUnixNano: (CUTOFF_NS - ONE).toString(), body: { stringValue: 'stale-2' } },
                                    ],
                                },
                            ],
                        },
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale-3' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );

            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            const forwarder = new RecordingForwarder();
            try {
                const response = await handleOtlpProxyRequest(
                    makeRequest({ body: payload, contentLength: payload.byteLength }),
                    makeDeps(forwarder, { nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.warn = originalWarn;
            }

            expect(forwarder.calls).to.have.lengthOf(2);
            // Mixed batch forwards /v1/logs BEFORE posting the drop counter.
            const logsCall = forwarder.calls[0];
            expect(logsCall.url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            const forwarded = JSON.parse(logsCall.body.toString('utf8'));
            // Second resourceLogs and second scopeLogs dropped completely because empty.
            expect(forwarded.resourceLogs).to.have.lengthOf(1);
            expect(forwarded.resourceLogs[0].scopeLogs).to.have.lengthOf(1);
            expect(forwarded.resourceLogs[0].scopeLogs[0].logRecords).to.deep.equal([
                { timeUnixNano: FRESH_NS.toString(), body: { stringValue: 'fresh-1' } },
                { timeUnixNano: CUTOFF_NS.toString(), body: { stringValue: 'boundary-keep' } },
            ]);
            expectDropCounterCall(forwarder.calls[1], 3, NOW_MS);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_stale_logs_dropped',
                droppedCount: 3,
                dropReason: OUTBOX_DROP_REASON_STALE_PAST_LOKI_HORIZON,
                forwardedCount: 2,
            });
        });

        it('skips /v1/logs forward and returns 200 when all JSON log records are stale', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ body: payload, contentLength: payload.byteLength }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expectDropCounterCall(forwarder.calls[0], 1, NOW_MS);
        });

        it('forwards all-fresh JSON logs byte-for-byte unchanged with no drop counter', async () => {
            const payload = Buffer.from(
                `{ "resourceLogs": [ { "scopeLogs": [ { "logRecords": [ { "timeUnixNano": "${FRESH_NS.toString()}" } ] } ] } ] }`,
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ body: payload, contentLength: payload.byteLength }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(forwarder.calls[0].body.equals(payload)).to.equal(true);
        });

        it('drops JSON log record when only observedTimeUnixNano is present and stale', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { observedTimeUnixNano: STALE_NS.toString(), body: { stringValue: 'obs-stale' } },
                                        { body: { stringValue: 'no-timestamp-pass-through' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ body: payload, contentLength: payload.byteLength }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            const forwarded = JSON.parse(forwarder.calls[0].body.toString('utf8'));
            expect(forwarded.resourceLogs[0].scopeLogs[0].logRecords).to.deep.equal([
                { body: { stringValue: 'no-timestamp-pass-through' } },
            ]);
            expectDropCounterCall(forwarder.calls[1], 1, NOW_MS);
        });

        it('filters stale protobuf LogRecords while preserving fresh records byte-for-byte', async () => {
            const freshRecord = pbLogRecord({ timeNs: FRESH_NS, severityText: 'INFO' });
            const staleRecord = pbLogRecord({ timeNs: STALE_NS, severityText: 'WARN' });
            const payload = pbExportLogs([
                { records: [staleRecord, freshRecord], resourceMarker: 'svc-enclave' },
            ]);
            const expectedForwarded = pbExportLogs([
                { records: [freshRecord], resourceMarker: 'svc-enclave' },
            ]);

            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({
                    contentType: 'application/x-protobuf',
                    contentLength: payload.byteLength,
                    body: payload,
                }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(forwarder.calls[0].contentType).to.equal('application/x-protobuf');
            expect(forwarder.calls[0].body.equals(expectedForwarded)).to.equal(true);
            expectDropCounterCall(forwarder.calls[1], 1, NOW_MS);
        });

        it('drops protobuf LogRecord when only observed_time_unix_nano (field 11) is stale', async () => {
            const freshRecord = pbLogRecord({ timeNs: FRESH_NS, severityText: 'INFO' });
            const obsStaleRecord = pbLogRecord({ observedNs: STALE_NS, severityText: 'DEBUG' });
            const payload = pbExportLogs([{ records: [obsStaleRecord, freshRecord] }]);
            const expectedForwarded = pbExportLogs([{ records: [freshRecord] }]);

            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({
                    contentType: 'application/x-protobuf',
                    contentLength: payload.byteLength,
                    body: payload,
                }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expect(forwarder.calls[0].body.equals(expectedForwarded)).to.equal(true);
            expectDropCounterCall(forwarder.calls[1], 1, NOW_MS);
        });

        it('skips /v1/logs forward and returns 200 when all protobuf LogRecords are stale', async () => {
            const payload = pbExportLogs([
                { records: [pbLogRecord({ timeNs: STALE_NS, severityText: 'ERROR' })] },
            ]);
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({
                    contentType: 'application/x-protobuf',
                    contentLength: payload.byteLength,
                    body: payload,
                }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expectDropCounterCall(forwarder.calls[0], 1, NOW_MS);
        });

        it('fails open and forwards malformed protobuf bytes unchanged', async () => {
            const malformed = Buffer.from([0x0a, 0xff, 0xff, 0xff, 0x01, 0x02]);
            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            const forwarder = new RecordingForwarder();
            try {
                const response = await handleOtlpProxyRequest(
                    makeRequest({
                        contentType: 'application/x-protobuf',
                        contentLength: malformed.byteLength,
                        body: malformed,
                    }),
                    makeDeps(forwarder, { nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.warn = originalWarn;
            }
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(forwarder.calls[0].body.equals(malformed)).to.equal(true);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_stale_filter_failed_open',
                format: 'protobuf',
                reason: 'malformed_protobuf',
            });
        });

        it('fails open and forwards malformed JSON bytes unchanged', async () => {
            const malformed = Buffer.from('{not valid json', 'utf8');
            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            const forwarder = new RecordingForwarder();
            try {
                const response = await handleOtlpProxyRequest(
                    makeRequest({ body: malformed, contentLength: malformed.byteLength }),
                    makeDeps(forwarder, { nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.warn = originalWarn;
            }
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(forwarder.calls[0].body.equals(malformed)).to.equal(true);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_stale_filter_failed_open',
                format: 'json',
                reason: 'malformed_json',
            });
        });

        it('preserves non-object resourceLogs entries when sibling stale records are dropped', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        'opaque-entry',
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({ body: payload, contentLength: payload.byteLength }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(JSON.parse(forwarder.calls[0].body.toString('utf8'))).to.deep.equal({
                resourceLogs: ['opaque-entry'],
            });
            expectDropCounterCall(forwarder.calls[1], 1, NOW_MS);
        });

        it('forwards all-fresh protobuf logs byte-for-byte including missing timestamp and exact boundary', async () => {
            const freshRecord = pbLogRecord({ timeNs: FRESH_NS, severityText: 'INFO' });
            const boundaryRecord = pbLogRecord({ timeNs: CUTOFF_NS, severityText: 'WARN' });
            const missingTsRecord = pbLogRecord({ severityText: 'DEBUG' });
            const payload = pbExportLogs([
                { records: [freshRecord, boundaryRecord, missingTsRecord], resourceMarker: 'svc-enclave' },
            ]);
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeRequest({
                    contentType: 'application/x-protobuf',
                    contentLength: payload.byteLength,
                    body: payload,
                }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            expect(forwarder.calls[0].body.equals(payload)).to.equal(true);
        });

        it('does not post drop counter when forwarding mixed /v1/logs fails with 502', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale' } },
                                        { timeUnixNano: FRESH_NS.toString(), body: { stringValue: 'fresh' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            forwarder.nextOk = false;
            forwarder.nextStatus = 502;
            const accumulator = new ProxyDropCounterAccumulator();
            const response = await handleOtlpProxyRequest(
                makeRequest({ body: payload, contentLength: payload.byteLength }),
                makeDeps(forwarder, { nowMs: NOW_MS, dropCounterAccumulator: accumulator }),
            );
            expect(response.status).to.equal(502);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal('https://otlp-gateway.example.com/otlp/v1/logs');
            // Subsequent retry starts cleanly from 0 (no double-count).
            expect(accumulator.record(0, NOW_MS).cumulativeCount).to.equal(0);
        });

        it('logs drop_counter_error_status on non-2xx /v1/metrics response without failing logs', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale' } },
                                        { timeUnixNano: FRESH_NS.toString(), body: { stringValue: 'fresh' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const calls: string[] = [];
            const forwarder: OtlpRawForwarder = {
                async post(url) {
                    calls.push(url);
                    if (url.endsWith('/v1/metrics')) {
                        return { ok: false, status: 400 };
                    }
                    return { ok: true, status: 200 };
                },
            };
            const errors: string[] = [];
            const originalError = console.error;
            console.error = (...args: unknown[]) => {
                errors.push(args.map(String).join(' '));
            };
            try {
                const response = await handleOtlpProxyRequest(
                    makeRequest({ body: payload, contentLength: payload.byteLength }),
                    makeDeps(new RecordingForwarder(), { forwarder, nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.error = originalError;
            }
            expect(calls).to.deep.equal([
                'https://otlp-gateway.example.com/otlp/v1/logs',
                'https://otlp-gateway.example.com/otlp/v1/metrics',
            ]);
            expect(JSON.parse(errors[0])).to.deep.equal({
                event: 'otel_proxy_forward_failed',
                signal: 'metrics',
                failureClass: 'drop_counter_error_status',
                upstreamStatus: 400,
            });
        });

        it('accumulates cumulative drop counts with a stable startTimeUnixNano across batches', async () => {
            const accumulator = new ProxyDropCounterAccumulator();
            const makeStaleBatch = (count: number) =>
                Buffer.from(
                    JSON.stringify({
                        resourceLogs: [
                            {
                                scopeLogs: [
                                    {
                                        logRecords: Array.from({ length: count }, (_, i) => ({
                                            timeUnixNano: STALE_NS.toString(),
                                            body: { stringValue: `stale-${i}` },
                                        })),
                                    },
                                ],
                            },
                        ],
                    }),
                    'utf8',
                );
            const forwarder = new RecordingForwarder();
            const batch1 = makeStaleBatch(2);
            const batch2 = makeStaleBatch(3);
            const t1 = NOW_MS;
            const t2 = NOW_MS + 30_000;

            const r1 = await handleOtlpProxyRequest(
                makeRequest({ body: batch1, contentLength: batch1.byteLength }),
                makeDeps(forwarder, { nowMs: t1, dropCounterAccumulator: accumulator }),
            );
            const r2 = await handleOtlpProxyRequest(
                makeRequest({ body: batch2, contentLength: batch2.byteLength }),
                makeDeps(forwarder, { nowMs: t2, dropCounterAccumulator: accumulator }),
            );
            expect(r1.status).to.equal(200);
            expect(r2.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expectDropCounterCall(forwarder.calls[0], 2, t1, t1);
            expectDropCounterCall(forwarder.calls[1], 5, t1, t2);
        });

        it('still forwards fresh logs when emitting the drop counter fails', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceLogs: [
                        {
                            scopeLogs: [
                                {
                                    logRecords: [
                                        { timeUnixNano: STALE_NS.toString(), body: { stringValue: 'stale' } },
                                        { timeUnixNano: FRESH_NS.toString(), body: { stringValue: 'fresh' } },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const calls: string[] = [];
            const forwarder: OtlpRawForwarder = {
                async post(url) {
                    calls.push(url);
                    if (url.endsWith('/v1/metrics')) {
                        throw new Error('metrics endpoint unavailable');
                    }
                    return { ok: true, status: 200 };
                },
            };
            const errors: string[] = [];
            const originalError = console.error;
            console.error = (...args: unknown[]) => {
                errors.push(args.map(String).join(' '));
            };
            try {
                const response = await handleOtlpProxyRequest(
                    makeRequest({ body: payload, contentLength: payload.byteLength }),
                    makeDeps(new RecordingForwarder(), { forwarder, nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.error = originalError;
            }
            expect(calls).to.deep.equal([
                'https://otlp-gateway.example.com/otlp/v1/logs',
                'https://otlp-gateway.example.com/otlp/v1/metrics',
            ]);
            expect(errors).to.have.lengthOf(1);
            expect(JSON.parse(errors[0])).to.deep.equal({
                event: 'otel_proxy_forward_failed',
                signal: 'metrics',
                failureClass: 'drop_counter_request_failed',
            });
        });
    });

    describe('OTLP traces (ENC-1293)', () => {
        function pbSpan(opts: { startNs?: bigint; endNs?: bigint; name?: string }): Buffer {
            const parts: Buffer[] = [];
            if (opts.name !== undefined) {
                parts.push(pbString(5, opts.name));
            }
            if (opts.startNs !== undefined) {
                parts.push(pbFixed64(7, opts.startNs));
            }
            if (opts.endNs !== undefined) {
                parts.push(pbFixed64(8, opts.endNs));
            }
            return Buffer.concat(parts);
        }

        function makeTraceRequest(body: Buffer, overrides: Partial<OtlpProxyRequest> = {}): OtlpProxyRequest {
            return makeRequest({
                path: '/otelProxy/v1/traces',
                contentLength: body.byteLength,
                body,
                ...overrides,
            });
        }

        it('forwards authenticated valid JSON traces to the Tempo /v1/traces upstream byte-for-byte', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceSpans: [
                        {
                            scopeSpans: [
                                {
                                    spans: [
                                        {
                                            name: 'chat.turn',
                                            startTimeUnixNano: FRESH_NS.toString(),
                                            endTimeUnixNano: FRESH_NS.toString(),
                                        },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeTraceRequest(payload),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/traces',
            );
            const token = `glc_${Buffer.from('{"o":"99999"}').toString('base64')}`;
            const expectedBasic = Buffer.from(`12345:${token}`, 'utf8').toString('base64');
            expect(forwarder.calls[0].authHeader).to.equal(`Basic ${expectedBasic}`);
            expect(forwarder.calls[0].contentType).to.equal('application/json');
            expect(forwarder.calls[0].body.equals(payload)).to.equal(true);
        });

        it('forwards authenticated valid protobuf traces byte-for-byte without transcoding', async () => {
            const payload = pbExportTraces([
                { spans: [pbSpan({ startNs: FRESH_NS, endNs: FRESH_NS, name: 'chat.turn' })] },
            ]);
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeTraceRequest(payload, { contentType: 'application/x-protobuf' }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/traces',
            );
            expect(forwarder.calls[0].contentType).to.equal('application/x-protobuf');
            expect(forwarder.calls[0].body.equals(payload)).to.equal(true);
        });

        it('rejects unauthenticated trace callers with 401 and non-entitled callers with 403, never forwarding', async () => {
            const payload = Buffer.from(
                JSON.stringify({ resourceSpans: [{ scopeSpans: [{ spans: [{ name: 'x' }] }] }] }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const missing = await handleOtlpProxyRequest(
                makeTraceRequest(payload, { authorization: undefined }),
                makeDeps(forwarder),
            );
            expect(missing.status).to.equal(401);

            const badToken = await handleOtlpProxyRequest(
                makeTraceRequest(payload, { authorization: 'Bearer [REDACTED]' }),
                makeDeps(forwarder),
            );
            expect(badToken.status).to.equal(401);
            expect(forwarder.calls).to.have.lengthOf(0);

            setEntitlementFirestoreGetter(async () => undefined);
            const notEntitled = await handleOtlpProxyRequest(
                makeTraceRequest(payload),
                makeDeps(forwarder, { assertEntitled: assertUserEntitled }),
            );
            expect(notEntitled.status).to.equal(403);
            expect(notEntitled.body?.toString('utf8')).to.include('Enclave subscription required.');
            expect(forwarder.calls).to.have.lengthOf(0);
        });

        it('drops stale JSON spans per span, keeps fresh/boundary/missing-timestamp spans, and emits the bounded-enum drop counter', async () => {
            const freshSpan = { name: 'fresh', startTimeUnixNano: FRESH_NS.toString() };
            const boundarySpan = { name: 'boundary', startTimeUnixNano: CUTOFF_NS.toString() };
            const noTimestampSpan = { name: 'no-timestamp' };
            const payload = Buffer.from(
                JSON.stringify({
                    resourceSpans: [
                        {
                            scopeSpans: [
                                {
                                    spans: [
                                        { name: 'stale-start', startTimeUnixNano: STALE_NS.toString() },
                                        freshSpan,
                                        boundarySpan,
                                        noTimestampSpan,
                                    ],
                                },
                                {
                                    spans: [
                                        { name: 'stale-end-only', endTimeUnixNano: (CUTOFF_NS - ONE).toString() },
                                    ],
                                },
                            ],
                        },
                        {
                            scopeSpans: [
                                {
                                    spans: [{ name: 'stale-other-resource', startTimeUnixNano: STALE_NS.toString() }],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );

            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            const forwarder = new RecordingForwarder();
            try {
                const response = await handleOtlpProxyRequest(
                    makeTraceRequest(payload),
                    makeDeps(forwarder, { nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(200);
            } finally {
                console.warn = originalWarn;
            }

            expect(forwarder.calls.map((c) => c.url)).to.deep.equal([
                'https://otlp-gateway.example.com/otlp/v1/traces',
                'https://otlp-gateway.example.com/otlp/v1/metrics',
            ]);
            const forwarded = JSON.parse(forwarder.calls[0].body.toString('utf8'));
            expect(forwarded.resourceSpans).to.have.lengthOf(1);
            expect(forwarded.resourceSpans[0].scopeSpans).to.have.lengthOf(1);
            expect(forwarded.resourceSpans[0].scopeSpans[0].spans).to.deep.equal([
                freshSpan,
                boundarySpan,
                noTimestampSpan,
            ]);
            expectDropCounterCall(forwarder.calls[1], 3, NOW_MS, NOW_MS, OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_stale_spans_dropped',
                droppedCount: 3,
                dropReason: OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
                forwardedCount: 3,
            });
        });

        it('skips the /v1/traces forward and returns 200 when all JSON spans are stale', async () => {
            const payload = Buffer.from(
                JSON.stringify({
                    resourceSpans: [
                        {
                            scopeSpans: [
                                {
                                    spans: [
                                        { name: 'stale', startTimeUnixNano: STALE_NS.toString() },
                                    ],
                                },
                            ],
                        },
                    ],
                }),
                'utf8',
            );
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeTraceRequest(payload),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expectDropCounterCall(forwarder.calls[0], 1, NOW_MS, NOW_MS, OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON);
        });

        it('filters stale protobuf spans while preserving fresh spans byte-for-byte', async () => {
            const freshSpan = pbSpan({ startNs: FRESH_NS, name: 'fresh' });
            const missingTsSpan = pbSpan({ name: 'no-timestamp' });
            const payload = pbExportTraces([
                {
                    spans: [
                        pbSpan({ startNs: STALE_NS, name: 'stale-start' }),
                        pbSpan({ endNs: STALE_NS, name: 'stale-end-only' }),
                        freshSpan,
                        missingTsSpan,
                    ],
                    resourceMarker: 'svc-enclave',
                },
            ]);
            const expectedForwarded = pbExportTraces([
                { spans: [freshSpan, missingTsSpan], resourceMarker: 'svc-enclave' },
            ]);

            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeTraceRequest(payload, { contentType: 'application/x-protobuf' }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/traces',
            );
            expect(forwarder.calls[0].contentType).to.equal('application/x-protobuf');
            expect(forwarder.calls[0].body.equals(expectedForwarded)).to.equal(true);
            expectDropCounterCall(forwarder.calls[1], 2, NOW_MS, NOW_MS, OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON);
        });

        it('accumulates cumulative span drop counts with a stable startTimeUnixNano across batches', async () => {
            const accumulator = new ProxyDropCounterAccumulator();
            const makeStaleBatch = (count: number) =>
                Buffer.from(
                    JSON.stringify({
                        resourceSpans: [
                            {
                                scopeSpans: [
                                    {
                                        spans: Array.from({ length: count }, (_, i) => ({
                                            name: `stale-${i}`,
                                            startTimeUnixNano: STALE_NS.toString(),
                                        })),
                                    },
                                ],
                            },
                        ],
                    }),
                    'utf8',
                );
            const forwarder = new RecordingForwarder();
            const batch1 = makeStaleBatch(2);
            const batch2 = makeStaleBatch(3);
            const t1 = NOW_MS;
            const t2 = NOW_MS + 30_000;

            const r1 = await handleOtlpProxyRequest(
                makeTraceRequest(batch1),
                makeDeps(forwarder, { nowMs: t1, traceDropCounterAccumulator: accumulator }),
            );
            const r2 = await handleOtlpProxyRequest(
                makeTraceRequest(batch2),
                makeDeps(forwarder, { nowMs: t2, traceDropCounterAccumulator: accumulator }),
            );
            expect(r1.status).to.equal(200);
            expect(r2.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(2);
            expectDropCounterCall(forwarder.calls[0], 2, t1, t1, OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON);
            expectDropCounterCall(forwarder.calls[1], 5, t1, t2, OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON);
        });

        it('skips the /v1/traces forward when all protobuf spans are stale even with resource fields present', async () => {
            const payload = pbExportTraces([
                {
                    spans: [pbSpan({ startNs: STALE_NS, name: 'stale' })],
                    resourceMarker: 'svc-enclave',
                },
            ]);
            const forwarder = new RecordingForwarder();
            const response = await handleOtlpProxyRequest(
                makeTraceRequest(payload, { contentType: 'application/x-protobuf' }),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(response.status).to.equal(200);
            expect(forwarder.calls).to.have.lengthOf(1);
            expectDropCounterCall(
                forwarder.calls[0],
                1,
                NOW_MS,
                NOW_MS,
                OUTBOX_DROP_REASON_STALE_PAST_TEMPO_HORIZON,
            );
        });

        it('rejects empty trace bodies with 400 and surfaces upstream rejection of malformed trace JSON as 502 without a drop counter', async () => {
            const forwarder = new RecordingForwarder();
            const empty = await handleOtlpProxyRequest(
                makeTraceRequest(Buffer.alloc(0)),
                makeDeps(forwarder, { nowMs: NOW_MS }),
            );
            expect(empty.status).to.equal(400);
            expect(forwarder.calls).to.have.lengthOf(0);

            const malformed = Buffer.from('{not valid json', 'utf8');
            const warnings: string[] = [];
            const originalWarn = console.warn;
            console.warn = (...args: unknown[]) => {
                warnings.push(args.map(String).join(' '));
            };
            const rejectingForwarder = new RecordingForwarder();
            rejectingForwarder.nextOk = false;
            rejectingForwarder.nextStatus = 400;
            try {
                const response = await handleOtlpProxyRequest(
                    makeTraceRequest(malformed),
                    makeDeps(rejectingForwarder, { nowMs: NOW_MS }),
                );
                expect(response.status).to.equal(502);
            } finally {
                console.warn = originalWarn;
            }
            // Malformed JSON fails open in the filter exactly as logs do
            // (ENC-1291); the upstream rejection surfaces as a generic 502
            // and no drop counter is posted for unparseable spans.
            expect(rejectingForwarder.calls).to.have.lengthOf(1);
            expect(rejectingForwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/traces',
            );
            expect(rejectingForwarder.calls[0].body.equals(malformed)).to.equal(true);
            expect(JSON.parse(warnings[0])).to.deep.equal({
                event: 'otel_proxy_stale_filter_failed_open',
                format: 'json',
                reason: 'malformed_json',
            });
        });
    });
});
