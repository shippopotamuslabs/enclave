import { expect } from 'chai';
import {
    MAX_HOLD_TTL_MS,
    ReservationIdReusedError,
    ReserveUsageInput,
    UsageLedgerRepository,
} from './usageLedger';

/**
 * ENC-1151: the one parameterized contract suite for every
 * UsageLedgerRepository implementation. `usageLedger.test.ts` runs it
 * against the in-memory repository and `usageLedgerFirestore.test.ts`
 * against the Firestore adapter, so a failure under a label localizes
 * to that label's storage wiring while shared orchestration lives
 * exactly once here. Adapter-only assertions (raw documents, query
 * semantics, rollback) stay in the Firestore suite.
 */
export const PERIOD_END = Date.UTC(2027, 0, 1);

export function reserveInput(overrides: Partial<ReserveUsageInput> = {}): ReserveUsageInput {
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

async function repoWithHold(
    factory: () => UsageLedgerRepository,
    estimatedMicroUsd = 500,
): Promise<UsageLedgerRepository> {
    const repo = factory();
    await repo.reserve(reserveInput({ estimatedMicroUsd }));
    return repo;
}

export function defineUsageLedgerContractTests(
    label: string,
    factory: () => UsageLedgerRepository,
): void {
describe(`usageLedger contract (${label}): reserve`, () => {
    it('creates summary and hold with exact micro math', async () => {
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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
        const repo = factory();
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

describe(`usageLedger contract (${label}): settle/release`, () => {
    it('settles below the hold with actuals and token counts', async () => {
        const repo = await repoWithHold(factory);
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
        const repo = factory();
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
        const repo = await repoWithHold(factory);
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
        const repo = await repoWithHold(factory);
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
        const repo = factory();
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
        const repo = await repoWithHold(factory);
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
        const repo = factory();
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
        const repo = await repoWithHold(factory);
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
        const repo = await repoWithHold(factory);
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
        const repo = factory();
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
}
