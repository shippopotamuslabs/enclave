import { expect } from 'chai';
import { logger } from 'firebase-functions';
import * as functions from 'firebase-functions/v1';
import 'mocha';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
} from '../security/httpProxyGuard';
import {
    EXA_SEARCH_COST_MICRO_USD,
    handleProvidedSearchRequest,
    ProvidedSearchDeps,
    ProvidedSearchOperationId,
    TAVILY_SEARCH_COST_MICRO_USD,
    X_SEARCH_COST_MICRO_USD,
} from './providedSearch';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';
const PERIOD_END = Date.UTC(2027, 0, 1);
const ALLOWANCE_MICRO_USD = 50_000_000;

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
}

interface RecordedUpstreamCall {
    url: string;
    init: RequestInit | undefined;
}

interface TestDeps extends ProvidedSearchDeps {
    repo: UsageLedgerRepository;
    upstreamCalls: RecordedUpstreamCall[];
}

function makeDeps(overrides: Partial<ProvidedSearchDeps> = {}): TestDeps {
    const repo = createInMemoryUsageLedgerRepository();
    const upstreamCalls: RecordedUpstreamCall[] = [];
    let reservationCounter = 0;
    const upstreamFetch: typeof fetch = async (url, init) => {
        upstreamCalls.push({ url: String(url), init });
        return new Response(
            JSON.stringify({
                results: [
                    { title: 'T', url: 'https://example.com/a', content: 'C', score: 0.5 },
                ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } },
        );
    };
    return {
        verifyIdToken: async () => ({ uid: 'alice' }),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        upstreamFetch,
        secrets: {
            tavily: () => 'server-tavily-key',
            exa: () => 'server-exa-key',
            x: () => 'server-x-key',
        },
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

async function run(
    deps: ProvidedSearchDeps,
    operation: ProvidedSearchOperationId,
    req: HttpProxyRequestLike,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleProvidedSearchRequest(req, res, deps, operation);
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

describe('providedSearch gates', () => {
    it('405 for non-POST', async () => {
        const res = await run(makeDeps(), 'tavily_search', request({ query: 'cats' }, { method: 'GET' }));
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
            const res = await run(deps, 'tavily_search', request({ query: 'cats' }, { headers: {} }));
            expect(res.statusCode).to.equal(401);
            expect((res.body as { error: { code: string } }).error.code).to.equal('unauthenticated');
        }
    });

    it('logs gate rejection reason and authErrorCode on 401 (ENC-1327)', async () => {
        const logged: Array<{ msg: unknown; meta: Record<string, unknown> }> = [];
        const origWarn = logger.warn;
        (logger as { warn: typeof logger.warn }).warn = ((
            msg: unknown,
            meta: Record<string, unknown>,
        ) => {
            logged.push({ msg, meta });
        }) as typeof logger.warn;
        try {
            const missingBearerRes = await run(makeDeps(), 'tavily_search', request({ query: 'cats' }, { headers: {} }));
            expect(missingBearerRes.statusCode).to.equal(401);
            const expiredError = Object.assign(new Error('expired'), { code: 'auth/id-token-expired' });
            const verifyFailedRes = await run(
                makeDeps({
                    verifyIdToken: async () => {
                        throw expiredError;
                    },
                }),
                'tavily_search',
                request({ query: 'cats' }),
            );
            expect(verifyFailedRes.statusCode).to.equal(401);
        } finally {
            (logger as { warn: typeof logger.warn }).warn = origWarn;
        }
        const gateLogs = logged.filter((entry) => entry.msg === 'provided search: gate rejected');
        expect(gateLogs).to.have.lengthOf(2);
        expect(gateLogs[0]!.meta).to.deep.equal({
            operation: 'tavily_search',
            status: 401,
            gateCode: 'unauthenticated',
            reason: 'missing_bearer',
        });
        expect(gateLogs[1]!.meta).to.deep.equal({
            operation: 'tavily_search',
            status: 401,
            gateCode: 'unauthenticated',
            reason: 'verify_failed',
            authErrorCode: 'auth/id-token-expired',
        });
    });

    it('403 entitlement_required when not entitled', async () => {
        const res = await run(
            makeDeps({
                assertEntitled: async () => {
                    throw new functions.https.HttpsError('permission-denied', 'Enclave subscription required.');
                },
            }),
            'tavily_search',
            request({ query: 'cats' }),
        );
        expect(res.statusCode).to.equal(403);
        expect((res.body as { error: { code: string } }).error.code).to.equal('entitlement_required');
    });

    it('429 rate_limited when the shared limiter rejects', async () => {
        const res = await run(
            makeDeps({
                rateLimiter: {
                    assertAndRecord: async () => {
                        throw new functions.https.HttpsError('resource-exhausted', 'slow down');
                    },
                },
            }),
            'tavily_search',
            request({ query: 'cats' }),
        );
        expect(res.statusCode).to.equal(429);
        expect((res.body as { error: { code: string } }).error.code).to.equal('rate_limited');
    });

    it('400 invalid_request for bad params before reserve or upstream', async () => {
        const deps = makeDeps();
        for (const [operation, body] of [
            ['tavily_search', { query: '  ' }],
            ['tavily_search', {}],
            ['tavily_extract', { urls: [] }],
            ['tavily_extract', { urls: ['ftp://example.com/a'] }],
            ['tavily_extract', { urls: ['https://example.com/a'], extract_depth: 'deep' }],
            ['exa_search', { query: 42 }],
            ['exa_contents', { urls: 'https://example.com/a' }],
            ['x_search', { query: 'cats', sortOrder: 'newest' }],
        ] as Array<[ProvidedSearchOperationId, unknown]>) {
            const res = await run(deps, operation, request(body));
            expect(res.statusCode, operation).to.equal(400);
            expect((res.body as { error: { code: string } }).error.code).to.equal('invalid_request');
        }
        expect(deps.upstreamCalls).to.have.length(0);
        expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
    });

    it('503 search_not_configured when the provider secret is unset or empty', async () => {
        for (const tavily of [() => '', () => undefined]) {
            const deps = makeDeps({ secrets: { tavily, exa: () => 'k', x: () => 'k' } });
            const res = await run(deps, 'tavily_search', request({ query: 'cats' }));
            expect(res.statusCode).to.equal(503);
            expect((res.body as { error: { code: string } }).error.code).to.equal('search_not_configured');
            expect(deps.upstreamCalls).to.have.length(0);
            expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
        }
    });

    it('402 allowance_exhausted before upstream when the reserve fails', async () => {
        const deps = makeDeps();
        await seedSettledCompute(deps.repo, ALLOWANCE_MICRO_USD - 1000);
        const res = await run(deps, 'tavily_search', request({ query: 'cats' }));
        expect(res.statusCode).to.equal(402);
        expect((res.body as { error: { code: string } }).error.code).to.equal('allowance_exhausted');
        expect(deps.upstreamCalls).to.have.length(0);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(ALLOWANCE_MICRO_USD - 1000);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});

describe('providedSearch success charges', () => {
    it('tavily_search settles the fixed Compute charge and passes the upstream body through', async () => {
        const deps = makeDeps();
        const res = await run(deps, 'tavily_search', request({ query: 'cats' }));
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal({
            results: [{ title: 'T', url: 'https://example.com/a', content: 'C', score: 0.5 }],
        });
        expect(JSON.stringify(res.body)).to.not.contain('server-tavily-key');

        expect(deps.upstreamCalls).to.have.length(1);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.tavily.com/search');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            query: 'cats',
            api_key: 'server-tavily-key',
        });

        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(TAVILY_SEARCH_COST_MICRO_USD);
        expect(summary?.settledTokensMicroUsd).to.equal(0);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('exa_search sends the x-api-key header and settles its charge', async () => {
        const deps = makeDeps();
        const res = await run(deps, 'exa_search', request({ query: 'dogs' }));
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.exa.ai/search');
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers['x-api-key']).to.equal('server-exa-key');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            query: 'dogs',
            type: 'auto',
            num_results: 10,
            contents: { highlights: true },
        });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(EXA_SEARCH_COST_MICRO_USD);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('x_search builds the recent-search URL with discovery filters and settles its charge', async () => {
        const deps = makeDeps();
        const res = await run(deps, 'x_search', request({ query: 'launch', sortOrder: 'recency' }));
        expect(res.statusCode).to.equal(200);
        const called = new URL(deps.upstreamCalls[0].url);
        expect(called.origin + called.pathname).to.equal('https://api.x.com/2/tweets/search/recent');
        expect(called.searchParams.get('query')).to.equal('launch -is:retweet -is:nullcast');
        expect(called.searchParams.get('sort_order')).to.equal('recency');
        expect(called.searchParams.get('max_results')).to.equal('100');
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers.Authorization).to.equal('Bearer '.concat('server-x-key'));
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(X_SEARCH_COST_MICRO_USD);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('tavily_extract defaults depth/format like the Android client', async () => {
        const deps = makeDeps();
        const res = await run(
            deps,
            'tavily_extract',
            request({ urls: ['https://example.com/a'] }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.tavily.com/extract');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            urls: ['https://example.com/a'],
            api_key: 'server-tavily-key',
            extract_depth: 'basic',
            format: 'markdown',
        });
    });
});

describe('providedSearch upstream failures', () => {
    it('502 upstream_error and no charge when upstream returns an error status', async () => {
        const upstreamFetch: typeof fetch = async () =>
            new Response(JSON.stringify({ error: 'provider boom' }), { status: 500 });
        const deps = makeDeps({ upstreamFetch });
        const res = await run(deps, 'tavily_search', request({ query: 'cats' }));
        expect(res.statusCode).to.equal(502);
        expect((res.body as { error: { code: string } }).error.code).to.equal('upstream_error');
        expect(JSON.stringify(res.body)).to.not.contain('provider boom');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 upstream_error and no charge when the upstream fetch throws', async () => {
        const upstreamFetch: typeof fetch = async () => {
            throw new Error('network down');
        };
        const deps = makeDeps({ upstreamFetch });
        const res = await run(deps, 'exa_search', request({ query: 'cats' }));
        expect(res.statusCode).to.equal(502);
        expect((res.body as { error: { code: string } }).error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });
});
