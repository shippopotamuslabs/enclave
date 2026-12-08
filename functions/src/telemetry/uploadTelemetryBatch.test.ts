import { expect } from 'chai';
import 'mocha';
import functionsTest from 'firebase-functions-test';
import {
    resetEntitlementFirestoreGetter,
    setEntitlementFirestoreGetter,
} from '../entitlement/assertEntitled';
import {
    buildOtlpAuthHeader,
    handleUploadTelemetryBatch,
    InMemoryTelemetryRateLimiter,
    MAX_TELEMETRY_BATCHES_PER_WINDOW,
    MAX_TELEMETRY_PAYLOAD_BYTES,
    MAX_TELEMETRY_RESOURCE_LOGS,
    OtlpHttpForwarder,
    readTelemetryOtlpConfig,
    resetTelemetryUploadDepsFactory,
    resolveOtlpLogsEndpoint,
    setTelemetryUploadDepsFactory,
    TELEMETRY_RATE_LIMIT_WINDOW_MS,
    uploadTelemetryBatch,
    validateTelemetryPayload,
} from './uploadTelemetryBatch';

const testEnv = functionsTest();
const wrappedUpload = testEnv.wrap(uploadTelemetryBatch);
const authed = (uid: string): unknown => ({ auth: { uid } });

const SAMPLE_PAYLOAD = JSON.stringify({
    resourceLogs: [{ scopeLogs: [{ logRecords: [{ body: { stringValue: 'ok' } }] }] }],
});

async function expectCode(
    call: () => Promise<unknown>,
    code: string,
    message?: string,
): Promise<void> {
    try {
        await call();
        expect.fail('Should have thrown');
    } catch (e: unknown) {
        const error = e as { code?: string; message?: string };
        expect(error.code).to.equal(code);
        if (message !== undefined) {
            expect(error.message).to.equal(message);
        }
    }
}

class RecordingForwarder implements OtlpHttpForwarder {
    readonly calls: Array<{ url: string; authHeader: string; payload: string }> = [];
    nextStatus = 200;
    nextOk = true;
    nextError: Error | null = null;

    async postLogs(url: string, authHeader: string, payload: string) {
        this.calls.push({ url, authHeader, payload });
        if (this.nextError) {
            throw this.nextError;
        }
        return { ok: this.nextOk, status: this.nextStatus };
    }
}

describe('uploadTelemetryBatch (ENC-354)', () => {
    afterEach(() => {
        resetEntitlementFirestoreGetter();
        resetTelemetryUploadDepsFactory();
    });

    after(() => {
        testEnv.cleanup();
    });

    describe('auth and entitlement boundaries', () => {
        it('rejects unauthenticated callers', async () => {
            await expectCode(
                () => wrappedUpload({ payload: SAMPLE_PAYLOAD }, {} as never),
                'unauthenticated',
            );
        });

        it('rejects authenticated callers without active entitlement', async () => {
            setEntitlementFirestoreGetter(async () => undefined);
            await expectCode(
                () => wrappedUpload({ payload: SAMPLE_PAYLOAD }, authed('alice') as never),
                'permission-denied',
                'Enclave subscription required.',
            );
        });

        it('accepts entitled callers and forwards with server-side secret header', async () => {
            setEntitlementFirestoreGetter(async (_uid, docId) =>
                docId === 'stripe' ? { active: true } : undefined,
            );
            const forwarder = new RecordingForwarder();
            const rateLimiter = new InMemoryTelemetryRateLimiter();
            setTelemetryUploadDepsFactory(() => ({
                config: {
                    endpointUrl: 'https://otlp-gateway.example.com/otlp',
                    apiKey: `glc_${Buffer.from('{"o":"12345"}').toString('base64')}`,
                },
                rateLimiter,
                forwarder,
                nowMs: 1_700_000_000_000,
            }));

            const result = await wrappedUpload(
                { payload: SAMPLE_PAYLOAD },
                authed('alice') as never,
            );
            expect(result).to.deep.equal({ accepted: true });
            expect(forwarder.calls).to.have.lengthOf(1);
            expect(forwarder.calls[0].url).to.equal(
                'https://otlp-gateway.example.com/otlp/v1/logs',
            );
            const token = `glc_${Buffer.from('{"o":"12345"}').toString('base64')}`;
            const expectedBasic = Buffer.from(`12345:${token}`, 'utf8').toString('base64');
            expect(forwarder.calls[0].authHeader).to.equal(`Basic ${expectedBasic}`);
            expect(forwarder.calls[0].payload).to.equal(SAMPLE_PAYLOAD);
        });
    });

    describe('payload validation', () => {
        it('rejects non-string, empty, and malformed JSON payloads', async () => {
            for (const bad of [undefined, null, 123, '', '   ', '{not json', '[]', '"str"']) {
                await expectCode(
                    async () => validateTelemetryPayload(bad),
                    'invalid-argument',
                );
            }
        });

        it('rejects missing, empty, or oversized resourceLogs arrays', async () => {
            await expectCode(
                async () => validateTelemetryPayload(JSON.stringify({})),
                'invalid-argument',
            );
            await expectCode(
                async () => validateTelemetryPayload(JSON.stringify({ resourceLogs: [] })),
                'invalid-argument',
            );
            const tooMany = Array.from({ length: MAX_TELEMETRY_RESOURCE_LOGS + 1 }, () => ({}));
            await expectCode(
                async () => validateTelemetryPayload(JSON.stringify({ resourceLogs: tooMany })),
                'invalid-argument',
            );
        });

        it('rejects payloads exceeding MAX_TELEMETRY_PAYLOAD_BYTES', async () => {
            const huge = JSON.stringify({
                resourceLogs: [{ filler: 'x'.repeat(MAX_TELEMETRY_PAYLOAD_BYTES + 64) }],
            });
            await expectCode(
                async () => validateTelemetryPayload(huge),
                'invalid-argument',
            );
        });
    });

    describe('config and auth header helpers', () => {
        it('enforces https endpoint and resolves /v1/logs path', async () => {
            expect(resolveOtlpLogsEndpoint('https://otlp.example.com/otlp/')).to.equal(
                'https://otlp.example.com/otlp/v1/logs',
            );
            expect(resolveOtlpLogsEndpoint('https://otlp.example.com/otlp/v1/logs')).to.equal(
                'https://otlp.example.com/otlp/v1/logs',
            );
            await expectCode(
                async () => resolveOtlpLogsEndpoint('http://insecure.example.com/otlp'),
                'failed-precondition',
            );
            await expectCode(
                async () => resolveOtlpLogsEndpoint('not-a-url'),
                'failed-precondition',
            );
        });

        it('reads OTLP config from env or fails precondition when missing', async () => {
            await expectCode(
                async () => readTelemetryOtlpConfig({}),
                'failed-precondition',
            );
            await expectCode(
                async () =>
                    readTelemetryOtlpConfig({
                        OTEL_EXPORTER_OTLP_ENDPOINT: 'https://otlp.example.com/otlp',
                    }),
                'failed-precondition',
            );
            const cfg = readTelemetryOtlpConfig({
                OTEL_EXPORTER_OTLP_ENDPOINT: 'https://otlp.example.com/otlp',
                OTEL_EXPORTER_OTLP_API_KEY: 'secret-key',
            });
            expect(cfg).to.deep.equal({
                endpointUrl: 'https://otlp.example.com/otlp/v1/logs',
                apiKey: 'secret-key',
            });
        });

        it('formats Basic, Bearer, glc_ with org, glc_ without org, and raw headers', () => {
            expect(buildOtlpAuthHeader('Basic abc')).to.equal('Basic abc');
            expect(buildOtlpAuthHeader('Bearer xyz')).to.equal('Bearer xyz');
            const withOrg = `glc_${Buffer.from('{"o":"987"}').toString('base64')}`;
            expect(buildOtlpAuthHeader(withOrg)).to.equal(
                `Basic ${Buffer.from(`987:${withOrg}`).toString('base64')}`,
            );
            const withoutOrg = `glc_${Buffer.from('{"n":"k"}').toString('base64')}`;
            expect(buildOtlpAuthHeader(withoutOrg)).to.equal(`Bearer ${withoutOrg}`);
            expect(buildOtlpAuthHeader('raw-b64')).to.equal('Basic raw-b64');
        });
    });

    describe('rate limiting and upstream error handling', () => {
        it('enforces per-user sliding window quota and recovers after window expiry', async () => {
            const forwarder = new RecordingForwarder();
            const rateLimiter = new InMemoryTelemetryRateLimiter();
            const config = {
                endpointUrl: 'https://otlp.example.com/otlp',
                apiKey: 'Bearer secret-token',
            };
            const t0 = 1_700_000_000_000;

            for (let i = 0; i < MAX_TELEMETRY_BATCHES_PER_WINDOW; i++) {
                await handleUploadTelemetryBatch(
                    'alice',
                    { payload: SAMPLE_PAYLOAD },
                    { config, rateLimiter, forwarder, nowMs: t0 + i * 1000 },
                );
            }

            await expectCode(
                () =>
                    handleUploadTelemetryBatch(
                        'alice',
                        { payload: SAMPLE_PAYLOAD },
                        { config, rateLimiter, forwarder, nowMs: t0 + 120_000 },
                    ),
                'resource-exhausted',
            );

            // Different user has an independent quota.
            const bobResult = await handleUploadTelemetryBatch(
                'bob',
                { payload: SAMPLE_PAYLOAD },
                { config, rateLimiter, forwarder, nowMs: t0 + 120_000 },
            );
            expect(bobResult).to.deep.equal({ accepted: true });

            // Alice recovers once the full sliding window expires.
            const recovered = await handleUploadTelemetryBatch(
                'alice',
                { payload: SAMPLE_PAYLOAD },
                {
                    config,
                    rateLimiter,
                    forwarder,
                    nowMs: t0 + TELEMETRY_RATE_LIMIT_WINDOW_MS + 120_000,
                },
            );
            expect(recovered).to.deep.equal({ accepted: true });
        });

        it('maps upstream non-2xx or network failures to unavailable without leaking secrets', async () => {
            const forwarder = new RecordingForwarder();
            forwarder.nextOk = false;
            forwarder.nextStatus = 429;
            const rateLimiter = new InMemoryTelemetryRateLimiter();
            const config = {
                endpointUrl: 'https://otlp.example.com/otlp',
                apiKey: 'Bearer super-secret-glc-token',
            };

            let caught: unknown;
            try {
                await handleUploadTelemetryBatch(
                    'alice',
                    { payload: SAMPLE_PAYLOAD },
                    { config, rateLimiter, forwarder, nowMs: 1_700_000_000_000 },
                );
            } catch (e) {
                caught = e;
            }
            const err = caught as { code?: string; message?: string };
            expect(err.code).to.equal('unavailable');
            expect(err.message).to.equal('Telemetry upstream upload failed.');
            expect(err.message).to.not.include('super-secret');

            forwarder.nextError = new Error('connect ETIMEDOUT with super-secret-glc-token');
            await expectCode(
                () =>
                    handleUploadTelemetryBatch(
                        'alice',
                        { payload: SAMPLE_PAYLOAD },
                        { config, rateLimiter, forwarder, nowMs: 1_700_000_001_000 },
                    ),
                'unavailable',
                'Telemetry upstream upload failed.',
            );
        });
    });
});
