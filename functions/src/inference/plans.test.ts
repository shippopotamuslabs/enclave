import { expect } from 'chai';
import 'mocha';
import {
    FREE_ACCESS_ALLOWANCE_USD,
    FREE_ACCESS_PLAN_KEY,
    planKeyForStripePriceId,
    resolveAllowance,
    STANDARD_PLAN_ALLOWANCE_USD,
    STANDARD_PLAN_KEY,
} from './plans';

describe('planKeyForStripePriceId', () => {
    it('returns standard for an unknown price id', () => {
        expect(planKeyForStripePriceId('price_unknown')).to.equal('standard');
    });

    it('returns standard for an absent price id', () => {
        expect(planKeyForStripePriceId(undefined)).to.equal(STANDARD_PLAN_KEY);
    });
});

describe('resolveAllowance', () => {
    it('resolves freeAccess override to a UTC calendar-month period', () => {
        const nowMs = Date.UTC(2026, 5, 15, 12, 0, 0);

        const resolved = resolveAllowance({ override: { freeAccess: true } }, nowMs);

        expect(resolved).to.deep.equal({
            planKey: FREE_ACCESS_PLAN_KEY,
            allowanceUsd: FREE_ACCESS_ALLOWANCE_USD,
            periodKey: 'm_2026-06',
            periodEndMillis: Date.UTC(2026, 6, 1),
        });
    });

    it('rolls the freeAccess period over at the month boundary', () => {
        const nowMs = Date.UTC(2026, 11, 31, 23, 59, 59);

        const resolved = resolveAllowance({ override: { freeAccess: true } }, nowMs);

        expect(resolved).to.deep.equal({
            planKey: FREE_ACCESS_PLAN_KEY,
            allowanceUsd: 50,
            periodKey: 'm_2026-12',
            periodEndMillis: Date.UTC(2027, 0, 1),
        });
    });

    it('resolves an active stripe doc with expiry to standard and an s_ period key', () => {
        const nowMs = Date.UTC(2026, 5, 15, 12, 0, 0);
        const expiry = Date.UTC(2026, 6, 1, 0, 0, 0);

        const resolved = resolveAllowance(
            { stripe: { active: true, expiryTimeMillis: expiry } },
            nowMs,
        );

        expect(resolved).to.deep.equal({
            planKey: STANDARD_PLAN_KEY,
            allowanceUsd: STANDARD_PLAN_ALLOWANCE_USD,
            periodKey: `s_${expiry}`,
            periodEndMillis: expiry,
        });
    });

    it('lets a stored planKey on the doc win over price mapping', () => {
        const nowMs = Date.UTC(2026, 5, 15, 12, 0, 0);
        const expiry = Date.UTC(2026, 6, 1, 0, 0, 0);

        const resolved = resolveAllowance(
            {
                stripe: {
                    active: true,
                    expiryTimeMillis: expiry,
                    stripePriceId: 'price_unknown',
                    planKey: FREE_ACCESS_PLAN_KEY,
                },
            },
            nowMs,
        );

        expect(resolved?.planKey).to.equal(FREE_ACCESS_PLAN_KEY);
        expect(resolved?.allowanceUsd).to.equal(FREE_ACCESS_ALLOWANCE_USD);
    });

    it('falls back to the UTC month period when the stripe doc has no expiry', () => {
        const nowMs = Date.UTC(2026, 0, 3, 0, 0, 0);

        const resolved = resolveAllowance({ stripe: { active: true } }, nowMs);

        expect(resolved).to.deep.equal({
            planKey: STANDARD_PLAN_KEY,
            allowanceUsd: STANDARD_PLAN_ALLOWANCE_USD,
            periodKey: 'm_2026-01',
            periodEndMillis: Date.UTC(2026, 1, 1),
        });
    });

    it('returns undefined when not entitled', () => {
        const nowMs = Date.UTC(2026, 5, 15, 12, 0, 0);

        expect(resolveAllowance({}, nowMs)).to.equal(undefined);
        expect(
            resolveAllowance({ stripe: { active: false } }, nowMs),
        ).to.equal(undefined);
    });
});
