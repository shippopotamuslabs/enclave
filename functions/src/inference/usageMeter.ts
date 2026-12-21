import { randomUUID } from 'node:crypto';
import { logger } from 'firebase-functions';
import { EntitlementDocs, getEntitlementDocs } from '../entitlement/assertEntitled';
import { resolveAllowance } from './plans';
import {
    MAX_HOLD_TTL_MS,
    ReleaseUsageInput,
    ReleaseUsageResult,
    ReserveUsageResult,
    SettleUsageInput,
    SettleUsageResult,
    UsageLedgerRepository,
    UsagePeriodRef,
    usdToMicro,
} from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';

/** Default hold lifetime; expired holds are reaped by scheduledCleanup. */
export const USAGE_HOLD_TTL_MS = 20 * 60 * 1000;

export { MAX_HOLD_TTL_MS };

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

export type ReserveTokensMeterResult = ReserveUsageResult & { period: UsagePeriodRef };

export type SettleUsageMeterInput = Omit<SettleUsageInput, 'nowMs'> & { nowMs?: number };

export type ReleaseUsageMeterInput = Omit<ReleaseUsageInput, 'nowMs'> & { nowMs?: number };

export interface ReserveComputeMeterInput {
    uid: string;
    note?: string;
    estimatedMicroUsd: number;
    nowMs?: number;
}

export type ReserveComputeMeterResult = ReserveUsageResult & { period: UsagePeriodRef };

export interface UsageMeter {
    reserveTokens(input: ReserveTokensMeterInput): Promise<ReserveTokensMeterResult>;
    reserveCompute(input: ReserveComputeMeterInput): Promise<ReserveComputeMeterResult>;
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
    const reserve = async (input: {
        uid: string;
        kind: 'tokens' | 'compute';
        model?: string;
        note?: string;
        estimatedMicroUsd: number;
        nowMs?: number;
    }) => {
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
            kind: input.kind,
            model: input.model,
            note: input.note,
            estimatedMicroUsd: input.estimatedMicroUsd,
            nowMs,
            holdTtlMs,
            reservationId: deps.newReservationId(),
        });
        return { ...result, period };
    };
    return {
        async reserveTokens(input) {
            return reserve({ ...input, kind: 'tokens' });
        },
        async reserveCompute(input) {
            return reserve({ ...input, kind: 'compute' });
        },
        async settleUsage(input) {
            return deps.repo.settle({
                ...input,
                nowMs: input.nowMs ?? deps.nowMs(),
            });
        },
        async releaseUsage(input) {
            return deps.repo.release({
                ...input,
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
