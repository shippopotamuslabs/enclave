import { expect } from 'chai';
import 'mocha';
import {
    holdPath,
    ledgerEntryPath,
    MAX_HOLD_TTL_MS,
    summaryPath,
    UsageLedgerRepository,
} from './usageLedger';
import { PERIOD_END, reserveInput, defineUsageLedgerContractTests } from './usageLedgerContract';
import {
    createFirestoreUsageLedgerRepository,
    UsageLedgerFirestoreDb,
} from './usageLedgerFirestore';

/**
 * ENC-1151: drives createFirestoreUsageLedgerRepository through an
 * in-memory fake of exactly the structural seam in
 * `usageLedgerFirestore.ts` (doc / runTransaction tx.get|set|delete /
 * collectionGroup where|orderBy|limit|get); `FakeFirestore` declares
 * `implements UsageLedgerFirestoreDb`, so adapter changes to that
 * surface are compile errors here, with no cast at the seam.
 *
 * Shared reserve/settle/release scenarios live once in
 * `usageLedgerContract.ts` and run below against this adapter (and in
 * `usageLedger.test.ts` against the in-memory repository). This file
 * keeps only adapter-specific assertions: raw document shapes/paths,
 * the unparseable-entry case, collection-group filtering/query
 * semantics, and transaction rollback.
 *
 * Fidelity: transactions serialize on a promise chain (mirroring the
 * in-memory adapter and Firestore contention: interleaved callers
 * cannot both pass the allowance check against one stale snapshot;
 * the contract's concurrent-reserves test runs against this fake).
 * Writes queue in a pending overlay that commits atomically only
 * when the transaction body resolves; a throw discards the overlay.
 * The collection-group fake applies where/orderBy/limit generically
 * over document fields instead of hardcoding this adapter's query.
 */
type DocData = Record<string, unknown>;

interface FakeRef {
    path: string;
}

interface RecordedPredicate {
    field: string;
    op: string;
    value: unknown;
}

interface RecordedOrderBy {
    field: string;
    direction: string;
}

interface RecordedQuery {
    collectionId: string;
    predicates: RecordedPredicate[];
    orderBys: RecordedOrderBy[];
    limit: number | undefined;
}

function compareValues(a: unknown, b: unknown): number {
    if (typeof a === 'number' && typeof b === 'number') {
        return a - b;
    }
    const sa = String(a);
    const sb = String(b);
    return sa < sb ? -1 : sa > sb ? 1 : 0;
}

function matchesPredicate(actual: unknown, op: string, expected: unknown): boolean {
    const cmp = compareValues(actual, expected);
    switch (op) {
        case '==':
            return cmp === 0;
        case '!=':
            return cmp !== 0;
        case '<':
            return cmp < 0;
        case '<=':
            return cmp <= 0;
        case '>':
            return cmp > 0;
        case '>=':
            return cmp >= 0;
        default:
            throw new Error(`FakeCollectionGroupQuery: unsupported operator ${op}`);
    }
}

class FakeFirestore implements UsageLedgerFirestoreDb {
    readonly docs = new Map<string, DocData>();
    transactionsStarted = 0;
    lastQuery: RecordedQuery | undefined;
    private txChain: Promise<void> = Promise.resolve();

    doc(path: string): FakeRef {
        return { path };
    }

    runTransaction<T>(
        fn: (tx: FakeTx) => Promise<T>,
    ): Promise<T> {
        const run = this.txChain.then(async () => {
            this.transactionsStarted += 1;
            const tx = new FakeTx(this.docs);
            const result = await fn(tx);
            tx.commit();
            return result;
        });
        this.txChain = run.then(
            () => undefined,
            () => undefined,
        );
        return run;
    }

    collectionGroup(collectionId: string) {
        return new FakeCollectionGroupQuery(this.docs, collectionId, (query) => {
            this.lastQuery = query;
        });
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
            const copy = { ...(value as DocData) };
            return Promise.resolve({ exists: true, data: () => ({ ...copy }) });
        }
        const data = this.store.get(ref.path);
        return Promise.resolve({
            exists: data !== undefined,
            data: () => (data ? { ...data } : undefined),
        });
    }

    set(ref: FakeRef, data: object): void {
        this.pending.set(ref.path, { ...(data as DocData) });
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
    private readonly predicates: RecordedPredicate[] = [];
    private readonly orderBys: RecordedOrderBy[] = [];
    private maxResults: number | undefined;

    constructor(
        private readonly store: Map<string, DocData>,
        private readonly collectionId: string,
        private readonly onQuery?: (query: RecordedQuery) => void,
    ) {}

    where(field: string, op: string, value: unknown): this {
        this.predicates.push({ field, op, value });
        return this;
    }

    orderBy(field: string, direction = 'asc'): this {
        this.orderBys.push({ field, direction });
        return this;
    }

    limit(n: number): this {
        this.maxResults = n;
        return this;
    }

    async get(): Promise<{
        docs: Array<{ ref: FakeRef; data: () => DocData }>;
    }> {
        this.onQuery?.({
            collectionId: this.collectionId,
            predicates: [...this.predicates],
            orderBys: [...this.orderBys],
            limit: this.maxResults,
        });
        const matching = [...this.store.entries()]
            .filter(([path, data]) => {
                const parts = path.split('/');
                if (parts[parts.length - 2] !== this.collectionId) {
                    return false;
                }
                // Firestore excludes docs missing a filtered/ordered field.
                for (const predicate of this.predicates) {
                    if (!(predicate.field in data)) {
                        return false;
                    }
                    if (!matchesPredicate(data[predicate.field], predicate.op, predicate.value)) {
                        return false;
                    }
                }
                for (const orderBy of this.orderBys) {
                    if (!(orderBy.field in data)) {
                        return false;
                    }
                }
                return true;
            })
            .sort(([pathA, a], [pathB, b]) => {
                for (const orderBy of this.orderBys) {
                    const cmp = compareValues(a[orderBy.field], b[orderBy.field]);
                    if (cmp !== 0) {
                        return orderBy.direction === 'desc' ? -cmp : cmp;
                    }
                }
                return pathA < pathB ? -1 : pathA > pathB ? 1 : 0;
            })
            .slice(0, this.maxResults);
        return {
            docs: matching.map(([path, data]) => ({
                ref: { path },
                data: () => ({ ...data }),
            })),
        };
    }
}

function repoWith(db: FakeFirestore): UsageLedgerRepository {
    return createFirestoreUsageLedgerRepository(db);
}

// Shared contract: same scenarios as the in-memory repository,
// including concurrent reserves against the serialized fake above.
defineUsageLedgerContractTests('firestore', () => repoWith(new FakeFirestore()));

describe('usageLedgerFirestore adapter (adapter-specific)', () => {
    it('reserve writes exact raw summary/hold docs and no entry doc', async () => {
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

    it('settle writes the exact raw entry doc, deletes the hold, updates raw summary', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        await repo.reserve(reserveInput({ estimatedMicroUsd: 500 }));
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

    it('existing-but-unparseable entry still counts as settled (never settle twice)', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        await repo.reserve(reserveInput({ estimatedMicroUsd: 500 }));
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

    it('listExpiredHolds requests holds where expiresAtMillis<=now asc with limit, and ignores foreign paths', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        await repo.reserve(reserveInput({ reservationId: 'res-late', nowMs: 3_000 }));
        await repo.reserve(reserveInput({ reservationId: 'res-early', nowMs: 1_000 }));
        await repo.reserve(reserveInput({ reservationId: 'res-live', nowMs: 90_000 }));
        const expired = await repo.listExpiredHolds(70_000, 10);
        expect(expired.map((e) => e.reservationId)).to.deep.equal(['res-early', 'res-late']);
        expect(expired[0]).to.include({ uid: 'alice', periodKey: 'm_2026-12' });
        // The adapter must request exactly this query; with a generic
        // fake a descending/wrong-field regression changes the result
        // above (and is pinned here directly).
        expect(db.lastQuery).to.deep.equal({
            collectionId: 'holds',
            predicates: [{ field: 'expiresAtMillis', op: '<=', value: 70_000 }],
            orderBys: [{ field: 'expiresAtMillis', direction: 'asc' }],
            limit: 10,
        });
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

    it('collection-group fake honors generic where/orderBy (descending, other field)', async () => {
        const db = new FakeFirestore();
        db.seed('users/alice/usage/m_2026-12/holds/a', {
            kind: 'tokens', createdAtMillis: 100, expiresAtMillis: 900,
        });
        db.seed('users/alice/usage/m_2026-12/holds/b', {
            kind: 'tokens', createdAtMillis: 500, expiresAtMillis: 300,
        });
        db.seed('users/alice/usage/m_2026-12/holds/c', {
            kind: 'tokens', createdAtMillis: 900, expiresAtMillis: 600,
        });
        // where on createdAtMillis (not expiresAtMillis) + desc order:
        // a fake hardcoded to expiresAtMillis asc would return b,c here.
        const snap = await db
            .collectionGroup('holds')
            .where('createdAtMillis', '>=', 500)
            .orderBy('expiresAtMillis', 'desc')
            .limit(10)
            .get();
        expect(snap.docs.map((d) => d.ref.path.split('/').pop())).to.deep.equal(['c', 'b']);
        const asc = await db
            .collectionGroup('holds')
            .where('expiresAtMillis', '<', 900)
            .orderBy('expiresAtMillis', 'asc')
            .limit(1)
            .get();
        expect(asc.docs.map((d) => d.ref.path.split('/').pop())).to.deep.equal(['b']);
    });

    it('transaction rollback: writes queued inside runTransaction then a throw commits nothing', async () => {
        const db = new FakeFirestore();
        let caught: unknown;
        try {
            await db.runTransaction(async (tx) => {
                tx.set(db.doc(summaryPath('alice', 'm_2026-12')), { allowanceMicroUsd: 1 });
                tx.set(db.doc(holdPath('alice', 'm_2026-12', 'res-1')), { kind: 'tokens' });
                throw new Error('sabotage after queued writes');
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error).message).to.equal('sabotage after queued writes');
        // The transaction body actually ran (and queued writes), so the
        // discard-on-throw overlay path above is what kept docs empty.
        expect(db.transactionsStarted).to.equal(1);
        expect(db.docs.size).to.equal(0);
    });

    it('pre-transaction validation: over-TTL reserve throws before any transaction starts', async () => {
        const db = new FakeFirestore();
        const repo = repoWith(db);
        let caught: unknown;
        try {
            await repo.reserve(reserveInput({ holdTtlMs: MAX_HOLD_TTL_MS + 1 }));
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect(db.transactionsStarted).to.equal(0);
        expect(db.docs.size).to.equal(0);
    });
});
