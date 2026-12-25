import { expect } from 'chai';
import 'mocha';
import {
    normalizeFalPricingPayload,
    parseUnitPriceMicroUsd,
} from './falPricingFetch';

describe('fal pricing parsing (ENC-1101)', () => {
    it('converts unit_price to integer micro-USD with rounding', () => {
        expect(parseUnitPriceMicroUsd(0.04)).to.equal(40_000);
        expect(parseUnitPriceMicroUsd(0.07)).to.equal(70_000);
        expect(parseUnitPriceMicroUsd(1.2)).to.equal(1_200_000);
        expect(parseUnitPriceMicroUsd(0.0400004)).to.equal(40_000);
        expect(parseUnitPriceMicroUsd('0.055')).to.equal(55_000);
        expect(parseUnitPriceMicroUsd(' 0.04 ')).to.equal(40_000);
    });

    it('fails closed on unparseable or non-positive unit_price values', () => {
        for (const value of [0, -0.04, NaN, Infinity, 'abc', '', '0x10', null, undefined, true, {}]) {
            expect(parseUnitPriceMicroUsd(value), String(value)).to.equal(undefined);
        }
    });

    it('normalizes pricing array payloads and skips unparseable rows', () => {
        const parsed = normalizeFalPricingPayload({
            pricing: [
                { endpoint_id: 'fal-ai/img-a', unit_price: 0.04, unit: 'image', currency: 'usd' },
                { endpoint_id: 'fal-ai/vid-a', unit_price: '1.20', unit: 'VIDEO', currency: 'USD' },
                { endpoint_id: 'fal-ai/bad', unit_price: 'free', unit: 'image', currency: 'USD' },
            ],
        });
        expect(parsed?.get('fal-ai/img-a')).to.deep.equal({
            endpointId: 'fal-ai/img-a',
            unitPriceMicroUsd: 40_000,
            billingUnit: 'image',
            currency: 'USD',
        });
        expect(parsed?.get('fal-ai/vid-a')?.unitPriceMicroUsd).to.equal(1_200_000);
        expect(parsed?.has('fal-ai/bad')).to.equal(false);
    });

    it('normalizes bare-array and endpoint-map payload shapes', () => {
        const bare = normalizeFalPricingPayload([
            { endpoint_id: 'a/b', unit_price: 0.03, unit: 'image', currency: 'USD' },
        ]);
        expect(bare?.get('a/b')?.unitPriceMicroUsd).to.equal(30_000);
        const mapped = normalizeFalPricingPayload({
            'a/b': { unit_price: 0.03, unit: 'image', currency: 'USD' },
        });
        expect(mapped?.get('a/b')?.unitPriceMicroUsd).to.equal(30_000);
    });

    it('returns undefined for unrecognizable payload shapes', () => {
        expect(normalizeFalPricingPayload('nope')).to.equal(undefined);
        expect(normalizeFalPricingPayload(42)).to.equal(undefined);
        expect(normalizeFalPricingPayload({ pricing: 'nope' })).to.equal(undefined);
    });
});
