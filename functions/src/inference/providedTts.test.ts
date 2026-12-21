import { expect } from 'chai';
import * as functions from 'firebase-functions/v1';
import 'mocha';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
} from '../security/httpProxyGuard';
import {
    handleProvidedTtsRequest,
    PROVIDED_TTS_COST_MICRO_USD,
    ProvidedTtsDeps,
} from './providedTts';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';
const PERIOD_END = Date.UTC(2027, 0, 1);
const ALLOWANCE_MICRO_USD = 50_000_000;

class FakeResponse implements HttpProxyResponseLike {
    statusCode = 0;
    body: unknown;
    headersSent = false;
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: Buffer[] = [];
    ended = false;
    private closeListeners: Array<() => void> = [];

    status(code: number): HttpProxyResponseLike {
        this.statusCode = code;
        return this;
    }
    json(body: unknown): void {
        this.body = body;
        this.headersSent = true;
    }
    writeHead(status: number, headers: Record<string, string>): HttpProxyResponseLike {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
        return this;
    }
    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(
            typeof chunk === 'string' ? Buffer.from(chunk) : Buffer.from(chunk),
        );
        return true;
    }
    end(): void {
        this.ended = true;
        this.headersSent = true;
    }
    on(event: string, listener: (...args: unknown[]) => void): void {
        if (event === 'close') {
            this.closeListeners.push(listener as () => void);
        }
    }
    emitClose(): void {
        for (const listener of this.closeListeners) {
            listener();
        }
    }
    audioBytes(): Buffer {
        return Buffer.concat(this.chunks);
    }
}

interface RecordedUpstreamCall {
    url: string;
    init: RequestInit | undefined;
}

interface TestDeps extends ProvidedTtsDeps {
    repo: UsageLedgerRepository;
    upstreamCalls: RecordedUpstreamCall[];
}

function streamingResponse(chunks: Uint8Array[]): Response {
    const stream = new ReadableStream<Uint8Array>({
        start(controller) {
            for (const chunk of chunks) {
                controller.enqueue(chunk);
            }
            controller.close();
        },
    });
    return new Response(stream, {
        status: 200,
        headers: { 'Content-Type': 'audio/mpeg' },
    });
}

function failingMidstreamResponse(failAfterChunks: number): Response {
    let index = 0;
    const stream = new ReadableStream<Uint8Array>({
        pull(controller) {
            if (index < failAfterChunks) {
                controller.enqueue(new Uint8Array([index + 1]));
                index += 1;
            } else {
                controller.error(new Error('upstream stream died'));
            }
        },
    });
    return new Response(stream, {
        status: 200,
        headers: { 'Content-Type': 'audio/mpeg' },
    });
}

function makeDeps(overrides: Partial<ProvidedTtsDeps> = {}): TestDeps {
    const repo = createInMemoryUsageLedgerRepository();
    const upstreamCalls: RecordedUpstreamCall[] = [];
    let reservationCounter = 0;
    const upstreamFetch: typeof fetch = async (url, init) => {
        upstreamCalls.push({ url: String(url), init });
        return streamingResponse([new Uint8Array([1, 2, 3]), new Uint8Array([4, 5])]);
    };
    return {
        verifyIdToken: async () => ({ uid: 'alice' }),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        upstreamFetch,
        getSecret: () => 'server-openai-key',
        nowMs: () => NOW,
        newReservationId: () => `res-${++reservationCounter}`,
        ...overrides,
        repo: (overrides.repo ?? repo) as UsageLedgerRepository,
        upstreamCalls,
    };
}

function request(
    body: unknown,
    overrides: Partial<HttpProxyRequestLike> = {},
): HttpProxyRequestLike {
    return {
        method: 'POST',
        headers: { authorization: 'Bearer [REDACTED]' },
        body,
        ...overrides,
    };
}

const VALID_BODY = { input: 'Hello world.', voice: 'alloy', model: 'tts-1' };

async function run(
    deps: ProvidedTtsDeps,
    req: HttpProxyRequestLike,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleProvidedTtsRequest(req, res, deps);
    return res;
}

async function seedSettledCompute(
    repo: UsageLedgerRepository,
    microUsd: number,
): Promise<void> {
    const period = {
        periodKey: PERIOD_KEY,
        allowanceMicroUsd: ALLOWANCE_MICRO_USD,
        periodEndMillis: PERIOD_END,
    };
    await repo.reserve({
        uid: 'alice',
        period,
        kind: 'compute',
        estimatedMicroUsd: Math.max(microUsd, 1),
        nowMs: NOW,
        holdTtlMs: 60_000,
        reservationId: 'seed-compute',
    });
    await repo.settle({
        uid: 'alice',
        periodKey: PERIOD_KEY,
        reservationId: 'seed-compute',
        actualMicroUsd: microUsd,
        outcome: 'completed',
        nowMs: NOW,
    });
}

describe('providedTts gates', () => {
    it('405 for non-POST', async () => {
        const res = await run(makeDeps(), request(VALID_BODY, { method: 'GET' }));
        expect(res.statusCode).to.equal(405);
    });

    it('401 without a bearer token or when verification throws', async () => {
        for (const deps of [
            makeDeps(),
            makeDeps({
                verifyIdToken: async () => {
                    throw new Error('revoked');
                },
            }),
        ]) {
            const res = await run(deps, request(VALID_BODY, { headers: {} }));
            expect(res.statusCode).to.equal(401);
            expect((res.body as { error: { code: string } }).error.code).to.equal(
                'unauthenticated',
            );
        }
    });

    it('403 entitlement_required when not entitled', async () => {
        const res = await run(
            makeDeps({
                assertEntitled: async () => {
                    throw new functions.https.HttpsError(
                        'permission-denied',
                        'Enclave subscription required.',
                    );
                },
            }),
            request(VALID_BODY),
        );
        expect(res.statusCode).to.equal(403);
        expect((res.body as { error: { code: string } }).error.code).to.equal(
            'entitlement_required',
        );
    });

    it('429 rate_limited when the shared limiter rejects', async () => {
        const res = await run(
            makeDeps({
                rateLimiter: {
                    assertAndRecord: async () => {
                        throw new functions.https.HttpsError(
                            'resource-exhausted',
                            'slow down',
                        );
                    },
                },
            }),
            request(VALID_BODY),
        );
        expect(res.statusCode).to.equal(429);
        expect((res.body as { error: { code: string } }).error.code).to.equal(
            'rate_limited',
        );
    });

    it('400 invalid_request for bad params before reserve or upstream', async () => {
        const deps = makeDeps();
        for (const body of [
            { input: '  ', voice: 'alloy' },
            { voice: 'alloy' },
            { input: 'x'.repeat(4097), voice: 'alloy' },
            { input: 'hello', voice: 'not-a-voice' },
            { input: 'hello', voice: 'alloy', model: 'gpt-5' },
            { input: 'hello', voice: 'alloy', response_format: 'opus' },
            { input: 42, voice: 'alloy' },
        ]) {
            const res = await run(deps, request(body));
            expect(res.statusCode).to.equal(400);
            expect((res.body as { error: { code: string } }).error.code).to.equal(
                'invalid_request',
            );
        }
        expect(deps.upstreamCalls).to.have.length(0);
        expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
    });

    it('503 tts_not_configured when the provider secret is unset or empty', async () => {
        for (const getSecret of [() => '', () => undefined]) {
            const deps = makeDeps({ getSecret });
            const res = await run(deps, request(VALID_BODY));
            expect(res.statusCode).to.equal(503);
            expect((res.body as { error: { code: string } }).error.code).to.equal(
                'tts_not_configured',
            );
            expect(deps.upstreamCalls).to.have.length(0);
            expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
        }
    });

    it('402 allowance_exhausted before upstream when the reserve fails', async () => {
        const deps = makeDeps();
        await seedSettledCompute(deps.repo, ALLOWANCE_MICRO_USD - 1000);
        const res = await run(deps, request(VALID_BODY));
        expect(res.statusCode).to.equal(402);
        expect((res.body as { error: { code: string } }).error.code).to.equal(
            'allowance_exhausted',
        );
        expect(deps.upstreamCalls).to.have.length(0);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(ALLOWANCE_MICRO_USD - 1000);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});

describe('providedTts streaming charges', () => {
    it('streams byte-identical audio, sends the secret upstream only, and settles the fixed charge', async () => {
        const deps = makeDeps();
        const res = await run(deps, request(VALID_BODY));
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.writeHeadHeaders['Content-Type']).to.equal('audio/mpeg');
        expect(res.audioBytes().equals(Buffer.from([1, 2, 3, 4, 5]))).to.equal(true);
        expect(res.ended).to.equal(true);
        expect(JSON.stringify(res.body ?? '')).to.not.contain('server-openai-key');

        expect(deps.upstreamCalls).to.have.length(1);
        expect(deps.upstreamCalls[0].url).to.equal(
            'https://api.openai.com/v1/audio/speech',
        );
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers.Authorization).to.equal('Bearer server-openai-key');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            model: 'tts-1',
            input: 'Hello world.',
            voice: 'alloy',
            response_format: 'mp3',
        });

        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(PROVIDED_TTS_COST_MICRO_USD);
        expect(summary?.settledTokensMicroUsd).to.equal(0);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('defaults voice/model/format and forwards pcm when requested', async () => {
        const deps = makeDeps();
        const res = await run(
            deps,
            request({ text: 'hi', response_format: 'pcm' }),
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.writeHeadHeaders['Content-Type']).to.contain('audio/pcm');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            model: 'tts-1',
            input: 'hi',
            voice: 'alloy',
            response_format: 'pcm',
        });
    });

    it('releases with no charge on upstream error status before any byte', async () => {
        const deps = makeDeps({
            upstreamFetch: async () =>
                new Response(JSON.stringify({ error: 'secret upstream detail' }), {
                    status: 500,
                }),
        });
        const res = await run(deps, request(VALID_BODY));
        expect(res.statusCode).to.equal(502);
        expect((res.body as { error: { code: string } }).error.code).to.equal(
            'upstream_error',
        );
        expect(JSON.stringify(res.body)).to.not.contain('secret upstream detail');
        expect(res.audioBytes()).to.have.length(0);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('releases with no charge when the upstream fetch throws', async () => {
        const deps = makeDeps({
            upstreamFetch: async () => {
                throw new Error('network down');
            },
        });
        const res = await run(deps, request(VALID_BODY));
        expect(res.statusCode).to.equal(502);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('settles as aborted when the stream fails after bytes flowed', async () => {
        const deps = makeDeps({
            upstreamFetch: async () => failingMidstreamResponse(2),
        });
        const res = await run(deps, request(VALID_BODY));
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.audioBytes().equals(Buffer.from([1, 2]))).to.equal(true);
        expect(res.ended).to.equal(true);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(PROVIDED_TTS_COST_MICRO_USD);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('releases when the stream fails before the first byte', async () => {
        const deps = makeDeps({
            upstreamFetch: async () => failingMidstreamResponse(0),
        });
        const res = await run(deps, request(VALID_BODY));
        expect(res.audioBytes()).to.have.length(0);
        expect(res.ended).to.equal(true);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('aborts the upstream when the client disconnects mid-stream', async () => {
        let upstreamAborted = false;
        const deps = makeDeps({
            upstreamFetch: async (_url, init) => {
                const signal = (init as RequestInit).signal as AbortSignal;
                const stream = new ReadableStream<Uint8Array>({
                    start(controller) {
                        controller.enqueue(new Uint8Array([9]));
                        signal.addEventListener('abort', () => {
                            upstreamAborted = true;
                            controller.error(new Error('aborted'));
                        });
                    },
                });
                return new Response(stream, { status: 200 });
            },
        });
        const res = new FakeResponse();
        const pending = handleProvidedTtsRequest(request(VALID_BODY), res, deps);
        // Let the first chunk land, then simulate the client going away.
        await new Promise((resolve) => setTimeout(resolve, 10));
        res.emitClose();
        await pending;
        expect(upstreamAborted).to.equal(true);
        // Bytes had flowed before the disconnect: settle, never release twice.
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(PROVIDED_TTS_COST_MICRO_USD);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});
