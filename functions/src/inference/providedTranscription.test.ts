import { expect } from 'chai';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
} from '../security/httpProxyGuard';
import {
    handleProvidedTranscriptionRequest,
    ProvidedTranscriptionDeps,
    TRANSCRIPTION_RESERVE_MICRO_USD,
    transcriptionCostMicroUsd,
} from './providedTranscription';
import { createInMemoryUsageLedgerRepository } from './usageLedger';
import { createUsageMeter } from './usageMeter';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';

class FakeResponse implements HttpProxyResponseLike {
    statusCode = 0;
    body: unknown;
    headersSent = false;
    status(code: number): HttpProxyResponseLike {
        this.statusCode = code;
        return this;
    }
    json(body: unknown): void {
        this.body = body;
        this.headersSent = true;
    }
    writeHead(): HttpProxyResponseLike {
        return this;
    }
    write(): boolean {
        return true;
    }
    end(): void {
        this.headersSent = true;
    }
    on(): void {}
    errorCode(): string {
        return (this.body as { error: { code: string } }).error.code;
    }
}

interface Harness {
    deps: ProvidedTranscriptionDeps;
    repo: ReturnType<typeof createInMemoryUsageLedgerRepository>;
    fetchCalls: unknown[];
    settled: { actualMicroUsd?: number }[];
    released: number;
}

function makeHarness(overrides: Partial<ProvidedTranscriptionDeps> = {}, upstreamStatus = 200): Harness {
    const repo = createInMemoryUsageLedgerRepository();
    const meter = createUsageMeter({
        repo,
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => NOW,
        newReservationId: () => 'res-1',
    });
    const fetchCalls: unknown[] = [];
    const settled: { actualMicroUsd?: number }[] = [];
    let released = 0;
    const upstreamFetch = (async (...args: unknown[]) => {
        fetchCalls.push(args);
        return {
            status: upstreamStatus,
            json: async () => ({ text: 'hello world', language: 'en', duration: 2.2 }),
            text: async () => '',
        } as unknown as Response;
    }) as unknown as typeof fetch;
    const deps: ProvidedTranscriptionDeps = {
        verifyIdToken: async () => ({ uid: 'alice' }),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        usageMeter: {
            ...meter,
            settleUsage: async (input) => {
                settled.push(input);
                return meter.settleUsage(input);
            },
            releaseUsage: async (input) => {
                released += 1;
                return meter.releaseUsage(input);
            },
        },
        getApiKey: () => 'test-key',
        upstreamFetch,
        nowMs: () => NOW,
        ...overrides,
    };
    return {
        deps,
        repo,
        fetchCalls,
        settled,
        get released() {
            return released;
        },
    } as Harness;
}

function request(overrides: Partial<HttpProxyRequestLike> = {}): HttpProxyRequestLike {
    return {
        method: 'POST',
        headers: { authorization: 'Bearer [REDACTED]', 'content-type': 'audio/wav' },
        rawBody: Buffer.from('RIFFfake-wav-bytes'),
        ...overrides,
    };
}

async function run(req: HttpProxyRequestLike, deps: ProvidedTranscriptionDeps): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleProvidedTranscriptionRequest(req, res, deps);
    return res;
}

function permissionDenied(): Error {
    const error = new Error('denied') as Error & { code: string };
    error.code = 'permission-denied';
    return error;
}

function resourceExhausted(): Error {
    const error = new Error('slow down') as Error & { code: string };
    error.code = 'resource-exhausted';
    return error;
}

describe('providedTranscription (ENC-1157)', () => {
    it('400 on empty body before auth', async () => {
        const h = makeHarness();
        const res = await run(request({ rawBody: Buffer.alloc(0), headers: {} }), h.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorCode()).to.equal('invalid_audio');
        expect(h.fetchCalls).to.have.lengthOf(0);
    });

    it('400 on unsupported content type', async () => {
        const h = makeHarness();
        const res = await run(
            request({ headers: { authorization: 'Bearer [REDACTED]', 'content-type': 'application/json' } }),
            h.deps,
        );
        expect(res.statusCode).to.equal(400);
    });

    it('401 when no bearer token', async () => {
        const h = makeHarness();
        const res = await run(request({ headers: { 'content-type': 'audio/wav' } }), h.deps);
        expect(res.statusCode).to.equal(401);
        expect(h.fetchCalls).to.have.lengthOf(0);
    });

    it('403 when not entitled', async () => {
        const h = makeHarness({
            assertEntitled: async () => {
                throw permissionDenied();
            },
        });
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(403);
        expect(res.errorCode()).to.equal('entitlement_required');
    });

    it('429 when rate limited', async () => {
        const h = makeHarness({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw resourceExhausted();
                },
            },
        });
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(429);
        expect(res.errorCode()).to.equal('rate_limited');
    });

    it('503 with no charge when secret unset', async () => {
        const h = makeHarness({ getApiKey: () => undefined });
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(503);
        expect(res.errorCode()).to.equal('transcription_unavailable');
        expect(h.fetchCalls).to.have.lengthOf(0);
        expect(await h.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
    });

    it('402 before upstream when allowance exhausted', async () => {
        const base = makeHarness();
        const h = makeHarness({
            usageMeter: {
                ...base.deps.usageMeter,
                reserveCompute: async () => ({
                    ok: false as const,
                    code: 'allowance_exhausted' as const,
                    periodKey: PERIOD_KEY,
                    period: { periodKey: PERIOD_KEY, allowanceMicroUsd: 0, periodEndMillis: NOW },
                }),
            },
        });
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(402);
        expect(res.errorCode()).to.equal('allowance_exhausted');
        expect(h.fetchCalls).to.have.lengthOf(0);
    });

    it('success settles Compute at duration-priced cost', async () => {
        const h = makeHarness();
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal({ ok: true, text: 'hello world', language: 'en', durationSeconds: 2.2 });
        expect(h.settled).to.have.lengthOf(1);
        expect(h.settled[0].actualMicroUsd).to.equal(transcriptionCostMicroUsd(2.2));
        expect(transcriptionCostMicroUsd(2.2)).to.equal(300);
        const entry = await h.repo.getEntry('alice', PERIOD_KEY, 'res-1');
        expect(entry?.kind).to.equal('compute');
        expect(entry?.costMicroUsd).to.equal(300);
    });

    it('upstream failure releases hold and returns 502 with no charge', async () => {
        const h = makeHarness({}, 500);
        const res = await run(request(), h.deps);
        expect(res.statusCode).to.equal(502);
        expect(res.errorCode()).to.equal('upstream_error');
        expect(h.settled).to.have.lengthOf(0);
        expect(await h.repo.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        expect(await h.repo.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
    });

    it('cost helper falls back to reserve estimate without duration', () => {
        expect(transcriptionCostMicroUsd(undefined)).to.equal(TRANSCRIPTION_RESERVE_MICRO_USD);
        expect(transcriptionCostMicroUsd(0)).to.equal(TRANSCRIPTION_RESERVE_MICRO_USD);
    });
});
