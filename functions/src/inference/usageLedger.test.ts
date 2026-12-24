import { expect } from 'chai';
import 'mocha';
import { CatalogModel } from './providedRoster';
import { estimatePromptTokens, estimateTokensRequestMicroUsd } from './reserveEstimator';
import {
    createInMemoryUsageLedgerRepository,
    usdToMicro,
    usdToMicroCeil,
} from './usageLedger';
import { defineUsageLedgerContractTests } from './usageLedgerContract';
import { createUsageMeter, UsageAllowanceUnresolvedError } from './usageMeter';

// Shared reserve/settle/release scenarios live once in
// usageLedgerContract.ts and run here against the in-memory repository
// (and in usageLedgerFirestore.test.ts against the Firestore adapter).
defineUsageLedgerContractTests('in-memory', createInMemoryUsageLedgerRepository);

describe('usage meter service', () => {
    it('resolves the current period from freeAccess docs and mints ids', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const meter = createUsageMeter({
            repo,
            getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
            nowMs: () => Date.UTC(2026, 11, 15),
            newReservationId: () => 'minted-1',
        });
        const result = await meter.reserveTokens({
            uid: 'alice',
            model: 'openai/gpt-5',
            estimatedMicroUsd: 42,
        });
        expect(result.ok).to.equal(true);
        expect(result.periodKey).to.equal('m_2026-12');
        expect(result.period?.allowanceMicroUsd).to.equal(50_000_000);
        expect(await repo.getHold('alice', 'm_2026-12', 'minted-1')).to.not.equal(undefined);
    });

    it('fails closed when resolveAllowance is undefined', async () => {
        const repo = createInMemoryUsageLedgerRepository();
        const meter = createUsageMeter({
            repo,
            // Entitled shapes without a finite period end resolve to no allowance.
            getEntitlementDocs: async () => ({ stripe: { active: true } }),
            nowMs: () => Date.UTC(2026, 11, 15),
            newReservationId: () => 'minted-1',
        });
        let caught: unknown;
        try {
            await meter.reserveTokens({
                uid: 'alice',
                model: 'openai/gpt-5',
                estimatedMicroUsd: 42,
            });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(UsageAllowanceUnresolvedError);
        expect(await repo.getSummary('alice', 'm_2026-12')).to.equal(undefined);
    });
});

function fakeModel(overrides: Partial<CatalogModel> = {}): CatalogModel {
    return {
        modelId: 'fake/model',
        upstreamId: 'fake/model',
        displayName: 'Fake',
        enabled: true,
        contextLength: 128000,
        maxOutputTokens: 8192,
        capabilities: { vision: false, reasoning: false, tools: false },
        pricing: { promptUsdPerMillion: 1, completionUsdPerMillion: 1 },
        ...overrides,
    };
}

describe('estimateTokensRequestMicroUsd', () => {
    it('exact micro math with catalog prices and a caller cap', () => {
        const model = fakeModel({
            modelId: 'openai/gpt-5',
            upstreamId: 'openai/gpt-5',
            capabilities: { vision: true, reasoning: true, tools: true },
            pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
        });
        // 350 chars -> 100 prompt tokens; 1.25 * (100*1.25 + 1000*10) = 12656.25 -> 12657
        const estimate = estimateTokensRequestMicroUsd({
            model,
            messages: [{ role: 'user', content: 'x'.repeat(350) }],
            maxCompletionTokens: 1000,
        });
        expect(estimate).to.equal(12657);
    });

    it('reasoning models default to a 16384 completion cap', () => {
        const model = fakeModel({
            modelId: 'deepseek/deepseek-chat-v3.1',
            upstreamId: 'deepseek/deepseek-chat-v3.1',
            maxOutputTokens: 147456,
            capabilities: { vision: false, reasoning: true, tools: true },
            pricing: { promptUsdPerMillion: 0.25, completionUsdPerMillion: 0.95 },
        });
        // 35 chars -> 10 tokens; 1.25 * (10*0.25 + 16384*0.95) = 19459.125 -> 19460
        const estimate = estimateTokensRequestMicroUsd({
            model,
            messages: [{ role: 'user', content: 'x'.repeat(35) }],
        });
        expect(estimate).to.equal(19460);
    });

    it('non-reasoning models default to 8192 and clamp an oversized caller cap', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(estimateTokensRequestMicroUsd({ model, messages })).to.equal(10240);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 999_999 }),
        ).to.equal(10240);
    });

    it('honors a caller cap and floors it at 1', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10 }),
        ).to.equal(13);
        // a positive fraction floors to 0 then clamps up to 1 token -> ceil(1.25) = 2
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 0.5 }),
        ).to.equal(2);
    });

    it('falls back to the default cap for invalid caller values', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        for (const bad of [0, -5, Number.NaN, Number.POSITIVE_INFINITY, '100', null, undefined]) {
            expect(
                estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: bad }),
            ).to.equal(10240);
        }
    });

    it('bounds the estimate by maxOutputTokens and honors caller max within it', () => {
        const messages = [{ role: 'user', content: '' }];
        // Default below 8192 model max: min(8192, 1000) -> 1.25 * 1000 = 1250.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 1000 }),
                messages,
            }),
        ).to.equal(1250);
        // Caller above the 8192 ceiling but within maxOutputTokens is honored.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 32768 }),
                messages,
                maxCompletionTokens: 20000,
            }),
        ).to.equal(25000);
        // Caller above maxOutputTokens clamps to maxOutputTokens.
        expect(
            estimateTokensRequestMicroUsd({
                model: fakeModel({ maxOutputTokens: 5000 }),
                messages,
                maxCompletionTokens: 99999,
            }),
        ).to.equal(6250);
    });

    it('applies the 1 micro minimum', () => {
        const model = fakeModel({
            pricing: { promptUsdPerMillion: 0, completionUsdPerMillion: 0 },
        });
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages: [{ role: 'user', content: 'hi' }],
                maxCompletionTokens: 1,
            }),
        ).to.equal(1);
    });

    it('counts non-string content parts by JSON length', () => {
        const part = { a: 1 };
        expect(JSON.stringify(part)).to.have.lengthOf(7);
        expect(
            estimatePromptTokens([{ role: 'user', content: [part] }]),
        ).to.equal(2);
        expect(
            estimatePromptTokens([{ role: 'user', content: 'x'.repeat(350) }]),
        ).to.equal(100);
        expect(estimatePromptTokens('not-an-array')).to.equal(0);
        expect(estimatePromptTokens([{ role: 'user' }])).to.equal(0);
    });

    it('uses the MAX of all present max fields (max_completion_tokens/max_tokens)', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxCompletionTokens: 100,
                maxTokens: 500,
            }),
        ).to.equal(625);
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxCompletionTokens: 500,
                maxTokens: 100,
            }),
        ).to.equal(625);
    });

    it('reasoning.max_tokens above max_tokens wins', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({
                model,
                messages,
                maxTokens: 100,
                reasoningMaxTokens: 400,
            }),
        ).to.equal(500);
    });

    it('n=3 triples the completion portion; n clamps to [1, 16]', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 100 }),
        ).to.equal(125);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 100, n: 3 }),
        ).to.equal(375);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10, n: 20 }),
        ).to.equal(200);
    });

    it('tools payload inflates the prompt portion by its JSON length', () => {
        const model = fakeModel();
        const messages = [{ role: 'user', content: '' }];
        const tools = ['x'.repeat(348)];
        expect(JSON.stringify(tools)).to.have.lengthOf(352);
        // 352 extra chars -> ceil(352/3.5)=101 prompt tokens; 1.25*(101+10)=138.75 -> 139
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10, tools }),
        ).to.equal(139);
        expect(
            estimateTokensRequestMicroUsd({ model, messages, maxCompletionTokens: 10 }),
        ).to.equal(13);
    });
});

describe('usd conversion helpers', () => {
    it('usdToMicro rounds half up', () => {
        expect(usdToMicro(0.0012)).to.equal(1200);
        expect(usdToMicro(0.0000005)).to.equal(1);
        expect(usdToMicro(50)).to.equal(50_000_000);
        expect(usdToMicro(0.0000004)).to.equal(0);
    });

    it('usdToMicroCeil rounds up without float overshoot on exact decimals', () => {
        expect(usdToMicroCeil(0.0012)).to.equal(1200);
        expect(usdToMicroCeil(0.0012001)).to.equal(1201);
        expect(usdToMicroCeil(20)).to.equal(20_000_000);
    });
});
