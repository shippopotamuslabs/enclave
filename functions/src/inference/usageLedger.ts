import { logger } from 'firebase-functions';

/**
 * ENC-741: reserve/settle usage ledger for the Provided inference proxy.
 * Money is integer micro-USD (1 USD = 1_000_000 micro); `usdToMicro`
 * rounds half-up (settle actuals), `usdToMicroCeil` rounds up (estimates).
 * Layout: summary users/{uid}/usage/{periodKey}; holds and ledger entries
 * below it keyed by reservationId (entry doc id == reservationId makes
 * settle idempotent). One unified tokens+compute pool. Every mutating op
 * is one transaction over {summary, hold, ledger}, orchestrated once in
 * `createUsageLedgerRepository` over a `LedgerStore` (Firestore adapter in
 * `usageLedgerFirestore.ts`; in-memory adapter below for tests).
 */
export const MICRO_USD_PER_USD = 1_000_000;

/** Upper bound for any hold TTL (24h); enforced by the repository assert. */
export const MAX_HOLD_TTL_MS = 24 * 60 * 60 * 1000;

export class ReservationIdReusedError extends Error {
    readonly code = 'reservation_id_reused' as const;

    constructor(reservationId: string) {
        super(`Reservation id already settled: ${reservationId}`);
        this.name = 'ReservationIdReusedError';
    }
}

export function usdToMicro(usd: number): number {
    if (!Number.isFinite(usd)) {
        throw new Error(`usdToMicro: non-finite USD amount ${usd}`);
    }
    const micro = usd * MICRO_USD_PER_USD;
    // Round half up, mirrored for negatives.
    return micro >= 0 ? Math.floor(micro + 0.5) : -Math.floor(-micro + 0.5);
}

export function usdToMicroCeil(usd: number): number {
    if (!Number.isFinite(usd)) {
        throw new Error(`usdToMicroCeil: non-finite USD amount ${usd}`);
    }
    // The 1e-9 epsilon keeps values that are exact multiples in decimal
    // (but a hair above in binary floating point) from rounding up.
    return Math.ceil(usd * MICRO_USD_PER_USD - 1e-9);
}

export type UsageKind = 'tokens' | 'compute';
export type UsageOutcome = 'completed' | 'aborted';

export interface UsagePeriodRef {
    periodKey: string;
    allowanceMicroUsd: number;
    periodEndMillis: number;
}

export interface UsageSummary {
    allowanceMicroUsd: number;
    settledTokensMicroUsd: number;
    settledComputeMicroUsd: number;
    reservedTokensMicroUsd: number;
    reservedComputeMicroUsd: number;
    periodStartMillis: number;
    periodEndMillis: number;
    updatedAt: number;
}

export interface UsageHold {
    kind: UsageKind;
    model?: string;
    note?: string;
    reservedMicroUsd: number;
    createdAtMillis: number;
    expiresAtMillis: number;
}

export interface LedgerEntry {
    kind: UsageKind;
    model?: string;
    note?: string;
    inputTokens?: number;
    outputTokens?: number;
    reasoningTokens?: number;
    costMicroUsd: number;
    reservedMicroUsd: number;
    status: UsageOutcome;
    createdAtMillis: number;
    reservationId: string;
}

export interface ReserveUsageInput {
    uid: string;
    period: UsagePeriodRef;
    kind: UsageKind;
    model?: string;
    note?: string;
    estimatedMicroUsd: number;
    nowMs: number;
    holdTtlMs: number;
    reservationId: string;
}

export type ReserveUsageResult =
    | {
          ok: true;
          reservationId: string;
          periodKey: string;
          kind: UsageKind;
          reservedMicroUsd: number;
          expiresAtMillis: number;
          alreadyReserved: boolean;
          summary: UsageSummary;
      }
    | { ok: false; code: 'allowance_exhausted'; periodKey: string };

export interface SettleUsageInput {
    uid: string;
    periodKey: string;
    reservationId: string;
    actualMicroUsd?: number;
    tokens?: {
        inputTokens?: number;
        outputTokens?: number;
        reasoningTokens?: number;
    };
    outcome: UsageOutcome;
    nowMs: number;
    note?: string;
    period?: UsagePeriodRef;
}

export type SettleUsageResult =
    | { status: 'settled'; entry: LedgerEntry; summary: UsageSummary }
    | { status: 'already-settled'; entry: LedgerEntry }
    | { status: 'no-hold'; reservationId: string; periodKey: string };

export interface ReleaseUsageInput {
    uid: string;
    periodKey: string;
    reservationId: string;
    nowMs: number;
}

export type ReleaseUsageResult =
    | { status: 'released'; reservationId: string; periodKey: string }
    | { status: 'no-hold'; reservationId: string; periodKey: string };

export interface ExpiredUsageHold {
    uid: string;
    periodKey: string;
    reservationId: string;
    hold: UsageHold;
}

export interface UsageLedgerRepository {
    reserve(input: ReserveUsageInput): Promise<ReserveUsageResult>;
    settle(input: SettleUsageInput): Promise<SettleUsageResult>;
    release(input: ReleaseUsageInput): Promise<ReleaseUsageResult>;
    getSummary(uid: string, periodKey: string): Promise<UsageSummary | undefined>;
    getHold(uid: string, periodKey: string, reservationId: string): Promise<UsageHold | undefined>;
    getEntry(uid: string, periodKey: string, reservationId: string): Promise<LedgerEntry | undefined>;
    listExpiredHolds(nowMs: number, limit: number): Promise<ExpiredUsageHold[]>;
}

/**
 * Transactional view over the three ledger docs. `getEntry` returns an
 * entry whenever the entry doc exists (best-effort parse) and undefined
 * only when no doc exists: settle keys idempotency on entry-doc
 * existence, so an existing-but-unparseable entry still no-ops and is
 * never settled twice.
 */
export interface LedgerTx {
    getSummary(uid: string, periodKey: string): Promise<UsageSummary | undefined>;
    getHold(uid: string, periodKey: string, reservationId: string): Promise<UsageHold | undefined>;
    getEntry(uid: string, periodKey: string, reservationId: string): Promise<LedgerEntry | undefined>;
    setSummary(uid: string, periodKey: string, summary: UsageSummary): Promise<void>;
    setHold(uid: string, periodKey: string, reservationId: string, hold: UsageHold): Promise<void>;
    deleteHold(uid: string, periodKey: string, reservationId: string): Promise<void>;
    setEntry(uid: string, periodKey: string, reservationId: string, entry: LedgerEntry): Promise<void>;
}

/** Storage port under the shared repository orchestration. */
export interface LedgerStore {
    atomic<T>(lockKey: string, fn: (tx: LedgerTx) => Promise<T>): Promise<T>;
    listExpiredHolds(nowMs: number, limit: number): Promise<ExpiredUsageHold[]>;
}

export function summaryPath(uid: string, periodKey: string): string {
    return `users/${uid}/usage/${periodKey}`;
}

export function holdPath(uid: string, periodKey: string, reservationId: string): string {
    return `${summaryPath(uid, periodKey)}/holds/${reservationId}`;
}

export function ledgerEntryPath(uid: string, periodKey: string, reservationId: string): string {
    return `${summaryPath(uid, periodKey)}/ledger/${reservationId}`;
}

export function computeRemainingMicroUsd(
    summary: Pick<
        UsageSummary,
        | 'allowanceMicroUsd'
        | 'settledTokensMicroUsd'
        | 'settledComputeMicroUsd'
        | 'reservedTokensMicroUsd'
        | 'reservedComputeMicroUsd'
    >,
): number {
    return (
        summary.allowanceMicroUsd -
        summary.settledTokensMicroUsd -
        summary.settledComputeMicroUsd -
        summary.reservedTokensMicroUsd -
        summary.reservedComputeMicroUsd
    );
}

export function isValidPathSegment(value: unknown): value is string {
    return typeof value === 'string' && value.length > 0 && !value.includes('/');
}

function assertPathSegment(value: unknown, field: string): string {
    if (!isValidPathSegment(value)) {
        throw new Error(`Invalid ${field}: expected a non-empty path segment without "/"`);
    }
    return value;
}

function assertFiniteNowMs(value: unknown): void {
    if (typeof value !== 'number' || !Number.isFinite(value)) {
        throw new Error('Invalid nowMs: expected a finite number');
    }
}

export function assignIfDefined<T extends object, K extends keyof T>(
    target: T,
    key: K,
    value: T[K] | undefined,
): void {
    if (value !== undefined) {
        target[key] = value;
    }
}

function assertPositiveInteger(value: unknown, field: string): number {
    if (typeof value !== 'number' || !Number.isInteger(value) || value <= 0) {
        throw new Error(`Invalid ${field}: expected a positive integer`);
    }
    return value;
}

function assertNonNegativeInteger(value: unknown, field: string): number {
    if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) {
        throw new Error(`Invalid ${field}: expected a non-negative integer`);
    }
    return value;
}

function assertUsageKind(value: unknown): UsageKind {
    if (value !== 'tokens' && value !== 'compute') {
        throw new Error('Invalid kind: expected "tokens" or "compute"');
    }
    return value;
}

function settledField(kind: UsageKind): 'settledTokensMicroUsd' | 'settledComputeMicroUsd' {
    return kind === 'tokens' ? 'settledTokensMicroUsd' : 'settledComputeMicroUsd';
}

function reservedField(kind: UsageKind): 'reservedTokensMicroUsd' | 'reservedComputeMicroUsd' {
    return kind === 'tokens' ? 'reservedTokensMicroUsd' : 'reservedComputeMicroUsd';
}

function zeroSummary(period: UsagePeriodRef, nowMs: number): UsageSummary {
    return {
        allowanceMicroUsd: period.allowanceMicroUsd,
        settledTokensMicroUsd: 0,
        settledComputeMicroUsd: 0,
        reservedTokensMicroUsd: 0,
        reservedComputeMicroUsd: 0,
        periodStartMillis: nowMs,
        periodEndMillis: period.periodEndMillis,
        updatedAt: nowMs,
    };
}

interface AppliedReserve {
    kind: 'created' | 'already-reserved';
    summary: UsageSummary;
    hold: UsageHold;
}

function applyReserve(
    existingSummary: UsageSummary | undefined,
    existingHold: UsageHold | undefined,
    input: ReserveUsageInput,
): AppliedReserve | { kind: 'rejected' } {
    const base = existingSummary ?? zeroSummary(input.period, input.nowMs);
    if (existingHold) {
        return { kind: 'already-reserved', summary: base, hold: existingHold };
    }
    const settled = base.settledTokensMicroUsd + base.settledComputeMicroUsd;
    const reserved = base.reservedTokensMicroUsd + base.reservedComputeMicroUsd;
    if (settled + reserved + input.estimatedMicroUsd > input.period.allowanceMicroUsd) {
        return { kind: 'rejected' };
    }
    const hold: UsageHold = {
        kind: input.kind,
        reservedMicroUsd: input.estimatedMicroUsd,
        createdAtMillis: input.nowMs,
        expiresAtMillis: input.nowMs + input.holdTtlMs,
    };
    assignIfDefined(hold, 'model', input.model);
    assignIfDefined(hold, 'note', input.note);
    const summary: UsageSummary = {
        ...base,
        allowanceMicroUsd: input.period.allowanceMicroUsd,
        periodEndMillis: input.period.periodEndMillis,
        updatedAt: input.nowMs,
    };
    summary[reservedField(input.kind)] += input.estimatedMicroUsd;
    return { kind: 'created', summary, hold };
}

function validateTokenCount(value: number | undefined, field: string): number | undefined {
    if (value === undefined) {
        return undefined;
    }
    if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) {
        throw new Error(`Invalid ${field}: expected a non-negative finite number`);
    }
    return Math.floor(value);
}

function applySettle(
    existingSummary: UsageSummary | undefined,
    hold: UsageHold,
    input: SettleUsageInput,
): { summary: UsageSummary; entry: LedgerEntry } {
    let costMicroUsd: number;
    if (input.actualMicroUsd === undefined) {
        costMicroUsd = hold.reservedMicroUsd;
    } else {
        if (!Number.isFinite(input.actualMicroUsd)) {
            throw new Error('Invalid actualMicroUsd: expected a finite number');
        }
        costMicroUsd = Math.max(0, Math.floor(input.actualMicroUsd));
    }
    const entry: LedgerEntry = {
        kind: hold.kind,
        costMicroUsd,
        reservedMicroUsd: hold.reservedMicroUsd,
        status: input.outcome,
        createdAtMillis: input.nowMs,
        reservationId: input.reservationId,
    };
    assignIfDefined(entry, 'model', hold.model);
    assignIfDefined(entry, 'note', input.note ?? hold.note);
    if (hold.kind === 'tokens' && input.tokens) {
        assignIfDefined(
            entry,
            'inputTokens',
            validateTokenCount(input.tokens.inputTokens, 'inputTokens'),
        );
        assignIfDefined(
            entry,
            'outputTokens',
            validateTokenCount(input.tokens.outputTokens, 'outputTokens'),
        );
        assignIfDefined(
            entry,
            'reasoningTokens',
            validateTokenCount(input.tokens.reasoningTokens, 'reasoningTokens'),
        );
    }
    const fallbackPeriod: UsagePeriodRef = {
        periodKey: input.periodKey,
        allowanceMicroUsd: input.period?.allowanceMicroUsd ?? 0,
        periodEndMillis: input.period?.periodEndMillis ?? 0,
    };
    const base = existingSummary ?? zeroSummary(fallbackPeriod, input.nowMs);
    const summary: UsageSummary = { ...base, updatedAt: input.nowMs };
    if (input.period) {
        summary.allowanceMicroUsd = input.period.allowanceMicroUsd;
        summary.periodEndMillis = input.period.periodEndMillis;
    }
    summary[reservedField(hold.kind)] = Math.max(
        0,
        summary[reservedField(hold.kind)] - hold.reservedMicroUsd,
    );
    summary[settledField(hold.kind)] += costMicroUsd;
    return { summary, entry };
}

function applyRelease(
    existingSummary: UsageSummary,
    hold: UsageHold,
    nowMs: number,
): UsageSummary {
    const summary: UsageSummary = { ...existingSummary, updatedAt: nowMs };
    summary[reservedField(hold.kind)] = Math.max(
        0,
        summary[reservedField(hold.kind)] - hold.reservedMicroUsd,
    );
    return summary;
}

function validateReserveInput(input: ReserveUsageInput): void {
    assertPathSegment(input.uid, 'uid');
    assertPathSegment(input.period.periodKey, 'period.periodKey');
    assertNonNegativeInteger(input.period.allowanceMicroUsd, 'period.allowanceMicroUsd');
    assertPositiveInteger(input.period.periodEndMillis, 'period.periodEndMillis');
    assertUsageKind(input.kind);
    assertPositiveInteger(input.estimatedMicroUsd, 'estimatedMicroUsd');
    assertPositiveInteger(input.holdTtlMs, 'holdTtlMs');
    if (input.holdTtlMs > MAX_HOLD_TTL_MS) {
        throw new Error(`Invalid holdTtlMs: expected <= ${MAX_HOLD_TTL_MS}`);
    }
    assertPathSegment(input.reservationId, 'reservationId');
    assertFiniteNowMs(input.nowMs);
}

function validateSettleInput(input: SettleUsageInput): void {
    assertPathSegment(input.uid, 'uid');
    assertPathSegment(input.periodKey, 'periodKey');
    assertPathSegment(input.reservationId, 'reservationId');
    if (input.outcome !== 'completed' && input.outcome !== 'aborted') {
        throw new Error('Invalid outcome: expected "completed" or "aborted"');
    }
    assertFiniteNowMs(input.nowMs);
    if (input.period) {
        assertPathSegment(input.period.periodKey, 'period.periodKey');
        if (input.period.periodKey !== input.periodKey) {
            throw new Error('Invalid period.periodKey: expected it to match periodKey');
        }
        assertNonNegativeInteger(input.period.allowanceMicroUsd, 'period.allowanceMicroUsd');
        assertPositiveInteger(input.period.periodEndMillis, 'period.periodEndMillis');
    }
}

function validateReleaseInput(input: ReleaseUsageInput): void {
    assertPathSegment(input.uid, 'uid');
    assertPathSegment(input.periodKey, 'periodKey');
    assertPathSegment(input.reservationId, 'reservationId');
    assertFiniteNowMs(input.nowMs);
}

function docKey(uid: string, periodKey: string, reservationId?: string): string {
    return reservationId === undefined
        ? `${uid}/${periodKey}`
        : `${uid}/${periodKey}/${reservationId}`;
}

/** The one ledger orchestration, shared by every storage adapter. */
export function createUsageLedgerRepository(store: LedgerStore): UsageLedgerRepository {
    return {
        async reserve(input) {
            validateReserveInput(input);
            const lockKey = docKey(input.uid, input.period.periodKey);
            return store.atomic(lockKey, async (tx) => {
                const [summary, hold, entry] = await Promise.all([
                    tx.getSummary(input.uid, input.period.periodKey),
                    tx.getHold(input.uid, input.period.periodKey, input.reservationId),
                    tx.getEntry(input.uid, input.period.periodKey, input.reservationId),
                ]);
                if (entry) {
                    throw new ReservationIdReusedError(input.reservationId);
                }
                const applied = applyReserve(summary, hold, input);
                if (applied.kind === 'rejected') {
                    return {
                        ok: false,
                        code: 'allowance_exhausted',
                        periodKey: input.period.periodKey,
                    } as ReserveUsageResult;
                }
                if (applied.kind === 'created') {
                    await tx.setSummary(input.uid, input.period.periodKey, applied.summary);
                    await tx.setHold(
                        input.uid,
                        input.period.periodKey,
                        input.reservationId,
                        applied.hold,
                    );
                }
                return {
                    ok: true,
                    reservationId: input.reservationId,
                    periodKey: input.period.periodKey,
                    kind: applied.hold.kind,
                    reservedMicroUsd: applied.hold.reservedMicroUsd,
                    expiresAtMillis: applied.hold.expiresAtMillis,
                    alreadyReserved: applied.kind === 'already-reserved',
                    summary: applied.summary,
                } as ReserveUsageResult;
            });
        },
        async settle(input) {
            validateSettleInput(input);
            const lockKey = docKey(input.uid, input.periodKey);
            return store.atomic(lockKey, async (tx) => {
                const [entry, hold, summary] = await Promise.all([
                    tx.getEntry(input.uid, input.periodKey, input.reservationId),
                    tx.getHold(input.uid, input.periodKey, input.reservationId),
                    tx.getSummary(input.uid, input.periodKey),
                ]);
                if (entry) {
                    return { status: 'already-settled', entry } as SettleUsageResult;
                }
                if (!hold) {
                    logger.warn('usage ledger: settle without hold; no-op', {
                        uid: input.uid,
                        periodKey: input.periodKey,
                        reservationId: input.reservationId,
                    });
                    return {
                        status: 'no-hold',
                        reservationId: input.reservationId,
                        periodKey: input.periodKey,
                    } as SettleUsageResult;
                }
                const applied = applySettle(summary, hold, input);
                await tx.deleteHold(input.uid, input.periodKey, input.reservationId);
                await tx.setEntry(
                    input.uid,
                    input.periodKey,
                    input.reservationId,
                    applied.entry,
                );
                await tx.setSummary(input.uid, input.periodKey, applied.summary);
                return {
                    status: 'settled',
                    entry: applied.entry,
                    summary: applied.summary,
                } as SettleUsageResult;
            });
        },
        async release(input) {
            validateReleaseInput(input);
            const lockKey = docKey(input.uid, input.periodKey);
            return store.atomic(lockKey, async (tx) => {
                const [hold, summary] = await Promise.all([
                    tx.getHold(input.uid, input.periodKey, input.reservationId),
                    tx.getSummary(input.uid, input.periodKey),
                ]);
                if (!hold) {
                    return {
                        status: 'no-hold',
                        reservationId: input.reservationId,
                        periodKey: input.periodKey,
                    } as ReleaseUsageResult;
                }
                await tx.deleteHold(input.uid, input.periodKey, input.reservationId);
                if (summary) {
                    await tx.setSummary(
                        input.uid,
                        input.periodKey,
                        applyRelease(summary, hold, input.nowMs),
                    );
                }
                return {
                    status: 'released',
                    reservationId: input.reservationId,
                    periodKey: input.periodKey,
                } as ReleaseUsageResult;
            });
        },
        async getSummary(uid, periodKey) {
            return store.atomic(docKey(uid, periodKey), (tx) => tx.getSummary(uid, periodKey));
        },
        async getHold(uid, periodKey, reservationId) {
            return store.atomic(docKey(uid, periodKey), (tx) =>
                tx.getHold(uid, periodKey, reservationId),
            );
        },
        async getEntry(uid, periodKey, reservationId) {
            return store.atomic(docKey(uid, periodKey), (tx) =>
                tx.getEntry(uid, periodKey, reservationId),
            );
        },
        async listExpiredHolds(nowMs, limit) {
            return store.listExpiredHolds(nowMs, limit);
        },
    };
}

/**
 * In-memory ledger for tests. Storage lives in this closure; mutations for
 * one summary are serialized on a per-summary promise chain, mirroring
 * Firestore transaction contention semantics: interleaved async callers
 * cannot both pass the allowance check against the same stale snapshot.
 */
export function createInMemoryUsageLedgerRepository(): UsageLedgerRepository {
    const summaries = new Map<string, UsageSummary>();
    const holds = new Map<string, UsageHold>();
    const entries = new Map<string, LedgerEntry>();
    const locks = new Map<string, Promise<void>>();

    async function serialized<T>(summaryKey: string, fn: () => Promise<T>): Promise<T> {
        const previous = locks.get(summaryKey) ?? Promise.resolve();
        const run = previous.then(fn, fn);
        locks.set(
            summaryKey,
            run.then(
                () => undefined,
                () => undefined,
            ),
        );
        return run;
    }

    const tx: LedgerTx = {
        async getSummary(uid, periodKey) {
            const summary = summaries.get(docKey(uid, periodKey));
            return summary ? { ...summary } : undefined;
        },
        async getHold(uid, periodKey, reservationId) {
            const hold = holds.get(docKey(uid, periodKey, reservationId));
            return hold ? { ...hold } : undefined;
        },
        async getEntry(uid, periodKey, reservationId) {
            const entry = entries.get(docKey(uid, periodKey, reservationId));
            return entry ? { ...entry } : undefined;
        },
        async setSummary(uid, periodKey, summary) {
            summaries.set(docKey(uid, periodKey), { ...summary });
        },
        async setHold(uid, periodKey, reservationId, hold) {
            holds.set(docKey(uid, periodKey, reservationId), { ...hold });
        },
        async deleteHold(uid, periodKey, reservationId) {
            holds.delete(docKey(uid, periodKey, reservationId));
        },
        async setEntry(uid, periodKey, reservationId, entry) {
            entries.set(docKey(uid, periodKey, reservationId), { ...entry });
        },
    };

    const store: LedgerStore = {
        atomic(lockKey, fn) {
            return serialized(lockKey, () => fn(tx));
        },
        async listExpiredHolds(nowMs, limit) {
            return Array.from(holds.entries())
                .filter(([, hold]) => hold.expiresAtMillis <= nowMs)
                .sort((a, b) => a[1].expiresAtMillis - b[1].expiresAtMillis)
                .slice(0, limit)
                .map(([key, hold]) => {
                    const [uid, periodKey, reservationId] = key.split('/');
                    return { uid, periodKey, reservationId, hold: { ...hold } };
                });
        },
    };

    return createUsageLedgerRepository(store);
}
