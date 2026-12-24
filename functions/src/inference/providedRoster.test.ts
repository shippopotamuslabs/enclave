import { expect } from 'chai';
import 'mocha';
import {
    CatalogModel,
    createProvidedRosterSource,
    parseProvidedModelsJson,
    PROVIDED_ROSTER_CACHE_TTL_MS,
    resolveCatalogModelFromRoster,
} from './providedRoster';

const GPT5: CatalogModel = {
    modelId: 'openai/gpt-5',
    upstreamId: 'openai/gpt-5',
    displayName: 'OpenAI: GPT-5',
    enabled: true,
    contextLength: 400000,
    maxOutputTokens: 128000,
    capabilities: { vision: true, reasoning: true, tools: true },
    pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
};

const DISABLED: CatalogModel = {
    ...GPT5,
    modelId: 'acme/disabled-model',
    upstreamId: 'acme/disabled-model',
    enabled: false,
};

function rosterJson(): string {
    return JSON.stringify({ roster: [GPT5, DISABLED], defaultEnabledIds: ['openai/gpt-5'] });
}

describe('parseProvidedModelsJson', () => {
    it('parses a valid roster payload', () => {
        const parsed = parseProvidedModelsJson(rosterJson());
        expect(parsed?.roster).to.have.lengthOf(2);
        expect(parsed?.roster[0].modelId).to.equal('openai/gpt-5');
        expect(parsed?.defaultEnabledIds).to.deep.equal(['openai/gpt-5']);
    });

    it('returns undefined for unparseable JSON', () => {
        expect(parseProvidedModelsJson('{nope')).to.equal(undefined);
    });

    it('returns undefined when roster is not an array', () => {
        expect(parseProvidedModelsJson(JSON.stringify({ roster: {}, defaultEnabledIds: [] }))).to.equal(undefined);
    });

    it('returns undefined when an entry has a non-finite number', () => {
        const bad = JSON.stringify({
            roster: [{ ...GPT5, contextLength: 'big' }],
            defaultEnabledIds: [],
        });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('returns undefined when an entry lacks boolean capabilities', () => {
        const bad = JSON.stringify({
            roster: [{ ...GPT5, capabilities: { vision: 'yes' } }],
            defaultEnabledIds: [],
        });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('returns undefined when defaultEnabledIds holds a non-string', () => {
        const bad = JSON.stringify({ roster: [GPT5], defaultEnabledIds: [42] });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('returns undefined for an absent param value', () => {
        expect(parseProvidedModelsJson(undefined)).to.equal(undefined);
    });
});

describe('resolveCatalogModelFromRoster', () => {
    it('returns an enabled entry and rejects unknown and disabled ids', () => {
        expect(resolveCatalogModelFromRoster([GPT5, DISABLED], 'openai/gpt-5')?.modelId).to.equal('openai/gpt-5');
        expect(resolveCatalogModelFromRoster([GPT5, DISABLED], 'acme/disabled-model')).to.equal(undefined);
        expect(resolveCatalogModelFromRoster([GPT5], 'nope/nope')).to.equal(undefined);
    });
});

describe('createProvidedRosterSource', () => {
    it('cold + fetch failure = unavailable, and the failure is not cached', async () => {
        let calls = 0;
        let fail = true;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                if (fail) {
                    throw new Error('rc down');
                }
                return rosterJson();
            },
            nowMs: () => 1000,
        });

        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        fail = false;
        const retry = await source.resolveCatalogModel('openai/gpt-5');
        expect(retry.kind).to.equal('found');
        expect(calls).to.equal(2);
    });

    it('caches within the TTL and refetches after it', async () => {
        let calls = 0;
        let now = 1000;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                return rosterJson();
            },
            nowMs: () => now,
        });

        await source.getRoster();
        await source.getRoster();
        expect(calls).to.equal(1);
        now += PROVIDED_ROSTER_CACHE_TTL_MS + 1;
        await source.getRoster();
        expect(calls).to.equal(2);
    });

    it('serves last-known on refresh failure after a first success', async () => {
        let now = 1000;
        let fail = false;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                if (fail) {
                    throw new Error('rc down');
                }
                return rosterJson();
            },
            nowMs: () => now,
        });

        await source.getRoster();
        now += PROVIDED_ROSTER_CACHE_TTL_MS + 1;
        fail = true;
        const resolution = await source.resolveCatalogModel('openai/gpt-5');
        expect(resolution.kind).to.equal('found');
    });

    it('concurrent cold resolutions trigger exactly one fetch', async () => {
        let calls = 0;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                await new Promise((resolve) => setTimeout(resolve, 10));
                return rosterJson();
            },
            nowMs: () => 1000,
        });

        const [a, b] = await Promise.all([
            source.resolveCatalogModel('openai/gpt-5'),
            source.resolveCatalogModel('acme/disabled-model'),
        ]);
        expect(calls).to.equal(1);
        expect(a.kind).to.equal('found');
        expect(b).to.deep.equal({ kind: 'not_found' });
    });

    it('malformed template JSON is unavailable, never an empty success', async () => {
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => '{broken',
            nowMs: () => 1000,
        });
        expect(await source.getRoster()).to.equal(undefined);
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
    });
});
