import { randomUUID } from 'node:crypto';
import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { EntitlementDocs, getEntitlementDocs } from '../entitlement/assertEntitled';
import { CatalogModel } from './catalog';
import { resolveAllowance } from './plans';

/**
 * ENC-741: reserve/settle usage ledger for the Provided inference proxy.
 *
 * Money is integer micro-USD everywhere in Firestore (1 USD = 1_000_000
 * micro-USD). The two helpers below are the only USD<->micro conversion
 * points: `usdToMicro` rounds half-up (settle actuals) and
 * `usdToMicroCeil` rounds up (estimates).
 *
 * Layout per user and allowance period:
 * - summary: users/{uid}/usage/{periodKey}
 * - holds:   users/{uid}/usage/{periodKey}/holds/{reservationId}
 * - entries: users/{uid}/usage/{periodKey}/ledger/{reservationId}
 *   (doc id == reservationId, which is what makes settle idempotent).
 *
 * The summary is one unified tokens+compute pool:
 * remaining = allowance - (settledTokens + settledCompute)
 *             - (reservedTokens + reservedCompute).
 * Every mutating op is a single transaction over {summary, hold, ledger}.
 */
export const MICRO_USD_PER_USD = 1_000_000;
export const USAGE_HOLD_TTL_MS = 20 * 60 * 1000;
export const ESTIMATE_HEADROOM_FACTOR = 1.25;
export const CHARS_PER_TOKEN_ESTIMATE = 3.5;
export const DEFAULT_COMPLETION_CAP_TOKENS = 8192;
export const REASONING_COMPLETION_CAP_TOKENS = 16384;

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

function ceilMicro(rawMicro: number): number {
    return Math.ceil(rawMicro - 1e-9);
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
    getHold(
        uid: string,
        periodKey: string,
        reservationId: string,
    ): Promise<UsageHold | undefined>;
    getEntry(
        uid: string,
        periodKey: string,
        reservationId: string,
    ): Promise<LedgerEntry | undefined>;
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

export function computeRemainingMicroUsd(summary: UsageSummary): number {
    return (
        summary.allowanceMicroUsd -
        summary.settledTokensMicroUsd -
        summary.settledComputeMicroUsd -
        summary.reservedTokensMicroUsd -
        summary.reservedComputeMicroUsd
    );
}

function assertPathSegment(value: unknown, field: string): string {
    if (typeof value !== 'string' || value.length === 0 || value.includes('/')) {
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
        const inputTokens = validateTokenCount(input.tokens.inputTokens, 'inputTokens');
        const outputTokens = validateTokenCount(input.tokens.outputTokens, 'outputTokens');
        const reasoningTokens = validateTokenCount(
            input.tokens.reasoningTokens,
            'reasoningTokens',
        );
        assignIfDefined(entry, 'inputTokens', inputTokens);
        assignIfDefined(entry, 'outputTokens', outputTokens);
        assignIfDefined(entry, 'reasoningTokens', reasoningTokens);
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

/**
 * In-memory ledger for tests. Mutations for one summary are serialized on a
 * per-summary promise chain, mirroring Firestore transaction contention
 * semantics: interleaved async callers cannot both pass the allowance check
 * against the same stale snapshot.
 */
export class InMemoryUsageLedgerRepository implements UsageLedgerRepository {
    readonly summaries = new Map<string, UsageSummary>();
    readonly holds = new Map<string, UsageHold>();
    readonly entries = new Map<string, LedgerEntry>();
    private readonly locks = new Map<string, Promise<void>>();

    private async serialized<T>(summaryKey: string, fn: () => T): Promise<T> {
        const previous = this.locks.get(summaryKey) ?? Promise.resolve();
        const run = previous.then(fn, fn);
        this.locks.set(
            summaryKey,
            run.then(
                () => undefined,
                () => undefined,
            ),
        );
        return run;
    }

    async reserve(input: ReserveUsageInput): Promise<ReserveUsageResult> {
        validateReserveInput(input);
        return this.serialized(docKey(input.uid, input.period.periodKey), () => {
            const summaryKey = docKey(input.uid, input.period.periodKey);
            const holdKey = docKey(input.uid, input.period.periodKey, input.reservationId);
            const applied = applyReserve(
                this.summaries.get(summaryKey),
                this.holds.get(holdKey),
                input,
            );
            if (applied.kind === 'rejected') {
                return {
                    ok: false,
                    code: 'allowance_exhausted',
                    periodKey: input.period.periodKey,
                } as ReserveUsageResult;
            }
            if (applied.kind === 'created') {
                this.summaries.set(summaryKey, { ...applied.summary });
                this.holds.set(holdKey, { ...applied.hold });
            }
            return {
                ok: true,
                reservationId: input.reservationId,
                periodKey: input.period.periodKey,
                kind: applied.hold.kind,
                reservedMicroUsd: applied.hold.reservedMicroUsd,
                expiresAtMillis: applied.hold.expiresAtMillis,
                alreadyReserved: applied.kind === 'already-reserved',
                summary: { ...applied.summary },
            } as ReserveUsageResult;
        });
    }

    async settle(input: SettleUsageInput): Promise<SettleUsageResult> {
        validateSettleInput(input);
        return this.serialized(docKey(input.uid, input.periodKey), () => {
            const entryKey = docKey(input.uid, input.periodKey, input.reservationId);
            const existingEntry = this.entries.get(entryKey);
            if (existingEntry) {
                return {
                    status: 'already-settled',
                    entry: { ...existingEntry },
                } as SettleUsageResult;
            }
            const hold = this.holds.get(entryKey);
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
            const { summary, entry } = applySettle(
                this.summaries.get(docKey(input.uid, input.periodKey)),
                hold,
                input,
            );
            this.holds.delete(entryKey);
            this.entries.set(entryKey, { ...entry });
            this.summaries.set(docKey(input.uid, input.periodKey), { ...summary });
            return { status: 'settled', entry: { ...entry }, summary: { ...summary } };
        });
    }

    async release(input: ReleaseUsageInput): Promise<ReleaseUsageResult> {
        validateReleaseInput(input);
        return this.serialized(docKey(input.uid, input.periodKey), () => {
            const holdKey = docKey(input.uid, input.periodKey, input.reservationId);
            const hold = this.holds.get(holdKey);
            if (!hold) {
                return {
                    status: 'no-hold',
                    reservationId: input.reservationId,
                    periodKey: input.periodKey,
                } as ReleaseUsageResult;
            }
            this.holds.delete(holdKey);
            const summaryKey = docKey(input.uid, input.periodKey);
            const existing = this.summaries.get(summaryKey);
            if (existing) {
                this.summaries.set(summaryKey, applyRelease(existing, hold, input.nowMs));
            }
            return {
                status: 'released',
                reservationId: input.reservationId,
                periodKey: input.periodKey,
            } as ReleaseUsageResult;
        });
    }

    async getSummary(
        uid: string,
        periodKey: string,
    ): Promise<UsageSummary | undefined> {
        const summary = this.summaries.get(docKey(uid, periodKey));
        return summary ? { ...summary } : undefined;
    }

    async getHold(
        uid: string,
        periodKey: string,
        reservationId: string,
    ): Promise<UsageHold | undefined> {
        const hold = this.holds.get(docKey(uid, periodKey, reservationId));
        return hold ? { ...hold } : undefined;
    }

    async getEntry(
        uid: string,
        periodKey: string,
        reservationId: string,
    ): Promise<LedgerEntry | undefined> {
        const entry = this.entries.get(docKey(uid, periodKey, reservationId));
        return entry ? { ...entry } : undefined;
    }

    async listExpiredHolds(nowMs: number, limit: number): Promise<ExpiredUsageHold[]> {
        return Array.from(this.holds.entries())
            .filter(([, hold]) => hold.expiresAtMillis <= nowMs)
            .sort((a, b) => a[1].expiresAtMillis - b[1].expiresAtMillis)
            .slice(0, limit)
            .map(([key, hold]) => {
                const [uid, periodKey, reservationId] = key.split('/');
                return { uid, periodKey, reservationId, hold: { ...hold } };
            });
    }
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
    if (typeof data.model === 'string') {
        hold.model = data.model;
    }
    if (typeof data.note === 'string') {
        hold.note = data.note;
    }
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
    if (typeof data.model === 'string') {
        entry.model = data.model;
    }
    if (typeof data.note === 'string') {
        entry.note = data.note;
    }
    if (typeof data.inputTokens === 'number') {
        entry.inputTokens = data.inputTokens;
    }
    if (typeof data.outputTokens === 'number') {
        entry.outputTokens = data.outputTokens;
    }
    if (typeof data.reasoningTokens === 'number') {
        entry.reasoningTokens = data.reasoningTokens;
    }
    return entry;
}

export function createFirestoreUsageLedgerRepository(
    db: admin.firestore.Firestore = admin.firestore(),
): UsageLedgerRepository {
    const summaryRef = (uid: string, periodKey: string) => db.doc(summaryPath(uid, periodKey));
    const holdRef = (uid: string, periodKey: string, reservationId: string) =>
        db.doc(holdPath(uid, periodKey, reservationId));
    const entryRef = (uid: string, periodKey: string, reservationId: string) =>
        db.doc(ledgerEntryPath(uid, periodKey, reservationId));

    return {
        async reserve(input) {
            validateReserveInput(input);
            let result: ReserveUsageResult | undefined;
            await db.runTransaction(async (tx) => {
                const [summarySnap, holdSnap] = await Promise.all([
                    tx.get(summaryRef(input.uid, input.period.periodKey)),
                    tx.get(holdRef(input.uid, input.period.periodKey, input.reservationId)),
                ]);
                const applied = applyReserve(
                    summarySnap.exists ? parseSummary(summarySnap.data()) : undefined,
                    holdSnap.exists ? parseHold(holdSnap.data()) : undefined,
                    input,
                );
                if (applied.kind === 'rejected') {
                    result = {
                        ok: false,
                        code: 'allowance_exhausted',
                        periodKey: input.period.periodKey,
                    };
                    return;
                }
                if (applied.kind === 'created') {
                    tx.set(summaryRef(input.uid, input.period.periodKey), applied.summary);
                    tx.set(
                        holdRef(input.uid, input.period.periodKey, input.reservationId),
                        applied.hold,
                    );
                }
                result = {
                    ok: true,
                    reservationId: input.reservationId,
                    periodKey: input.period.periodKey,
                    kind: applied.hold.kind,
                    reservedMicroUsd: applied.hold.reservedMicroUsd,
                    expiresAtMillis: applied.hold.expiresAtMillis,
                    alreadyReserved: applied.kind === 'already-reserved',
                    summary: applied.summary,
                };
            });
            return result as ReserveUsageResult;
        },
        async settle(input) {
            validateSettleInput(input);
            let result: SettleUsageResult | undefined;
            await db.runTransaction(async (tx) => {
                const entrySnap = await tx.get(
                    entryRef(input.uid, input.periodKey, input.reservationId),
                );
                if (entrySnap.exists) {
                    const entry = parseEntry(entrySnap.data(), input.reservationId);
                    if (entry) {
                        result = { status: 'already-settled', entry };
                        return;
                    }
                }
                const holdSnap = await tx.get(
                    holdRef(input.uid, input.periodKey, input.reservationId),
                );
                const hold = holdSnap.exists ? parseHold(holdSnap.data()) : undefined;
                if (!hold) {
                    logger.warn('usage ledger: settle without hold; no-op', {
                        uid: input.uid,
                        periodKey: input.periodKey,
                        reservationId: input.reservationId,
                    });
                    result = {
                        status: 'no-hold',
                        reservationId: input.reservationId,
                        periodKey: input.periodKey,
                    };
                    return;
                }
                const summarySnap = await tx.get(summaryRef(input.uid, input.periodKey));
                const { summary, entry } = applySettle(
                    summarySnap.exists ? parseSummary(summarySnap.data()) : undefined,
                    hold,
                    input,
                );
                tx.delete(holdRef(input.uid, input.periodKey, input.reservationId));
                tx.set(entryRef(input.uid, input.periodKey, input.reservationId), entry);
                tx.set(summaryRef(input.uid, input.periodKey), summary);
                result = { status: 'settled', entry, summary };
            });
            return result as SettleUsageResult;
        },
        async release(input) {
            validateReleaseInput(input);
            let result: ReleaseUsageResult | undefined;
            await db.runTransaction(async (tx) => {
                const holdSnap = await tx.get(
                    holdRef(input.uid, input.periodKey, input.reservationId),
                );
                const hold = holdSnap.exists ? parseHold(holdSnap.data()) : undefined;
                if (!hold) {
                    result = {
                        status: 'no-hold',
                        reservationId: input.reservationId,
                        periodKey: input.periodKey,
                    };
                    return;
                }
                const summarySnap = await tx.get(summaryRef(input.uid, input.periodKey));
                tx.delete(holdRef(input.uid, input.periodKey, input.reservationId));
                if (summarySnap.exists) {
                    const summary = parseSummary(summarySnap.data());
                    if (summary) {
                        tx.set(
                            summaryRef(input.uid, input.periodKey),
                            applyRelease(summary, hold, input.nowMs),
                        );
                    }
                }
                result = {
                    status: 'released',
                    reservationId: input.reservationId,
                    periodKey: input.periodKey,
                };
            });
            return result as ReleaseUsageResult;
        },
        async getSummary(uid, periodKey) {
            const snap = await summaryRef(uid, periodKey).get();
            return snap.exists ? parseSummary(snap.data()) : undefined;
        },
        async getHold(uid, periodKey, reservationId) {
            const snap = await holdRef(uid, periodKey, reservationId).get();
            return snap.exists ? parseHold(snap.data()) : undefined;
        },
        async getEntry(uid, periodKey, reservationId) {
            const snap = await entryRef(uid, periodKey, reservationId).get();
            return snap.exists ? parseEntry(snap.data(), reservationId) : undefined;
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

function contentChars(content: unknown): number {
    if (typeof content === 'string') {
        return content.length;
    }
    if (Array.isArray(content)) {
        let total = 0;
        for (const part of content) {
            total += typeof part === 'string' ? part.length : (JSON.stringify(part)?.length ?? 0);
        }
        return total;
    }
    if (content === undefined || content === null) {
        return 0;
    }
    return JSON.stringify(content)?.length ?? 0;
}

/**
 * Rough prompt-token estimate: total content characters / 3.5, rounded up.
 * String content counts its length; non-string content parts count their
 * JSON serialization length. This is an approximation for reserving only —
 * settlement always uses upstream actuals when available.
 */
export function estimatePromptTokens(messages: unknown): number {
    if (!Array.isArray(messages)) {
        return 0;
    }
    let chars = 0;
    for (const message of messages) {
        if (message && typeof message === 'object' && 'content' in message) {
            chars += contentChars((message as { content: unknown }).content);
        }
    }
    return Math.ceil(chars / CHARS_PER_TOKEN_ESTIMATE);
}

export interface EstimateTokensRequestInput {
    model: CatalogModel;
    messages: unknown;
    maxCompletionTokens?: unknown;
}

/**
 * Reserve estimate in micro-USD:
 * ceil(1.25 * (promptTokensEst * promptPrice + completionCap * completionPrice)),
 * minimum 1. Prices are catalog.ts `pricing.promptUsdPerMillion` /
 * `pricing.completionUsdPerMillion` (USD per 1M tokens); with micro-USD as
 * the unit, USD-per-million is numerically micro-USD per token.
 * completionCap: with a positive finite caller max,
 * clamp(floor(caller), 1, maxOutputTokens ?? ceiling) — never estimate
 * below what the caller explicitly authorized upstream to generate,
 * bounded by the model true max (`maxOutputTokens`). Without a caller
 * max, the ceiling: min(reasoning ? 16384 : 8192, maxOutputTokens ?? Infinity).
 */
export function estimateTokensRequestMicroUsd(input: EstimateTokensRequestInput): number {
    const modelMax =
        typeof input.model.maxOutputTokens === 'number' &&
        Number.isFinite(input.model.maxOutputTokens) &&
        input.model.maxOutputTokens > 0
            ? input.model.maxOutputTokens
            : undefined;
    const baseCeiling = input.model.capabilities.reasoning
        ? REASONING_COMPLETION_CAP_TOKENS
        : DEFAULT_COMPLETION_CAP_TOKENS;
    const ceiling = Math.min(baseCeiling, modelMax ?? Number.POSITIVE_INFINITY);
    const caller = input.maxCompletionTokens;
    const completionCap =
        typeof caller === 'number' && Number.isFinite(caller) && caller > 0
            ? Math.min(Math.max(Math.floor(caller), 1), modelMax ?? ceiling)
            : ceiling;
    const promptTokensEst = estimatePromptTokens(input.messages);
    const raw =
        ESTIMATE_HEADROOM_FACTOR *
        (promptTokensEst * input.model.pricing.promptUsdPerMillion +
            completionCap * input.model.pricing.completionUsdPerMillion);
    return Math.max(1, ceilMicro(raw));
}

export class UsageAllowanceUnresolvedError extends Error {
    constructor(uid: string) {
        super(`No resolvable inference allowance for uid ${uid}`);
        this.name = 'UsageAllowanceUnresolvedError';
    }
}

export interface UsageMeterDeps {
    repo: UsageLedgerRepository;
    getEntitlementDocs: (uid: string) => Promise<EntitlementDocs>;
    nowMs: () => number;
    newReservationId: () => string;
    holdTtlMs?: number;
}

export interface ReserveTokensMeterInput {
    uid: string;
    model: string;
    estimatedMicroUsd: number;
    nowMs?: number;
}

export type ReserveTokensMeterResult = ReserveUsageResult & {
    period?: UsagePeriodRef;
};

export interface SettleUsageMeterInput {
    uid: string;
    periodKey: string;
    reservationId: string;
    actualMicroUsd?: number;
    tokens?: SettleUsageInput['tokens'];
    outcome: UsageOutcome;
    note?: string;
    period?: UsagePeriodRef;
    nowMs?: number;
}

export interface ReleaseUsageMeterInput {
    uid: string;
    periodKey: string;
    reservationId: string;
    nowMs?: number;
}

export interface UsageMeter {
    reserveTokens(input: ReserveTokensMeterInput): Promise<ReserveTokensMeterResult>;
    settleUsage(input: SettleUsageMeterInput): Promise<SettleUsageResult>;
    releaseUsage(input: ReleaseUsageMeterInput): Promise<ReleaseUsageResult>;
}

function periodRefFromResolved(
    resolved: NonNullable<ReturnType<typeof resolveAllowance>>,
): UsagePeriodRef {
    return {
        periodKey: resolved.periodKey,
        allowanceMicroUsd: usdToMicro(resolved.allowanceUsd),
        periodEndMillis: resolved.periodEndMillis,
    };
}

export function resolveUsagePeriod(
    docs: EntitlementDocs,
    nowMs: number,
): UsagePeriodRef | undefined {
    const resolved = resolveAllowance(docs, nowMs);
    return resolved ? periodRefFromResolved(resolved) : undefined;
}

/**
 * Service layer over the ledger repository: resolves the current allowance
 * period from entitlement docs and mints reservation ids. The repository
 * itself stays periodKey-parameterized and never re-resolves plans.
 */
export function createUsageMeter(deps: UsageMeterDeps): UsageMeter {
    const holdTtlMs = deps.holdTtlMs ?? USAGE_HOLD_TTL_MS;
    return {
        async reserveTokens(input) {
            const nowMs = input.nowMs ?? deps.nowMs();
            const docs = await deps.getEntitlementDocs(input.uid);
            const period = resolveUsagePeriod(docs, nowMs);
            if (!period) {
                // Entitled-but-no-finite-period fails closed: the proxy maps
                // this to 500. Never serve unmetered.
                logger.warn('usage meter: allowance unresolved; failing closed', {
                    uid: input.uid,
                });
                throw new UsageAllowanceUnresolvedError(input.uid);
            }
            const result = await deps.repo.reserve({
                uid: input.uid,
                period,
                kind: 'tokens',
                model: input.model,
                estimatedMicroUsd: input.estimatedMicroUsd,
                nowMs,
                holdTtlMs,
                reservationId: deps.newReservationId(),
            });
            return { ...result, period };
        },
        async settleUsage(input) {
            return deps.repo.settle({
                uid: input.uid,
                periodKey: input.periodKey,
                reservationId: input.reservationId,
                actualMicroUsd: input.actualMicroUsd,
                tokens: input.tokens,
                outcome: input.outcome,
                note: input.note,
                period: input.period,
                nowMs: input.nowMs ?? deps.nowMs(),
            });
        },
        async releaseUsage(input) {
            return deps.repo.release({
                uid: input.uid,
                periodKey: input.periodKey,
                reservationId: input.reservationId,
                nowMs: input.nowMs ?? deps.nowMs(),
            });
        },
    };
}

let defaultUsageMeter: UsageMeter | undefined;

export function getDefaultUsageMeter(): UsageMeter {
    if (!defaultUsageMeter) {
        defaultUsageMeter = createUsageMeter({
            repo: createFirestoreUsageLedgerRepository(),
            getEntitlementDocs,
            nowMs: () => Date.now(),
            newReservationId: () => randomUUID(),
        });
    }
    return defaultUsageMeter;
}
