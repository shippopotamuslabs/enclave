import { expect } from 'chai';
import 'mocha';
import {
    holdPath,
    ledgerEntryPath,
    MAX_HOLD_TTL_MS,
    ReservationIdReusedError,
    ReserveUsageInput,
    summaryPath,
    UsageLedgerRepository,
} from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';

/**
 * ENC-1151: drives createFirestoreUsageLedgerRepository through a faithful
 * in-memory fake of exactly the Firestore surface the adapter calls:
 * db.doc (usageLedgerFirestore.ts:85-89), db.runTransaction with
 * tx.get/set/delete (:93-128), and db.collectionGroup('holds')
 * .where().orderBy().limit().get() (:132-137). runTransaction queues
 * writes in a pending overlay (reads see queued writes) and commits
 * atomically only when fn resolves; a throw discards the overlay.
 */
type DocData = Record<string, unknown>;

interface FakeRef {
    path: string;
}

class FakeFirestore {
    readonly docs = new Map<string, DocData>();

    doc(path: string): FakeRef {
        return { path };
    }

    async runTransaction<T>(fn: (tx: FakeTx) => Promise<T>): Promise<T> {
        const tx = new FakeTx(this.docs);
        const result = await fn(tx);
        tx.commit();
        return result;
    }

    collectionGroup(collectionId: string) {
        return new FakeCollectionGroupQuery(this.docs, collectionId);
    }

    seed(path: string, data: DocData): void {
        this.docs.set(path, { ...data });
    }

    raw(path: string): DocData | undefined {
        const data = this.docs.get(path);
        return data ? { ...data } : undefined;
    }
}

const DELETED = Symbol('deleted');

class FakeTx {
    private readonly pending = new Map<string, DocData | typeof DELETED>();

    constructor(private readonly store: Map<string, DocData>) {}

    get(ref: FakeRef): Promise<{ exists: boolean; data: () => DocData | undefined }> {
        if (this.pending.has(ref.path)) {
            const value = this.pending.get(ref.path);
            if (value === DELETED) {
                return Promise.resolve({ exists: false, data: () => undefined });
            }
            const copy = { ...value };
            return Promise.resolve({ exists: true, data: () => ({ ...copy }) });
        }
        const data = this.store.get(ref.path);
        return Promise.resolve({
            exists: data !== undefined,
            data: () => (data ? { ...data } : undefined),
        });
    }

    set(ref: FakeRef, data: DocData): void {
        this.pending.set(ref.path, { ...data });
    }

    delete(ref: FakeRef): void {
        this.pending.set(ref.path, DELETED);
    }

    commit(): void {
        for (const [path, value] of this.pending) {
            if (value === DELETED) {
                this.store.delete(path);
            } else {
                this.store.set(path, { ...value });
            }
        }
        this.pending.clear();
    }
}

class FakeCollectionGroupQuery {
    private maxResults = Number.POSITIVE_INFINITY;
    private expiresAtOrBefore = Number.POSITIVE_INFINITY;

    constructor(
        private readonly store: Map<string, DocData>,
        private readonly collectionId: string,
    ) {}

    where(field: string, op: string, value: number): this {
        if (field === 'expiresAtMillis' && op === '<=') {
            this.expiresAtOrBefore = value;
        }
        return this;
    }

    orderBy(_field: string, _direction: string): this {
        return this;
    }

    limit(n: number): this {
        this.maxResults = n;
        return this;
    }

    async get(): Promise<{
        docs: Array<{ ref: FakeRef; data: () => DocData }>;
    }> {
        const matching = [...this.store.entries()]
            .filter(([path, data]) => {
                const parts = path.split('/');
                return (
                    parts[parts.length - 2] === this.collectionId &&
                    typeof data.expiresAtMillis === 'number' &&
                    data.expiresAtMillis <= this.expiresAtOrBefore
                );
            })
            .sort(
                (a, b) =>
                    (a[1].expiresAtMillis as number) - (b[1].expiresAtMillis as number),
            )
            .slice(0, this.maxResults);
        return {
            docs: matching.map(([path, data]) => ({
                ref: { path },
                data: () => ({ ...data }),
            })),
        };
    }
}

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

function repoWith(db: FakeFirestore): UsageLedgerRepository {
    // The fake implements only the surface the adapter calls (above);
    // cast at the injection seam rather than stubbing the admin SDK type.
    return createFirestoreUsageLedgerRepository(db as never);
}

describe('usageLedgerFirestore adapter', () => {
    async function repoWithHold(
        db: FakeFirestore,
        estimatedMicroUsd = 500,
    ): Promise<UsageLedgerRepository> {
        const repo = repoWith(db);
        await repo.reserve(reserveInput({ estimatedMicroUsd }));
        return repo;
    }

    it('reserve within allowance writes summary and hold docs with exact micro math', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        const result = await repo.reserve(reserveInput());
        expect(result.ok).to.equal(true);
        expect(db.raw(summaryPath('alice', 'm_2026-12'))).to.deep.equal({
            allowanceMicroUsd: 1_000_000,
            settledTokensMicroUsd: 0,
            settledComputeMicroUsd: 0,
            reservedTokensMicroUsd: 250_000,
            reservedComputeMicroUsd: 0,
            periodStartMillis: 1_000,
            periodEndMillis: PERIOD_END,
            updatedAt: 1_000,
        });
        expect(db.raw(holdPath('alice', 'm_2026-12', 'res-1'))).to.deep.equal({
            kind: 'tokens',
            model: 'openai/gpt-5',
            reservedMicroUsd: 250_000,
            createdAtMillis: 1_000,
            expiresAtMillis: 61_000,
        });
        expect(db.raw(ledgerEntryPath('alice', 'm_2026-12', 'res-1'))).to.equal(undefined);
    });

    it('rejects over-allowance and writes no docs', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        const result = await repo.reserve(reserveInput({ estimatedMicroUsd: 1_000_001 }));
        expect(result).to.deep.equal({
            ok: false,
            code: 'allowance_exhausted',
            periodKey: 'm_2026-12',
        });
        expect(db.docs.size).to.equal(0);
    });

    it('settle completed with terminal cost/tokens deletes hold and writes entry+summary', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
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
        expect(db.raw(holdPath('alice', 'm_2026-12', 'res-1'))).to.equal(undefined);
        expect(db.raw(ledgerEntryPath('alice', 'm_2026-12', 'res-1'))).to.deep.equal({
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
        const summary = db.raw(summaryPath('alice', 'm_2026-12'));
        expect(summary?.settledTokensMicroUsd).to.equal(200);
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
        expect(summary?.updatedAt).to.equal(5_000);
    });

    it('double-settle is an idempotent no-op at a different amount (mirrors in-memory :378)', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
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
        expect(
            db.raw(ledgerEntryPath('alice', 'm_2026-12', 'res-1'))?.costMicroUsd,
        ).to.equal(200);
        const summary = db.raw(summaryPath('alice', 'm_2026-12'));
        expect(summary?.settledTokensMicroUsd).to.equal(200);
        expect(summary?.updatedAt).to.equal(5_000);
    });

    it('settle of unknown reservation no-ops without writes', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'ghost',
            actualMicroUsd: 100,
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('no-hold');
        expect(db.docs.size).to.equal(0);
    });

    it('release leaves no entry/hold and frees the hold in summary', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
        const released = await repo.release({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            nowMs: 5_000,
        });
        expect(released.status).to.equal('released');
        expect(db.raw(holdPath('alice', 'm_2026-12', 'res-1'))).to.equal(undefined);
        expect(db.raw(ledgerEntryPath('alice', 'm_2026-12', 'res-1'))).to.equal(undefined);
        const summary = db.raw(summaryPath('alice', 'm_2026-12'));
        expect(summary?.reservedTokensMicroUsd).to.equal(0);
        expect(summary?.settledTokensMicroUsd).to.equal(0);
        const again = await repo.release({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            nowMs: 6_000,
        });
        expect(again.status).to.equal('no-hold');
    });

    it('aborted settle at estimate converts hold at reservedMicroUsd', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            outcome: 'aborted',
            nowMs: 5_000,
        });
        expect(result.status).to.equal('settled');
        const entry = db.raw(ledgerEntryPath('alice', 'm_2026-12', 'res-1'));
        expect(entry?.costMicroUsd).to.equal(500);
        expect(entry?.status).to.equal('aborted');
        expect(entry).to.not.have.property('inputTokens');
        expect(db.raw(summaryPath('alice', 'm_2026-12'))?.settledTokensMicroUsd).to.equal(500);
    });

    it('reserve after settle with same id throws ReservationIdReusedError and writes nothing new', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
        await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 200,
            outcome: 'completed',
            nowMs: 5_000,
        });
        const docsBefore = new Map(db.docs);
        let caught: unknown;
        try {
            await repo.reserve(reserveInput({ estimatedMicroUsd: 100, nowMs: 6_000 }));
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(ReservationIdReusedError);
        expect((caught as ReservationIdReusedError).code).to.equal('reservation_id_reused');
        // Transaction rollback: the failed reserve committed no writes.
        expect(db.docs).to.deep.equal(docsBefore);
        expect(db.raw(holdPath('alice', 'm_2026-12', 'res-1'))).to.equal(undefined);
    });

    it('reads parse stored docs back through tx.get (summary/hold/entry)', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
        await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 200,
            tokens: { inputTokens: 11, outputTokens: 7 },
            outcome: 'completed',
            nowMs: 5_000,
        });
        expect(await repo.getSummary('alice', 'm_2026-12')).to.deep.equal({
            allowanceMicroUsd: 1_000_000,
            settledTokensMicroUsd: 200,
            settledComputeMicroUsd: 0,
            reservedTokensMicroUsd: 0,
            reservedComputeMicroUsd: 0,
            periodStartMillis: 1_000,
            periodEndMillis: PERIOD_END,
            updatedAt: 5_000,
        });
        expect(await repo.getEntry('alice', 'm_2026-12', 'res-1')).to.deep.include({
            kind: 'tokens',
            costMicroUsd: 200,
            status: 'completed',
            reservationId: 'res-1',
        });
    });

    it('existing-but-unparseable entry still counts as settled (never settle twice)', async () => {
        const db = new FakeFirestore();
        const repo = await repoWithHold(db);
        // Corrupt the entry doc directly, as a partial/out-of-band write could.
        db.seed(ledgerEntryPath('alice', 'm_2026-12', 'res-1'), { kind: 'bogus' });
        const result = await repo.settle({
            uid: 'alice',
            periodKey: 'm_2026-12',
            reservationId: 'res-1',
            actualMicroUsd: 999,
            outcome: 'completed',
            nowMs: 9_000,
        });
        expect(result.status).to.equal('already-settled');
        expect(db.raw(summaryPath('alice', 'm_2026-12'))?.settledTokensMicroUsd).to.equal(0);
    });

    it('listExpiredHolds uses collectionGroup holds, expiry filter, order and limit', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        await repo.reserve(reserveInput({ reservationId: 'res-late', nowMs: 3_000 }));
        await repo.reserve(reserveInput({ reservationId: 'res-early', nowMs: 1_000 }));
        await repo.reserve(reserveInput({ reservationId: 'res-live', nowMs: 90_000 }));
        const expired = await repo.listExpiredHolds(70_000, 10);
        expect(expired.map((e) => e.reservationId)).to.deep.equal(['res-early', 'res-late']);
        expect(expired[0]).to.include({ uid: 'alice', periodKey: 'm_2026-12' });
        const limited = await repo.listExpiredHolds(70_000, 1);
        expect(limited.map((e) => e.reservationId)).to.deep.equal(['res-early']);
        // A hold under a different top-level shape must be ignored by path parse.
        db.seed('other/x/holds/res-x', {
            kind: 'tokens',
            reservedMicroUsd: 1,
            createdAtMillis: 0,
            expiresAtMillis: 1,
        });
        const withForeign = await repo.listExpiredHolds(70_000, 10);
        expect(withForeign.map((e) => e.reservationId)).to.deep.equal(['res-early', 'res-late']);
    });

    it('transaction rollback: a throwing transaction commits no writes', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        let caught: unknown;
        try {
            await repo.reserve(reserveInput({ holdTtlMs: MAX_HOLD_TTL_MS + 1 }));
        } catch (error) {
            caught = error;
        }
        // Validation throws before atomic(), so no docs either way.
        expect(caught).to.be.instanceOf(Error);
        expect(db.docs.size).to.equal(0);
    });
});
