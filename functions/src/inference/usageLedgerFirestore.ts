import * as admin from 'firebase-admin';
import {
    assignIfDefined,
    createUsageLedgerRepository,
    ExpiredUsageHold,
    holdPath,
    LedgerEntry,
    LedgerStore,
    ledgerEntryPath,
    LedgerTx,
    summaryPath,
    UsageHold,
    UsageLedgerRepository,
    UsageSummary,
} from './usageLedger';

/**
 * Firestore adapter for the ENC-741 usage ledger: `atomic` is a Firestore
 * transaction, doc parsing lives here, and all reserve/settle/release
 * orchestration is the shared implementation in `usageLedger.ts`.
 */

/**
 * Minimal structural seam for exactly the Firestore surface this adapter
 * calls: `doc`, `runTransaction` (tx.get/set/delete), and
 * `collectionGroup(...).where().orderBy().limit().get()`. The admin SDK's
 * `Firestore` satisfies it by default; tests inject a fake directly
 * (no cast), so adapter changes to the required surface are compile
 * errors in the test fake.
 */
export interface UsageLedgerFirestoreDocRef {
    readonly path: string;
}

export interface UsageLedgerFirestoreDocSnapshot {
    readonly exists: boolean;
    data(): Record<string, unknown> | undefined;
}

export interface UsageLedgerFirestoreTransaction {
    get(ref: UsageLedgerFirestoreDocRef): Promise<UsageLedgerFirestoreDocSnapshot>;
    set(ref: UsageLedgerFirestoreDocRef, data: object): unknown;
    delete(ref: UsageLedgerFirestoreDocRef): unknown;
}

export interface UsageLedgerFirestoreQuery {
    where(field: string, op: string, value: unknown): UsageLedgerFirestoreQuery;
    orderBy(field: string, direction?: string): UsageLedgerFirestoreQuery;
    limit(limit: number): UsageLedgerFirestoreQuery;
    get(): Promise<{
        docs: Array<{
            ref: UsageLedgerFirestoreDocRef;
            data(): Record<string, unknown>;
        }>;
    }>;
}

export interface UsageLedgerFirestoreDb {
    doc(path: string): UsageLedgerFirestoreDocRef;
    runTransaction<T>(
        fn: (tx: UsageLedgerFirestoreTransaction) => Promise<T>,
    ): Promise<T>;
    collectionGroup(collectionId: string): UsageLedgerFirestoreQuery;
}

function numberOrZero(value: unknown): number {
    return typeof value === 'number' && Number.isFinite(value) ? value : 0;
}

function parseSummary(
    data: Record<string, unknown> | undefined,
): UsageSummary | undefined {
    if (!data) {
        return undefined;
    }
    return {
        allowanceMicroUsd: numberOrZero(data.allowanceMicroUsd),
        settledTokensMicroUsd: numberOrZero(data.settledTokensMicroUsd),
        settledComputeMicroUsd: numberOrZero(data.settledComputeMicroUsd),
        reservedTokensMicroUsd: numberOrZero(data.reservedTokensMicroUsd),
        reservedComputeMicroUsd: numberOrZero(data.reservedComputeMicroUsd),
        periodStartMillis: numberOrZero(data.periodStartMillis),
        periodEndMillis: numberOrZero(data.periodEndMillis),
        updatedAt: numberOrZero(data.updatedAt),
    };
}

function parseHold(data: Record<string, unknown> | undefined): UsageHold | undefined {
    if (!data || (data.kind !== 'tokens' && data.kind !== 'compute')) {
        return undefined;
    }
    const hold: UsageHold = {
        kind: data.kind,
        reservedMicroUsd: numberOrZero(data.reservedMicroUsd),
        createdAtMillis: numberOrZero(data.createdAtMillis),
        expiresAtMillis: numberOrZero(data.expiresAtMillis),
    };
    assignIfDefined(hold, 'model', typeof data.model === 'string' ? data.model : undefined);
    assignIfDefined(hold, 'note', typeof data.note === 'string' ? data.note : undefined);
    return hold;
}

function parseEntry(
    data: Record<string, unknown> | undefined,
    reservationId: string,
): LedgerEntry | undefined {
    if (!data || (data.kind !== 'tokens' && data.kind !== 'compute')) {
        return undefined;
    }
    const entry: LedgerEntry = {
        kind: data.kind,
        costMicroUsd: numberOrZero(data.costMicroUsd),
        reservedMicroUsd: numberOrZero(data.reservedMicroUsd),
        status: data.status === 'aborted' ? 'aborted' : 'completed',
        createdAtMillis: numberOrZero(data.createdAtMillis),
        reservationId:
            typeof data.reservationId === 'string' ? data.reservationId : reservationId,
    };
    assignIfDefined(entry, 'model', typeof data.model === 'string' ? data.model : undefined);
    assignIfDefined(entry, 'note', typeof data.note === 'string' ? data.note : undefined);
    assignIfDefined(entry, 'inputTokens', typeof data.inputTokens === 'number' ? data.inputTokens : undefined);
    assignIfDefined(entry, 'outputTokens', typeof data.outputTokens === 'number' ? data.outputTokens : undefined);
    assignIfDefined(entry, 'reasoningTokens', typeof data.reasoningTokens === 'number' ? data.reasoningTokens : undefined);
    return entry;
}

function createFirestoreLedgerStore(db: UsageLedgerFirestoreDb): LedgerStore {
    const summaryRef = (uid: string, periodKey: string) => db.doc(summaryPath(uid, periodKey));
    const holdRef = (uid: string, periodKey: string, reservationId: string) =>
        db.doc(holdPath(uid, periodKey, reservationId));
    const entryRef = (uid: string, periodKey: string, reservationId: string) =>
        db.doc(ledgerEntryPath(uid, periodKey, reservationId));

    return {
        atomic(_lockKey, fn) {
            return db.runTransaction(async (tx) => {
                const ledgerTx: LedgerTx = {
                    async getSummary(uid, periodKey) {
                        const snap = await tx.get(summaryRef(uid, periodKey));
                        return snap.exists ? parseSummary(snap.data()) : undefined;
                    },
                    async getHold(uid, periodKey, reservationId) {
                        const snap = await tx.get(holdRef(uid, periodKey, reservationId));
                        return snap.exists ? parseHold(snap.data()) : undefined;
                    },
                    async getEntry(uid, periodKey, reservationId) {
                        const snap = await tx.get(entryRef(uid, periodKey, reservationId));
                        if (!snap.exists) {
                            return undefined;
                        }
                        // Existing-but-unparseable entries still count as settled
                        // (never settle twice); the stub is a best-effort return.
                        return parseEntry(snap.data(), reservationId) ?? {
                            kind: 'tokens', costMicroUsd: 0, reservedMicroUsd: 0,
                            status: 'completed', createdAtMillis: 0, reservationId,
                        };
                    },
                    async setSummary(uid, periodKey, summary) {
                        tx.set(summaryRef(uid, periodKey), summary);
                    },
                    async setHold(uid, periodKey, reservationId, hold) {
                        tx.set(holdRef(uid, periodKey, reservationId), hold);
                    },
                    async deleteHold(uid, periodKey, reservationId) {
                        tx.delete(holdRef(uid, periodKey, reservationId));
                    },
                    async setEntry(uid, periodKey, reservationId, entry) {
                        tx.set(entryRef(uid, periodKey, reservationId), entry);
                    },
                };
                return fn(ledgerTx);
            });
        },
        async listExpiredHolds(nowMs, limit) {
            const snap = await db
                .collectionGroup('holds')
                .where('expiresAtMillis', '<=', nowMs)
                .orderBy('expiresAtMillis', 'asc')
                .limit(limit)
                .get();
            const expired: ExpiredUsageHold[] = [];
            for (const doc of snap.docs) {
                const parts = doc.ref.path.split('/');
                // users/{uid}/usage/{periodKey}/holds/{reservationId}
                if (parts.length !== 6 || parts[0] !== 'users' || parts[2] !== 'usage') {
                    continue;
                }
                const hold = parseHold(doc.data());
                if (!hold) {
                    continue;
                }
                expired.push({ uid: parts[1], periodKey: parts[3], reservationId: parts[5], hold });
            }
            return expired;
        },
    };
}

export function createFirestoreUsageLedgerRepository(
    db: UsageLedgerFirestoreDb = admin.firestore(),
): UsageLedgerRepository {
    return createUsageLedgerRepository(createFirestoreLedgerStore(db));
}
