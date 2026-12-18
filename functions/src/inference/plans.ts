import { EntitlementDocs, isEntitledFromDocs } from '../entitlement/assertEntitled';

export interface PlanConfig {
    planKey: string;
    allowanceUsd: number;
    stripePriceIds: readonly string[];
}

export const STANDARD_PLAN_KEY = 'standard';
export const FREE_ACCESS_PLAN_KEY = 'freeAccess';
export const FREE_ACCESS_ALLOWANCE_USD = 50;

// Placeholder until real Stripe prices exist; set to plan price minus $5 margin
// when Stripe plans are created.
export const STANDARD_PLAN_ALLOWANCE_USD = 20;

export const PLANS: Readonly<Record<string, PlanConfig>> = {
    [STANDARD_PLAN_KEY]: {
        planKey: STANDARD_PLAN_KEY,
        allowanceUsd: STANDARD_PLAN_ALLOWANCE_USD,
        stripePriceIds: [],
    },
    [FREE_ACCESS_PLAN_KEY]: {
        planKey: FREE_ACCESS_PLAN_KEY,
        allowanceUsd: FREE_ACCESS_ALLOWANCE_USD,
        stripePriceIds: [],
    },
};

export function planKeyForStripePriceId(priceId: string | undefined): string {
    if (priceId) {
        for (const plan of Object.values(PLANS)) {
            if (plan.stripePriceIds.includes(priceId)) {
                return plan.planKey;
            }
        }
    }
    // Single-plan reality today: every unknown/absent price maps to standard.
    return STANDARD_PLAN_KEY;
}

export interface ResolvedAllowance {
    planKey: string;
    allowanceUsd: number;
    periodKey: string;
    periodEndMillis: number;
}

function utcMonthPeriod(nowMs: number): { periodKey: string; periodEndMillis: number } {
    const date = new Date(nowMs);
    const year = date.getUTCFullYear();
    const monthIndex = date.getUTCMonth();
    const month = String(monthIndex + 1).padStart(2, '0');
    return {
        periodKey: `m_${year}-${month}`,
        periodEndMillis: Date.UTC(year, monthIndex + 1, 1),
    };
}

export function resolveAllowance(
    docs: EntitlementDocs,
    nowMs: number,
): ResolvedAllowance | undefined {
    if (!isEntitledFromDocs(docs, nowMs)) {
        return undefined;
    }
    if (docs.override?.freeAccess === true) {
        const period = utcMonthPeriod(nowMs);
        return {
            planKey: FREE_ACCESS_PLAN_KEY,
            allowanceUsd: PLANS[FREE_ACCESS_PLAN_KEY].allowanceUsd,
            periodKey: period.periodKey,
            periodEndMillis: period.periodEndMillis,
        };
    }
    const doc = docs.stripe;
    const storedPlanKey = doc?.planKey;
    const planKey =
        typeof storedPlanKey === 'string' &&
        Object.prototype.hasOwnProperty.call(PLANS, storedPlanKey)
            ? storedPlanKey
            : planKeyForStripePriceId(
                  typeof doc?.stripePriceId === 'string' ? doc.stripePriceId : undefined,
              );
    const expiry = doc?.expiryTimeMillis;
    if (typeof expiry !== 'number' || !Number.isFinite(expiry)) {
        // Allowance resolution is deliberately stricter than
        // isEntitledFromDocs (which still treats missing expiry as
        // non-expiring for sync): a Stripe doc without a finite period end
        // gets no allowance until a webhook writes one.
        return undefined;
    }
    return {
        planKey,
        allowanceUsd: PLANS[planKey].allowanceUsd,
        periodKey: `s_${expiry}`,
        periodEndMillis: expiry,
    };
}
