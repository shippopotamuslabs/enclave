import { expect } from 'chai';
import * as functions from 'firebase-functions/v1';
import 'mocha';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
} from '../security/httpProxyGuard';
import { captureWarnLogs, expectGateRejectionLogs } from './inferenceTestFakes';
import { handleProvidedUsageRequest, ProvidedUsageDeps } from './providedUsage';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';
const PERIOD_END = Date.UTC(2027, 0, 1);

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

interface TestDeps extends ProvidedUsageDeps {
    repo: UsageLedgerRepository;
    summaryQueries: string[];
}

function makeDeps(overrides: Partial<ProvidedUsageDeps> = {}): TestDeps {
    const repo = createInMemoryUsageLedgerRepository();
    const summaryQueries: string[] = [];
    const trackingRepo: UsageLedgerRepository = {
        ...repo,
        getSummary: async (uid, periodKey) => {
            summaryQueries.push(`${uid}/${periodKey}`);
            return repo.getSummary(uid, periodKey);
        },
    };
    return {
        verifyIdToken: async () => ({ uid: 'alice' }),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => NOW,
        ...overrides,
        repo: (overrides.repo ?? trackingRepo) as UsageLedgerRepository,
        summaryQueries,
    };
}

function request(overrides: Partial<HttpProxyRequestLike> = {}): HttpProxyRequestLike {
    return {
        method: 'GET',
        headers: { authorization: 'Bearer valid-token' },
        ...overrides,
    };
}

async function seedSummary(
    repo: UsageLedgerRepository,
    settledTokens: number,
    settledCompute: number,
    reservedTokens = 0,
    reservedCompute = 0,
): Promise<void> {
    const period = {
        periodKey: PERIOD_KEY,
        allowanceMicroUsd: 50_000_000,
        periodEndMillis: PERIOD_END,
    };
    await repo.reserve({
        uid: 'alice',
        period,
        kind: 'tokens',
        estimatedMicroUsd: Math.max(settledTokens, 1),
        nowMs: NOW,
        holdTtlMs: 60_000,
        reservationId: 'seed-tokens',
    });
    await repo.settle({
        uid: 'alice',
        periodKey: PERIOD_KEY,
        reservationId: 'seed-tokens',
        actualMicroUsd: settledTokens,
        outcome: 'completed',
        nowMs: NOW,
    });
    await repo.reserve({
        uid: 'alice',
        period,
        kind: 'compute',
        estimatedMicroUsd: Math.max(settledCompute + reservedCompute, 1),
        nowMs: NOW,
        holdTtlMs: 60_000,
        reservationId: 'seed-compute',
    });
    await repo.settle({
        uid: 'alice',
        periodKey: PERIOD_KEY,
        reservationId: 'seed-compute',
        actualMicroUsd: settledCompute,
        outcome: 'completed',
        nowMs: NOW,
    });
    if (reservedCompute > 0) {
        await repo.reserve({
            uid: 'alice',
            period,
            kind: 'compute',
            estimatedMicroUsd: reservedCompute,
            nowMs: NOW,
            holdTtlMs: 60_000,
            reservationId: 'seed-reserved',
        });
    }
    if (reservedTokens > 0) {
        await repo.reserve({
            uid: 'alice',
            period,
            kind: 'tokens',
            estimatedMicroUsd: reservedTokens,
            nowMs: NOW,
            holdTtlMs: 60_000,
            reservationId: 'seed-reserved-tokens',
        });
    }
}

describe('providedUsage auth', () => {
    it('401 without a Bearer [REDACTED] or when verification throws', async () => {
        for (const deps of [
            makeDeps(),
            makeDeps({
                verifyIdToken: async () => {
                    throw new Error('revoked');
                },
            }),
        ]) {
            for (const headers of [{}, { authorization: 'raw-token' }]) {
                const res = new FakeResponse();
                await handleProvidedUsageRequest(request({ headers }), res, deps);
                expect(res.statusCode).to.equal(401);
                expect(res.body).to.deep.equal({
                    error: { code: 'unauthenticated', message: 'User must be logged in to view usage.' },
                });
            }
        }
    });

    it('logs gate rejection reason and authErrorCode on 401/403/429 (ENC-1327)', async () => {
        const { logged } = await captureWarnLogs(async () => {
            const missingBearerRes = new FakeResponse();
            await handleProvidedUsageRequest(request({ headers: {} }), missingBearerRes, makeDeps());
            expect(missingBearerRes.statusCode).to.equal(401);
            const badTokenRes = new FakeResponse();
            await handleProvidedUsageRequest(
                request({ headers: { authorization: 'Bearer bad-token' } }),
                badTokenRes,
                makeDeps({
                    verifyIdToken: async () => {
                        throw Object.assign(new Error('revoked'), { code: 'auth/id-token-revoked' });
                    },
                }),
            );
            expect(badTokenRes.statusCode).to.equal(401);
        });
        const gateLogs = expectGateRejectionLogs(logged, 'provided usage: gate rejected', [
            { status: 401, gateCode: 'unauthenticated', reason: 'missing_bearer' },
            {
                status: 401,
                gateCode: 'unauthenticated',
                reason: 'verify_failed',
                authErrorCode: 'auth/id-token-revoked',
            },
        ]);
        expect(JSON.stringify(gateLogs)).to.not.include('bad-token');
        const { logged: refusedLogs } = await captureWarnLogs(async () => {
            const notEntitledRes = new FakeResponse();
            await handleProvidedUsageRequest(
                request(),
                notEntitledRes,
                makeDeps({
                    assertEntitled: async () => {
                        throw new functions.https.HttpsError('permission-denied', 'Enclave subscription required.');
                    },
                }),
            );
            expect(notEntitledRes.statusCode).to.equal(403);
            const rateLimitedRes = new FakeResponse();
            await handleProvidedUsageRequest(
                request(),
                rateLimitedRes,
                makeDeps({
                    rateLimiter: {
                        assertAndRecord: async () => {
                            throw new functions.https.HttpsError('resource-exhausted', 'slow down');
                        },
                    },
                }),
            );
            expect(rateLimitedRes.statusCode).to.equal(429);
        });
        expectGateRejectionLogs(refusedLogs, 'provided usage: gate rejected', [
            { status: 403, gateCode: 'permission-denied', reason: 'permission-denied' },
            { status: 429, gateCode: 'resource-exhausted', reason: 'resource-exhausted' },
        ]);
    });

    it('405 for non-GET', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(request({ method: 'POST' }), res, makeDeps());
        expect(res.statusCode).to.equal(405);
    });

    it('403 entitlement_required when not entitled', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(
            request(),
            res,
            makeDeps({
                assertEntitled: async () => {
                    throw new functions.https.HttpsError('permission-denied', 'Enclave subscription required.');
                },
            }),
        );
        expect(res.statusCode).to.equal(403);
        expect(res.body).to.deep.include({
            error: { code: 'entitlement_required', message: 'Enclave subscription required.' },
        });
    });

    it('500 when the entitlement assert fails unexpectedly', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(
            request(),
            res,
            makeDeps({
                assertEntitled: async () => {
                    throw new Error('firestore down');
                },
            }),
        );
        expect(res.statusCode).to.equal(500);
    });

    it('429 rate_limited when the limiter rejects', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(
            request(),
            res,
            makeDeps({
                rateLimiter: {
                    assertAndRecord: async () => {
                        throw new functions.https.HttpsError('resource-exhausted', 'slow down');
                    },
                },
            }),
        );
        expect(res.statusCode).to.equal(429);
        expect(res.body).to.deep.include({
            error: { code: 'rate_limited', message: 'Usage check rate limit exceeded. Please try again later.' },
        });
    });
});

describe('providedUsage summary', () => {
    it('returns the caller-scoped monthly split with exact remaining math', async () => {
        const deps = makeDeps();
        await seedSummary(deps.repo, 12_500_000, 3_250_000, 0, 750_000);
        const res = new FakeResponse();
        await handleProvidedUsageRequest(request(), res, deps);
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal({
            ok: true,
            periodKey: PERIOD_KEY,
            planKey: 'freeAccess',
            allowanceMicroUsd: 50_000_000,
            settledTokensMicroUsd: 12_500_000,
            settledComputeMicroUsd: 3_250_000,
            reservedTokensMicroUsd: 0,
            reservedComputeMicroUsd: 750_000,
            remainingMicroUsd: 50_000_000 - 12_500_000 - 3_250_000 - 750_000,
            periodEndMillis: PERIOD_END,
        });
        expect(deps.summaryQueries).to.deep.equal([`alice/${PERIOD_KEY}`]);
    });

    it('zero usage before any settle still returns the full allowance', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(request(), res, makeDeps());
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.include({
            ok: true,
            planKey: 'freeAccess',
            allowanceMicroUsd: 50_000_000,
            settledTokensMicroUsd: 0,
            settledComputeMicroUsd: 0,
            reservedTokensMicroUsd: 0,
            reservedComputeMicroUsd: 0,
            remainingMicroUsd: 50_000_000,
        });
    });

    it('500 when entitled but no finite allowance resolves', async () => {
        const res = new FakeResponse();
        await handleProvidedUsageRequest(
            request(),
            res,
            makeDeps({
                getEntitlementDocs: async () => ({ stripe: { active: true } }),
            }),
        );
        expect(res.statusCode).to.equal(500);
    });
});
