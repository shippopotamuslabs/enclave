import { expect } from 'chai';
import 'mocha';
import { INFERENCE_CATALOG, resolveCatalogModel } from './catalog';

describe('resolveCatalogModel', () => {
    it('returns a known seeded enabled model', () => {
        const model = resolveCatalogModel('anthropic/claude-sonnet-4.5');

        expect(model).to.not.equal(undefined);
        expect(model?.modelId).to.equal('anthropic/claude-sonnet-4.5');
        expect(model?.enabled).to.equal(true);
    });

    it('returns undefined for an unknown id', () => {
        expect(resolveCatalogModel('unknown/model')).to.equal(undefined);
    });

    it('every seeded entry has sane limits and non-negative pricing with a positive rate', () => {
        const models = Object.values(INFERENCE_CATALOG);
        expect(models.length).to.be.greaterThan(0);
        for (const model of models) {
            expect(model.contextLength, model.modelId).to.be.greaterThan(0);
            expect(model.maxOutputTokens, model.modelId).to.be.greaterThan(0);
            expect(model.pricing.promptUsdPerMillion, model.modelId).to.be.gte(0);
            expect(model.pricing.completionUsdPerMillion, model.modelId).to.be.gte(0);
            expect(
                model.pricing.promptUsdPerMillion > 0 ||
                    model.pricing.completionUsdPerMillion > 0,
                model.modelId,
            ).to.equal(true);
        }
    });

    it('seeds at least five enabled models including reasoning and vision models', () => {
        const enabled = Object.values(INFERENCE_CATALOG).filter((m) => m.enabled);
        expect(enabled.length).to.be.gte(5);
        expect(enabled.some((m) => m.capabilities.reasoning)).to.equal(true);
        expect(enabled.some((m) => m.capabilities.vision)).to.equal(true);
    });
});
