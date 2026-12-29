import { expect } from 'chai';
import 'mocha';
import {
    CatalogModel,
    createProvidedRosterSource,
    extractProvidedModelsJson,
    parseProvidedModelsJson,
    PROVIDED_MODELS_RC_PARAM,
    PROVIDED_ROSTER_CACHE_TTL_MS,
    PROVIDED_ROSTER_FAILURE_BACKOFF_MS,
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

    it('carries a valid cacheReadUsdPerMillion onto the CatalogModel (ENC-1044 R1 #9)', () => {
        const withCache = {
            ...GPT5,
            pricing: {
                promptUsdPerMillion: 1.25,
                completionUsdPerMillion: 10.0,
                cacheReadUsdPerMillion: 0.125,
            },
        };
        const parsed = parseProvidedModelsJson(
            JSON.stringify({ roster: [withCache], defaultEnabledIds: [] }),
        );
        expect(parsed?.roster[0].pricing.cacheReadUsdPerMillion).to.equal(0.125);
        expect(parsed?.roster[0].pricing.promptUsdPerMillion).to.equal(1.25);
        expect(parsed?.roster[0].pricing.completionUsdPerMillion).to.equal(10.0);
    });

    it('drops an invalid cacheReadUsdPerMillion and keeps the row (ENC-1044 R1 #4)', () => {
        for (const badCacheRead of ['bad', -1, null]) {
            const bad = {
                ...GPT5,
                pricing: {
                    promptUsdPerMillion: 1.25,
                    completionUsdPerMillion: 10.0,
                    cacheReadUsdPerMillion: badCacheRead,
                },
            };
            const parsed = parseProvidedModelsJson(
                JSON.stringify({ roster: [bad], defaultEnabledIds: [] }),
            );
            expect(parsed, `cacheRead=${String(badCacheRead)}`).to.not.equal(undefined);
            expect(parsed?.roster[0].pricing.promptUsdPerMillion).to.equal(1.25);
            expect(parsed?.roster[0].pricing.completionUsdPerMillion).to.equal(10.0);
            expect(parsed?.roster[0].pricing).to.not.have.property('cacheReadUsdPerMillion');
        }
    });

    it('carries requiresDataCollection true onto the CatalogModel (ENC-1306)', () => {
        const flagged = { ...GPT5, requiresDataCollection: true };
        const parsed = parseProvidedModelsJson(
            JSON.stringify({ roster: [flagged], defaultEnabledIds: [] }),
        );
        expect(parsed?.roster[0].requiresDataCollection).to.equal(true);
    });

    it('leaves requiresDataCollection absent when the row omits it (ENC-1306)', () => {
        const parsed = parseProvidedModelsJson(rosterJson());
        expect(parsed?.roster[0]).to.not.have.property('requiresDataCollection');
    });

    it('drops a non-boolean requiresDataCollection and keeps the row (ENC-1306)', () => {
        for (const bad of ['yes', 1, null]) {
            const row = { ...GPT5, requiresDataCollection: bad };
            const parsed = parseProvidedModelsJson(
                JSON.stringify({ roster: [row], defaultEnabledIds: [] }),
            );
            expect(parsed, `requiresDataCollection=${String(bad)}`).to.not.equal(undefined);
            expect(parsed?.roster[0]).to.not.have.property('requiresDataCollection');
        }
    });

    // Parity cases (ENC-1042): mirror ProvidedRosterJsonParserTest exactly.

    it('parity: malformed disabled row makes the whole payload unavailable', () => {
        const badDisabled = { ...DISABLED, capabilities: { vision: true, reasoning: true } };
        const bad = JSON.stringify({ roster: [badDisabled, GPT5], defaultEnabledIds: ['openai/gpt-5'] });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('parity: missing tools makes the payload unavailable', () => {
        const bad = { ...GPT5, capabilities: { vision: true, reasoning: true } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: fractional contextLength makes the payload unavailable', () => {
        const bad = { ...GPT5, contextLength: 1.5 };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: fractional maxOutputTokens makes the payload unavailable', () => {
        const bad = { ...GPT5, maxOutputTokens: 128000.5 };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: negative pricing makes the payload unavailable', () => {
        const bad = { ...GPT5, pricing: { promptUsdPerMillion: -0.5, completionUsdPerMillion: 10.0 } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: empty roster array is unavailable', () => {
        expect(parseProvidedModelsJson(JSON.stringify({ roster: [], defaultEnabledIds: [] }))).to.equal(
            undefined,
        );
    });

    it('parity: all-disabled roster is unavailable', () => {
        const bad = JSON.stringify({ roster: [DISABLED], defaultEnabledIds: [] });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('parity: mixed roster with one enabled entry stays valid', () => {
        const parsed = parseProvidedModelsJson(rosterJson());
        expect(parsed?.roster.map((m) => m.modelId)).to.deep.equal([
            'openai/gpt-5',
            'acme/disabled-model',
        ]);
    });

    it('parity: duplicate modelIds make the payload unavailable', () => {
        const dupEnabled = { ...GPT5, displayName: 'Duplicate Row' };
        const bad = JSON.stringify({ roster: [GPT5, dupEnabled], defaultEnabledIds: [] });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('parity: duplicate modelId with a disabled row makes the payload unavailable', () => {
        const dupDisabled = { ...DISABLED, modelId: 'openai/gpt-5', upstreamId: 'openai/gpt-5' };
        const bad = JSON.stringify({ roster: [GPT5, dupDisabled], defaultEnabledIds: [] });
        expect(parseProvidedModelsJson(bad)).to.equal(undefined);
    });

    it('parity: string enabled makes the payload unavailable', () => {
        const bad = { ...GPT5, enabled: 'true' };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: missing enabled makes the payload unavailable', () => {
        const { enabled: _enabled, ...bad } = GPT5;
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string pricing makes the payload unavailable', () => {
        const bad = { ...GPT5, pricing: { promptUsdPerMillion: '1.25', completionUsdPerMillion: 10.0 } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string contextLength makes the payload unavailable', () => {
        const bad = { ...GPT5, contextLength: '400000' };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string maxOutputTokens makes the payload unavailable', () => {
        const bad = { ...GPT5, maxOutputTokens: '128000' };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string completion pricing makes the payload unavailable', () => {
        const bad = {
            ...GPT5,
            pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: '10.0' },
        };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string vision capability makes the payload unavailable', () => {
        const bad = { ...GPT5, capabilities: { vision: 'true', reasoning: true, tools: true } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string reasoning capability makes the payload unavailable', () => {
        const bad = { ...GPT5, capabilities: { vision: true, reasoning: 'true', tools: true } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: string tools capability makes the payload unavailable', () => {
        const bad = { ...GPT5, capabilities: { vision: true, reasoning: true, tools: 'true' } };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: contextLength above Int.MAX_VALUE makes the payload unavailable', () => {
        const bad = { ...GPT5, contextLength: 3000000000 };
        expect(
            parseProvidedModelsJson(JSON.stringify({ roster: [bad], defaultEnabledIds: [] })),
        ).to.equal(undefined);
    });

    it('parity: empty defaultEnabledIds with a valid roster stays valid', () => {
        const parsed = parseProvidedModelsJson(JSON.stringify({ roster: [GPT5], defaultEnabledIds: [] }));
        expect(parsed?.roster.map((m) => m.modelId)).to.deep.equal(['openai/gpt-5']);
        expect(parsed?.defaultEnabledIds).to.deep.equal([]);
    });
});

describe('extractProvidedModelsJson (ENC-1042)', () => {
    it('returns the explicit defaultValue.value', () => {
        const template = {
            parameters: {
                [PROVIDED_MODELS_RC_PARAM]: { defaultValue: { value: '{"roster":[]}' } },
            },
        };
        expect(extractProvidedModelsJson(template)).to.equal('{"roster":[]}');
    });

    it('returns undefined when the parameter is missing', () => {
        expect(extractProvidedModelsJson({ parameters: {} })).to.equal(undefined);
        expect(extractProvidedModelsJson({})).to.equal(undefined);
        expect(extractProvidedModelsJson(undefined)).to.equal(undefined);
    });

    it('returns undefined when the parameter has no defaultValue', () => {
        const template = { parameters: { [PROVIDED_MODELS_RC_PARAM]: {} } };
        expect(extractProvidedModelsJson(template)).to.equal(undefined);
    });

    it('returns undefined for conditionalValues only (conditions are not evaluated)', () => {
        const template = {
            parameters: {
                [PROVIDED_MODELS_RC_PARAM]: {
                    conditionalValues: [{ condition: 'c1', value: '{"roster":[]}' }],
                },
            },
        };
        expect(extractProvidedModelsJson(template)).to.equal(undefined);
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
    it('cold + fetch failure = unavailable, backed off, then refetched', async () => {
        let calls = 0;
        let fail = true;
        let now = 1000;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                if (fail) {
                    throw new Error('rc down');
                }
                return rosterJson();
            },
            nowMs: () => now,
        });

        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        fail = false;
        // Within the failure backoff: no refetch.
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        expect(calls).to.equal(1);
        now += PROVIDED_ROSTER_FAILURE_BACKOFF_MS + 1;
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

        await source.resolveCatalogModel('openai/gpt-5');
        await source.resolveCatalogModel('openai/gpt-5');
        expect(calls).to.equal(1);
        now += PROVIDED_ROSTER_CACHE_TTL_MS + 1;
        await source.resolveCatalogModel('openai/gpt-5');
        expect(calls).to.equal(2);
    });

    it('serves last-known on refresh failure after a first success', async () => {
        let calls = 0;
        let now = 1000;
        let fail = false;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                if (fail) {
                    throw new Error('rc down');
                }
                return rosterJson();
            },
            nowMs: () => now,
        });

        await source.resolveCatalogModel('openai/gpt-5');
        now += PROVIDED_ROSTER_CACHE_TTL_MS + 1;
        fail = true;
        const resolution = await source.resolveCatalogModel('openai/gpt-5');
        expect(resolution.kind).to.equal('found');
        expect(calls).to.equal(2);
        // Within the failure backoff: last-known served, no refetch.
        const backedOff = await source.resolveCatalogModel('openai/gpt-5');
        expect(backedOff.kind).to.equal('found');
        expect(calls).to.equal(2);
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
        expect(b).to.deep.equal({ kind: 'disabled' });
    });

    it('resolves a disabled row as disabled and an absent row as not_found (ENC-1044 R1 MAJOR)', async () => {
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => rosterJson(),
            nowMs: () => 1000,
        });
        expect(await source.resolveCatalogModel('acme/disabled-model')).to.deep.equal({
            kind: 'disabled',
        });
        expect(await source.resolveCatalogModel('nope/nope')).to.deep.equal({
            kind: 'not_found',
        });
        const found = await source.resolveCatalogModel('openai/gpt-5');
        expect(found.kind).to.equal('found');
    });

    it('invalid cacheRead row still parses and resolves without a cache rate (ENC-1044 R1 #4)', async () => {
        const bad = {
            ...GPT5,
            pricing: {
                promptUsdPerMillion: 1.25,
                completionUsdPerMillion: 10.0,
                cacheReadUsdPerMillion: 'bad',
            },
        };
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () =>
                JSON.stringify({ roster: [bad], defaultEnabledIds: [] }),
            nowMs: () => 1000,
        });
        const resolution = await source.resolveCatalogModel('openai/gpt-5');
        expect(resolution.kind).to.equal('found');
        if (resolution.kind === 'found') {
            expect(resolution.model.pricing.cacheReadUsdPerMillion).to.equal(undefined);
            expect(resolution.model.pricing.promptUsdPerMillion).to.equal(1.25);
        }
    });

    it('malformed template JSON is unavailable, never an empty success', async () => {
        let calls = 0;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                return '{broken';
            },
            nowMs: () => 1000,
        });
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        // Within the failure backoff: no refetch.
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        expect(calls).to.equal(1);
    });

    it('absent template param is unavailable and backed off', async () => {
        let calls = 0;
        const source = createProvidedRosterSource({
            fetchTemplateJson: async () => {
                calls += 1;
                return undefined;
            },
            nowMs: () => 1000,
        });
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        // Within the failure backoff: no refetch.
        expect(await source.resolveCatalogModel('openai/gpt-5')).to.deep.equal({ kind: 'unavailable' });
        expect(calls).to.equal(1);
    });
});
