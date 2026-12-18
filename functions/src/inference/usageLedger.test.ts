import { expect } from 'chai';
import 'mocha';
import { CatalogModel, resolveCatalogModel } from './catalog';
import { estimatePromptTokens, estimateTokensRequestMicroUsd } from './reserveEstimator';
import {
    createInMemoryUsageLedgerRepository,
    MAX_HOLD_TTL_MS,
    ReservationIdReusedError,
    ReserveUsageInput,
    UsageLedgerRepository,
    usdToMicro,
    usdToMicroCeil,
} from './usageLedger';
import { createUsageMeter, UsageAllowanceUnresolvedError } from './usageMeter';

const PERIOD_END = Date.UTC(2027, 0, 1);

function reserveInput(overrides: Partial<ReserveUsageInput> = {}): ReserveUsageInput {
    return {
        uid: 'alice',
        period: {
            periodKey: 'm_2026-12',
            allowanceMicroUsd: 1_000_000,
            periodEndMillis: PERIOD_END,
        },
        kind: 'tokens',
        model: 'openai/gpt-5',
        estimatedMicroUsd: 250_000,
        nowMs: 1_000,
        holdTtlMs: 60_000,
        reservationId: 'res-1',
        ...overrides,
    };
}

describe('usageLedger reserve', () => {
    it('creates summary and hold with exact micro math', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const result = await repo.reserve(reserveInput());
        expect(result.ok).to.equal(true);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary).to.deep.equal({
            allowanceMicroUsd: 1_000_000,
            settledTokensMicroUsd: 0,
            settledComputeMicroUsd: 0,
            reservedTokensMicroUsd: 250_000,
            reservedComputeMicroUsd: 0,
            periodStartMillis: 1_000,
            periodEndMillis: PERIOD_END,
            updatedAt: 1_000,
        });
        const hold = await repo.getHold('alice', 'm_2026-12', 'res-1');
        expect(hold).to.deep.equal({
            kind: 'tokens',
            model: 'openai/gpt-5',
            reservedMicroUsd: 250_000,
            createdAtMillis: 1_000,
            expiresAtMillis: 61_000,
        });
    });

    it('rejects over-allowance typed and writes nothing', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const result = await repo.reserve(reserveInput({ estimatedMicroUsd: 1_000_001 }));
        expect(result).to.deep.equal({
            ok: false,
            code: 'allowance_exhausted',
            periodKey: 'm_2026-12',
        });
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
    });

    it('boundary: exactly at allowance succeeds, +1 micro fails', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const atAllowance = reserveInput({
            period: { periodKey: 'm_2026-12', allowanceMicroUsd: 1_000, periodEndMillis: PERIOD_END },
            estimatedMicroUsd: 1_000,
        });
        expect((await repo.reserve(atAllowance)).ok).to.equal(true);
        const over = await repo.reserve(
            reserveInput({
                reservationId: 'res-2',
                estimatedMicroUsd: 1,
                period: {
                    periodKey: 'm_2026-12',
                    allowanceMicroUsd: 1_000,
                    periodEndMillis: PERIOD_END,
                },
            }),
        );
        expect(over.ok).to.equal(false);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.reservedTokensMicroUsd).to.equal(1_000);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-2')).to.equal(undefined);
    });

    it('throws on non-positive or non-integer estimates', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        for (const bad of [0, -5, 1.5, Number.NaN]) {
            let caught: unknown;
            try {
                await repo.reserve(reserveInput({ estimatedMicroUsd: bad }));
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(Error);
        }
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
    });

    it('rejects path segments containing "/" and writes nothing', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const attempts: Array<() => Promise<unknown>> = [
            () => repo.reserve(reserveInput({ uid: 'a/b' })),
            () =>
                repo.reserve(
                    reserveInput({
                        period: {
                            periodKey: 'm/2026-12',
                            allowanceMicroUsd: 1_000_000,
                            periodEndMillis: PERIOD_END,
                        },
                    }),
                ),
            () => repo.reserve(reserveInput({ reservationId: 'res/1' })),
            () =>
                repo.settle({
                    uid: 'alice',
                    periodKey: 'm/2026-12',
                    reservationId: 'res-1',
                    outcome: 'completed',
                    nowMs: 5_000,
                }),
            () =>
                repo.release({
                    uid: 'alice',
                    periodKey: 'm_2026-12',
                    reservationId: 'res/1',
                    nowMs: 5_000,
                }),
        ];
        for (const attempt of attempts) {
            let caught: unknown;
            try {
                await attempt();
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(Error);
        }
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
        expect(await repo.getEntry('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
    });

    it('concurrent reserves never exceed allowance', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const inputs = Array.from({ length: 10 }, (_, i) =>
            reserveInput({
                reservationId: `res-${i}`,
                estimatedMicroUsd: 300,
                period: {
                    periodKey: 'm_2026-12',
                    allowanceMicroUsd: 1_000,
                    periodEndMillis: PERIOD_END,
                },
            }),
        );
        const results = await Promise.all(inputs.map((input) => repo.reserve(input)));
        const okCount = results.filter((r) => r.ok).length;
        const rejectedCount = results.filter((r) => !r.ok).length;
        expect(okCount).to.equal(3);
        expect(rejectedCount).to.equal(7);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.reservedTokensMicroUsd).to.equal(900);
    });

    it('tokens and compute draw from one pool', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const period = {
            periodKey: 'm_2026-12',
            allowanceMicroUsd: 1_000,
            periodEndMillis: PERIOD_END,
        };
        const first = await repo.reserve(reserveInput({ period, estimatedMicroUsd: 600 }));
        expect(first.ok).to.equal(true);
        const second = await repo.reserve(
            reserveInput({
                period,
                kind: 'compute',
                model: undefined,
                estimatedMicroUsd: 400,
                reservationId: 'res-compute',
            }),
        );
        expect(second.ok).to.equal(true);
        const over = await repo.reserve(
            reserveInput({ period, kind: 'compute', estimatedMicroUsd: 1, reservationId: 'res-3' }),
        );
        expect(over.ok).to.equal(false);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.reservedTokensMicroUsd).to.equal(600);
        expect(summary?.reservedComputeMicroUsd).to.equal(400);
    });

    it('refreshes allowance and period end on reserve', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(reserveInput({ estimatedMicroUsd: 100 }));
        const second = await repo.reserve(
            reserveInput({
                reservationId: 'res-2',
                estimatedMicroUsd: 100,
                nowMs: 2_000,
                period: {
                    periodKey: 'm_2026-12',
                    allowanceMicroUsd: 2_000_000,
                    periodEndMillis: PERIOD_END + 1_000,
                },
            }),
        );
        expect(second.ok).to.equal(true);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.allowanceMicroUsd).to.equal(2_000_000);
        expect(summary?.periodEndMillis).to.equal(PERIOD_END + 1_000);
        expect(summary?.periodStartMillis).to.equal(1_000);
        expect(summary?.updatedAt).to.equal(2_000);
    });

    it('reserve after settle with the same id throws, writes nothing new', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(reserveInput({ estimatedMicroUsd: 500 }));
        await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 200,
            outcome: 'completed',
            nowMs: 5_000,
        });
        let caught: unknown;
        try {
            await repo.reserve(reserveInput({ estimatedMicroUsd: 100, nowMs: 6_000 }));
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(ReservationIdReusedError);
        expect((caught as ReservationIdReusedError).code).to.equal('reservation_id_reused');
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledTokensMicroUsd).to.equal(200);
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
    });

    it('reserve after release with the same id succeeds (recyclable after release)', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(reserveInput({ estimatedMicroUsd: 500 }));
        await repo.release({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            nowMs: 5_000,
        });
        const again = await repo.reserve(reserveInput({ estimatedMicroUsd: 300, nowMs: 6_000 }));
        expect(again.ok).to.equal(true);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.not.equal(undefined);
    });

    it('throws on holdTtlMs above the 24h MAX_HOLD_TTL_MS bound', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        let caught: unknown;
        try {
            await repo.reserve(reserveInput({ holdTtlMs: MAX_HOLD_TTL_MS + 1 }));
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
    });
});

describe('usageLedger settle/release', () => {
    async function repoWithHold(estimatedMicroUsd = 500): Promise<UsageLedgerRepository> {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(reserveInput({ estimatedMicroUsd }));
        return repo;
    }

    it('settles below the hold with actuals and token counts', async () => {
        const repo = await repoWithHold();
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 200,
            tokens: { inputTokens: 11, outputTokens: 7, reasoningTokens: 3 },
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        if (result.status === 'settled') {
            expect(result.entry).to.deep.equal({
                kind: 'tokens',
                model: 'openai/gpt-5',
                inputTokens: 11,
                outputTokens: 7,
                reasoningTokens: 3,
                costMicroUsd: 200,
                reservedMicroUsd: 500,
                status: 'completed',
                createdAtMillis: 5_000,
                reservationId: 'res-1',
            });
        }
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledTokensMicroUsd).to.equal(200);
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
    });

    it('settles above the hold: settled exceeds allowance and next reserve rejects', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(
            reserveInput({
                estimatedMicroUsd: 500,
                period: {
                    periodKey: 'm_2026-12',
                    allowanceMicroUsd: 1_000,
                    periodEndMillis: PERIOD_END,
                },
            }),
        );
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 800,
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledTokensMicroUsd).to.equal(800);
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
        // 800 settled of 1000 leaves 200; a 201 reserve must reject.
        const over = await repo.reserve(
            reserveInput({
                reservationId: 'res-2',
                estimatedMicroUsd: 201,
                period: {
                    periodKey: 'm_2026-12',
                    allowanceMicroUsd: 1_000,
                    periodEndMillis: PERIOD_END,
                },
            }),
        );
        expect(over.ok).to.equal(false);
    });

    it('aborted without actuals converts the hold at its estimate', async () => {
        const repo = await repoWithHold();
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            outcome: 'aborted',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        if (result.status === 'settled') {
            expect(result.entry.costMicroUsd).to.equal(500);
            expect(result.entry.status).to.equal('aborted');
            expect(result.entry).to.not.have.property('inputTokens');
        }
    });

    it('double-settle is an idempotent no-op', async () => {
        const repo = await repoWithHold();
        await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 200,
            outcome: 'completed',
            nowMs: 5_000,
        });
        const second = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 999,
            outcome: 'completed',
            nowMs: 9_000,
        });
        expect(second.status).to.equal('already-settled');
        if (second.status === 'already-settled') {
            expect(second.entry.costMicroUsd).to.equal(200);
        }
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledTokensMicroUsd).to.equal(200);
        expect(summary?.updatedAt).to.equal(5_000);
    });

    it('settle of unknown reservation no-ops without writes', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'ghost',
            actualMicroUsd: 100,
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('no-hold');
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
        expect(await repo.getEntry('alice', 'm_2026-12', 'ghost')).to.equal(undefined);
    });

    it('clamps negative actuals to zero', async () => {
        const repo = await repoWithHold();
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: -50,
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        if (result.status === 'settled') {
            expect(result.entry.costMicroUsd).to.equal(0);
        }
    });

    it('compute settle carries note and no token fields', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(
            reserveInput({
                kind: 'compute',
                model: undefined,
                note: 'session-abc',
                reservationId: 'res-compute',
            }),
        );
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-compute',
            actualMicroUsd: 123,
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        if (result.status === 'settled') {
            expect(result.entry.kind).to.equal('compute');
            expect(result.entry.note).to.equal('session-abc');
            expect(result.entry).to.not.have.property('model');
            expect(result.entry).to.not.have.property('inputTokens');
        }
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.settledComputeMicroUsd).to.equal(123);
    });

    it('release decrements reserved without an entry; unknown release no-ops', async () => {
        const repo = await repoWithHold();
        const released = await repo.release({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            nowMs: 5_000,
        });
        expect(released.status).to.equal('released');
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
        expect(summary?.settledTokensMicroUsd).to.equal(0);
        expect(await repo.getEntry('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
        const again = await repo.release({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            nowMs: 6_000,
        });
        expect(again.status).to.equal('no-hold');
    });

    it('rejects invalid settle/release inputs and writes nothing', async () => {
        const repo = await repoWithHold();
        const base = { uid: 'alice', periodKey: 'm_2026-12', reservationId: 'res-1' };
        const attempts: Array<() => Promise<unknown>> = [
            () =>
                repo.settle({
                    ...base,
                    outcome: 'completed',
                    nowMs: Number.NaN,
                }),
            () =>
                repo.settle({
                    ...base,
                    outcome: 'completed',
                    nowMs: 5_000,
                    period: {
                        periodKey: 'm_2026-12',
                        allowanceMicroUsd: -5,
                        periodEndMillis: PERIOD_END,
                    },
                }),
            () =>
                repo.settle({
                    ...base,
                    outcome: 'completed',
                    nowMs: 5_000,
                    period: {
                        periodKey: 'm_2099-01',
                        allowanceMicroUsd: 1_000_000,
                        periodEndMillis: PERIOD_END,
                    },
                }),
            () => repo.release({ ...base, nowMs: Number.NaN }),
        ];
        for (const attempt of attempts) {
            let caught: unknown;
            try {
                await attempt();
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(Error);
        }
        expect(await repo.getHold('alice', 'm_2026-12', 'res-1')).to.not.equal(undefined);
        expect(await repo.getEntry('alice', 'm_2026-12', 'res-1')).to.equal(undefined);
        const summary = await repo.getSummary('alice', 'm_2026-12');
        expect(summary?.reservedTokensMicroUsd).to.equal(500);
        expect(summary?.settledTokensMicroUsd).to.equal(0);
    });

    it('lists expired holds only, oldest first, capped', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        await repo.reserve(reserveInput({ reservationId: 'old', nowMs: 0, holdTtlMs: 100 }));
        await repo.reserve(
            reserveInput({ reservationId: 'fresh', nowMs: 0, holdTtlMs: 100_000 }),
        );
        const expired = await repo.listExpiredHolds(1_000, 100);
        expect(expired.map((e) => e.reservationId)).to.deep.equal(['old']);
        expect(expired[0].uid).to.equal('alice');
        expect(expired[0].periodKey).to.equal('m_2026-12');
    });
});

describe('usage meter service', () => {
    it('resolves the current period from freeAccess docs and mints ids', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const meter = createUsageMeter({
            repo,
            getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
            nowMs: () => Date.UTC(2026, 11, 15),
            newReservationId: () => 'minted-1',
        });
        const result = await meter.reserveTokens({
            uid: 'alice',
            model: 'openai/gpt-5',
            estimatedMicroUsd: 42,
        });
        expect(result.ok).to.equal(true);
        expect(result.periodKey).to.equal('m_2026-12');
        expect(result.period?.allowanceMicroUsd).to.equal(50_000_000);
        expect(await repo.getHold('alice', 'm_2026-12', 'minted-1')).to.not.equal(undefined);
    });

    it('fails closed when resolveAllowance is undefined', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const meter = createUsageMeter({
            repo,
            // Entitled shapes without a finite period end resolve to no allowance.
            getEntitlementDocs: async () => ({ stripe: { active: true } }),
            nowMs: () => Date.UTC(2026, 11, 15),
            newReservationId: () => 'minted-1',
        });
        let caught: unknown;
        try {
            await meter.reserveTokens({
                uid: 'alice',
                model: 'openai/gpt-5',
                estimatedMicroUsd: 42,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(UsageAllowanceUnresolvedError);
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
    });
});

function fakeModel(overrides: Partial<CatalogModel> = {}): CatalogModel {
    return {
        modelId: 'fake/model',
        upstreamId: 'fake/model',
        displayName: 'Fake',
        enabled: true,
        contextLength: 128000,
        maxOutputTokens: 8192,
        capabilities: { vision: false, reasoning: false, tools: false },
        pricing: { promptUsdPerMillion: 1, completionUsdPerMillion: 1 },
        ...overrides,
    };
}

describe('estimateTokensRequestMicroUsd', () => {
    it('exact micro math with catalog prices and a caller cap', () => {
        const model = resolveCatalogModel('openai/gpt-5') as CatalogModel;
        // 350 chars -> 100 prompt tokens; 1.25 * (100*1.25 + 1000*10) = 12656.25 -> 12657
        const estimate = estimateTokensRequestMicroUsd({
            model,
            messages: [{ role: 'user', content: 'x'.repeat(350) }],
            maxCompletionTokens: 1000,
        });
        expect(estimate).to.equal(12657);
    });

    it('reasoning models default to a 16384 completion cap', () => {
        const model = resolveCatalogModel('deepseek/deepseek-chat-v3.1') as CatalogModel;
        // 35 chars -> 10 tokens; 1.25 * (10*0.25 + 16384*0.95) = 19459.125 -> 19460
        const estimate = estimateTokensRequestMicroUsd({
            model,
            messages: [{ role: 'user', content: 'x'.repeat(35) }],
        });
        expect(estimate).to.equal(19460);
    });

    it('non-reasoning models default to 8192 and clamp an oversized caller cap', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(estimateTokensRequestMicroUsd({ model, messages })).to.equal(10240);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 999_999 }),
        ).to.equal(10240);
    });

    it('honors a caller cap and floors it at 1', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10 }),
        ).to.equal(13);
        // a positive fraction floors to 0 then clamps up to 1 token -> ceil(1.25) = 2
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 0.5 }),
        ).to.equal(2);
    });

    it('falls back to the default cap for invalid caller values', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        for (const bad of [0, -5, Number.NaN, Number.POSITIVE_INFINITY, '100', null, undefined]) {
            expect(
                estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: bad }),
            ).to.equal(10240);
        }
    });

    it('bounds the estimate by maxOutputTokens and honors caller max within it', () => {
        const messages = [{ role: 'user', content: '' }];
        // Default below 8192 model max: min(8192, 1000) -> 1.25 * 1000 = 1250.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 1000 }),
                messages,
            }),
        ).to.equal(1250);
        // Caller above the 8192 ceiling but within maxOutputTokens is honored.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 32768 }),
                messages,
                maxCompletionTokens: 20000,
            }),
        ).to.equal(25000);
        // Caller above maxOutputTokens clamps to maxOutputTokens.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 5000 }),
                messages,
                maxCompletionTokens: 99999,
            }),
        ).to.equal(6250);
    });

    it('applies the 1 micro minimum', () => {
        const model = fakeModel({
            pricing: { promptUsdPerMillion: 0, completionUsdPerMillion: 0 },
        });
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages: [{ role: 'user', content: 'hi' }],
                maxCompletionTokens: 1,
            }),
        ).to.equal(1);
    });

    it('counts non-string content parts by JSON length', () => {
        const part = { a: 1 };
        expect(JSON.stringify(part)).to.have.lengthOf(7);
        expect(
            estimatePromptTokens([{ role: 'user', content: [part] }]),
        ).to.equal(2);
        expect(
            estimatePromptTokens([{ role: 'user', content: 'x'.repeat(350) }]),
        ).to.equal(100);
        expect(estimatePromptTokens('not-an-array')).to.equal(0);
        expect(estimatePromptTokens([{ role: 'user' }])).to.equal(0);
    });

    it('uses the MAX of all present max fields (max_completion_tokens/max_tokens)', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxCompletionTokens: 100,
                maxTokens: 500,
            }),
        ).to.equal(625);
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxCompletionTokens: 500,
                maxTokens: 100,
            }),
        ).to.equal(625);
    });

    it('reasoning.max_tokens above max_tokens wins', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxTokens: 100,
                reasoningMaxTokens: 400,
            }),
        ).to.equal(500);
    });

    it('n=3 triples the completion portion; n clamps to [1, 16]', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 100 }),
        ).to.equal(125);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 100, n: 3 }),
        ).to.equal(375);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10, n: 20 }),
        ).to.equal(200);
    });

    it('tools payload inflates the prompt portion by its JSON length', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        const tools = ['x'.repeat(348)];
        expect(JSON.stringify(tools)).to.have.lengthOf(352);
        // 352 extra chars -> ceil(352/3.5)=101 prompt tokens; 1.25*(101+10)=138.75 -> 139
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10, tools }),
        ).to.equal(139);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10 }),
        ).to.equal(13);
    });
});

describe('usd conversion helpers', () => {
    it('usdToMicro rounds half up', () => {
        expect(usdToMicro(0.0012)).to.equal(1200);
        expect(usdToMicro(0.0000005)).to.equal(1);
        expect(usdToMicro(50)).to.equal(50_000_000);
        expect(usdToMicro(0.0000004)).to.equal(0);
    });

    it('usdToMicroCeil rounds up without float overshoot on exact decimals', () => {
        expect(usdToMicroCeil(0.0012)).to.equal(1200);
        expect(usdToMicroCeil(0.0012001)).to.equal(1201);
        expect(usdToMicroCeil(20)).to.equal(20_000_000);
    });
});
