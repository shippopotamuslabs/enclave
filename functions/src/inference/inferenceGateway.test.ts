import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { KmsEnvelopeClient, sealByokApiKey } from './byokKms';
import {
    countingByokVaultStore,
    createFakeKmsEnvelopeClient,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import { handleInferenceGatewayRequest, InferenceGatewayDeps } from './inferenceGateway';
import {
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
} from './inferenceProxyContract';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';
import { createUsageMeter, UsageMeter } from './usageMeter';
import { CatalogModel } from './providedRoster';
import { ProvidedLiveModelResolver } from './providedLiveCatalog';
import { buildChatCompletionsBody } from './chatCompletionsAdapter';
import { CustomBaseUrl } from './customBaseUrl';
import { parseEnclaveTurnRequestOrThrow, toServerTurnRequest } from './gatewayBoundary';
import { estimateTokensRequestMicroUsd } from './reserveEstimator';
import { FakeFetch, FakeRequest, FakeResponse, jsonResponse, sseResponse } from './httpTestFakes';
import { KeyNotProvisionedError } from './upstreamKeyResolver';


const RAW_KEY = '[REDACTED]';
const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_MODEL = 'openai/gpt-5';
const PERIOD_KEY = 'm_2023-11';
const CREDENTIAL_ID = 'cred-1';

function expectNoSecrets(res: FakeResponse): void {
    expect(JSON.stringify(res.jsonBody ?? '')).to.not.include(API_KEY);
    expect(JSON.stringify(res.jsonBody ?? '')).to.not.include(RAW_KEY);
    expect(res.bodyText()).to.not.include(API_KEY);
    expect(res.bodyText()).to.not.include(RAW_KEY);
}

const GPT5_MODEL: CatalogModel = {
    modelId: VALID_MODEL,
    upstreamId: VALID_MODEL,
    displayName: 'OpenAI: GPT-5',
    enabled: true,
    contextLength: 400000,
    maxOutputTokens: 128000,
    capabilities: { vision: true, reasoning: true, tools: true },
    pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
};

interface Harness {
    deps: InferenceGatewayDeps;
    fetch: FakeFetch;
    ledger: UsageLedgerRepository;
    usageEvents: InferenceUsageEvent[];
    meterCalls: { reserve: number; settle: number; release: number };
    catalogCalls: () => number;
    vaultGets: () => number;
    kmsUnwraps: () => number;
    upstreamKeyCalls: () => number;
    store: InMemoryByokVaultStore;
    kms: KmsEnvelopeClient;
}

async function seedByok(
    store: InMemoryByokVaultStore,
    kms: KmsEnvelopeClient,
    provider: string,
    extra: { baseUrl?: string; ciphertextB64?: string; openaiApiMode?: 'responses' | 'chat_completions' } = {},
): Promise<void> {
    const sealed = await sealByokApiKey(kms, API_KEY);
    await store.put('alice', {
        id: CREDENTIAL_ID,
        provider: provider as never,
        label: 'Main',
        ...(extra.baseUrl !== undefined ? { baseUrl: extra.baseUrl } : {}),
        ...(extra.openaiApiMode !== undefined ? { openaiApiMode: extra.openaiApiMode } : {}),
        wrappedDekB64: sealed.wrappedDekB64,
        nonceB64: sealed.nonceB64,
        ciphertextB64: extra.ciphertextB64 ?? sealed.ciphertextB64,
        createdAtMs: 1,
    });
}

function makeDeps(
    overrides: Partial<InferenceGatewayDeps> = {},
    fetchResponses: Response[] = [],
    options: { models?: CatalogModel[] } = {},
): Harness {
    const fakeFetch = new FakeFetch(fetchResponses);
    const usageEvents: InferenceUsageEvent[] = [];
    const ledger = createInMemoryUsageLedgerRepository();
    const meterCalls = { reserve: 0, settle: 0, release: 0 };
    const realMeter: UsageMeter = createUsageMeter({
        repo: ledger,
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => 1_700_000_000_000,
        newReservationId: () => 'res-1',
    });
    const usageMeter: UsageMeter = {
        reserveTokens: async (input) => { meterCalls.reserve += 1; return realMeter.reserveTokens(input); },
        reserveCompute: async (input) => realMeter.reserveCompute(input),
        settleUsage: async (input) => { meterCalls.settle += 1; return realMeter.settleUsage(input); },
        releaseUsage: async (input) => { meterCalls.release += 1; return realMeter.releaseUsage(input); },
    };
    let catalogCalls = 0;
    const models = options.models ?? [GPT5_MODEL];
    const providedLiveCatalog: ProvidedLiveModelResolver = {
        resolveLiveCatalogModel: async (_uid, modelId) => {
            catalogCalls += 1;
            const model = models.find((entry) => entry.modelId === modelId);
            return model ? { kind: 'found', model } : { kind: 'not_found' };
        },
    };
    const innerStore = new InMemoryByokVaultStore();
    const counted = countingByokVaultStore(innerStore);
    const baseKms = createFakeKmsEnvelopeClient(randomBytes(32));
    let unwrapCount = 0;
    const kms: KmsEnvelopeClient = {
        wrapDek: (dek) => baseKms.wrapDek(dek),
        unwrapDek: async (wrapped) => {
            unwrapCount += 1;
            return baseKms.unwrapDek(wrapped);
        },
    };
    let upstreamKeyCalls = 0;
    const deps: InferenceGatewayDeps = {
        verifyIdToken: async (token) => {
            if (token === VALID_TOKEN) return { uid: 'alice' };
            throw Object.assign(new Error('invalid token'), { code: 'auth/invalid' });
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        upstreamKey: async () => {
            upstreamKeyCalls += 1;
            return { rawKey: RAW_KEY, fromCache: false };
        },
        upstreamFetch: fakeFetch.fetch,
        onUsage: (event) => { usageEvents.push(event); },
        usageMeter,
        providedLiveCatalog,
        nowMs: () => 1_700_000_000_000,
        byokStore: counted.store,
        byokKms: kms,
        ...overrides,
    };
    return {
        deps,
        fetch: fakeFetch,
        ledger,
        usageEvents,
        meterCalls,
        catalogCalls: () => catalogCalls,
        vaultGets: () => counted.calls.get,
        kmsUnwraps: () => unwrapCount,
        upstreamKeyCalls: () => upstreamKeyCalls,
        store: innerStore,
        kms,
    };
}

async function run(
    req: FakeRequest,
    deps: InferenceGatewayDeps,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleInferenceGatewayRequest(
        req as unknown as InferenceProxyRequestLike,
        res as unknown as InferenceProxyResponseLike,
        deps,
    );
    return res;
}

function gatewayRequest(body: unknown): FakeRequest {
    const req = new FakeRequest();
    req.body = body;
    return req;
}

function byokBody(extra: Record<string, unknown> = {}): Record<string, unknown> {
    return {
        model: 'gpt-5',
        credentialId: CREDENTIAL_ID,
        messages: [{ role: 'user', content: 'hi' }],
        stream: true,
        ...extra,
    };
}

async function waitFor(condition: () => boolean): Promise<void> {
    for (let i = 0; i < 200; i++) {
        if (condition()) return;
        await new Promise((resolve) => setImmediate(resolve));
    }
    throw new Error('waitFor: condition never met');
}

describe('inferenceGateway (ENC-1500) validation', () => {
    it('rejects invalid Provided bodies before catalog lookup', async () => {
        const harness = makeDeps();
        const res = await run(
            gatewayRequest({ model: VALID_MODEL, messages: [] }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.catalogCalls()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.meterCalls.reserve).to.equal(0);
    });

    it('rejects invalid BYOK bodies before vault lookup', async () => {
        const harness = makeDeps();
        const res = await run(
            gatewayRequest({
                model: 'gpt-5',
                credentialId: CREDENTIAL_ID,
                messages: [{ role: 'user', content: '' }],
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.vaultGets()).to.equal(0);
        expect(harness.catalogCalls()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('returns 405 for non-POST and gate errors before parsing', async () => {
        const harness = makeDeps();
        const getReq = new FakeRequest({ method: 'GET' });
        getReq.body = { model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] };
        const res = await run(getReq, harness.deps);
        expect(res.statusCode).to.equal(405);
        expect(res.errorBody().error.code).to.equal('method_not_allowed');
    });
});

describe('inferenceGateway Provided branch', () => {
    it('reserves, streams normalized events, and settles with cached-token pricing', async () => {
        const upstream = sseResponse([
            { model: VALID_MODEL, choices: [{ delta: { content: 'Hel' } }] },
            { model: VALID_MODEL, choices: [{ delta: { content: 'lo' }, finish_reason: 'stop' }] },
            {
                model: VALID_MODEL,
                choices: [],
                usage: {
                    prompt_tokens: 1000,
                    completion_tokens: 500,
                    prompt_tokens_details: { cached_tokens: 400 },
                    completion_tokens_details: { reasoning_tokens: 0 },
                    cost: 0.005,
                },
            },
            '[DONE]',
        ]);
        const harness = makeDeps({}, [upstream]);
        const res = await run(
            gatewayRequest({
                model: VALID_MODEL,
                messages: [{ role: 'user', content: 'hi' }],
            }),
            harness.deps,
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.writeHeadHeaders['Content-Type']).to.equal('text/event-stream');
        const events = res.parseEvents();
        expect(events.map((event) => event.type)).to.deep.equal([
            'text_delta',
            'text_delta',
            'usage',
            'done',
        ]);
        expect(events[2].usage).to.deep.include({
            inputTokens: 1000,
            outputTokens: 500,
            cachedTokens: 400,
            costUsd: 0.005,
        });
        expect(events[3]).to.deep.include({ finishReason: 'stop', resolvedModelId: VALID_MODEL });
        expect(harness.meterCalls).to.deep.equal({ reserve: 1, settle: 1, release: 0 });
        expect(harness.usageEvents).to.have.lengthOf(1);
        expect(harness.usageEvents[0]).to.deep.include({ outcome: 'completed', model: VALID_MODEL });
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(sentBody.provider).to.deep.equal({ data_collection: 'deny' });
        expect(sentBody.stream).to.equal(true);
        expect(harness.fetch.calls[0].init.redirect).to.equal('manual');
        const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
        expect(entry).to.deep.include({
            status: 'completed',
            inputTokens: 1000,
            outputTokens: 500,
            costMicroUsd: 6250,
        });
        expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
    });

    it('maps a missing catalog model to 400 provided_model_not_found without reserving', async () => {
        const harness = makeDeps();
        const res = await run(
            gatewayRequest({ model: 'nope/model', messages: [{ role: 'user', content: 'hi' }] }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('provided_model_not_found');
        expect(harness.meterCalls.reserve).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('overrides caller data_collection with catalog allow for flagged models (ENC-1306)', async () => {
        const flagged: CatalogModel = { ...GPT5_MODEL, requiresDataCollection: true };
        const harness = makeDeps({}, [sseResponse(['[DONE]'])], { models: [flagged] });
        await run(
            gatewayRequest({
                model: VALID_MODEL,
                messages: [{ role: 'user', content: 'hi' }],
                openRouterRouting: { dataCollection: 'deny', sort: 'price' },
            }),
            harness.deps,
        );
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(sentBody.provider).to.deep.equal({ sort: 'price', data_collection: 'allow' });
    });

    it('releases the reservation on a pre-generation upstream error', async () => {
        const harness = makeDeps({}, [
            jsonResponse(503, { error: { message: `down ${RAW_KEY}` } }),
        ]);
        const res = await run(
            gatewayRequest({ model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('provided_upstream_error');
        expectNoSecrets(res);
        expect(harness.meterCalls).to.deep.equal({ reserve: 1, settle: 0, release: 1 });
        expect(harness.usageEvents).to.have.lengthOf(0);
        expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
    });

    it('releases and returns 403 when the Provided key is not provisioned', async () => {
        const harness = makeDeps({
            upstreamKey: async () => { throw new KeyNotProvisionedError(); },
        });
        const res = await run(
            gatewayRequest({ model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('provided_key_not_provisioned');
        expect(harness.meterCalls.release).to.equal(1);
        expect(harness.meterCalls.settle).to.equal(0);
    });

    it('retries once with a force-refreshed key after a cached-key 401', async () => {
        let keyCalls = 0;
        const harness = makeDeps(
            {
                upstreamKey: async (_uid, options) => {
                    keyCalls += 1;
                    return options?.forceRefresh
                        ? { rawKey: 'sk-or-fresh-key-2222', fromCache: false }
                        : { rawKey: 'sk-or-cached-key-1111', fromCache: true };
                },
            },
            [
                jsonResponse(401, { error: { message: 'stale' } }),
                sseResponse([
                    { choices: [{ delta: { content: 'ok' }, finish_reason: 'stop' }] },
                    '[DONE]',
                ]),
            ],
        );
        const res = await run(
            gatewayRequest({ model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] }),
            harness.deps,
        );
        expect(harness.fetch.calls).to.have.lengthOf(2);
        expect(harness.fetch.calls[0].init.headers?.Authorization).to.include('sk-or-cached-key-1111');
        expect(harness.fetch.calls[1].init.headers?.Authorization).to.include('sk-or-fresh-key-2222');
        expect(keyCalls).to.equal(2);
        expect(res.parseEvents()[0]).to.deep.equal({ type: 'text_delta', text: 'ok' });
        expect(harness.meterCalls.settle).to.equal(1);
    });
});

describe('inferenceGateway disconnect', () => {
    it('aborts upstream and releases when the client disconnects before the response', async () => {
        let fetchCalls = 0;
        let sawAborted = false;
        const harness = makeDeps({
            upstreamFetch: (async (_url: unknown, init?: RequestInit) => {
                fetchCalls += 1;
                return new Promise<Response>((_resolve, reject) => {
                    init?.signal?.addEventListener('abort', () => {
                        sawAborted = init.signal?.aborted === true;
                        reject(Object.assign(new Error('aborted'), { name: 'AbortError' }));
                    });
                });
            }) as typeof fetch,
        });
        const req = gatewayRequest({
            model: VALID_MODEL,
            messages: [{ role: 'user', content: 'hi' }],
        });
        const res = new FakeResponse();
        const pending = handleInferenceGatewayRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            harness.deps,
        );
        await waitFor(() => fetchCalls === 1);
        res.emit('close');
        await pending;
        expect(sawAborted).to.equal(true);
        expect(res.headersSent).to.equal(false);
        expect(harness.meterCalls).to.deep.equal({ reserve: 1, settle: 0, release: 1 });
    });

    it('settles aborted usage when the client disconnects mid-stream', async () => {
        const encoder = new TextEncoder();
        const body = new ReadableStream<Uint8Array>({
            start(controller) {
                controller.enqueue(
                    encoder.encode(
                        'data: {"choices":[{"delta":{"content":"partial"}}]}\n\n',
                    ),
                );
            },
        });
        let upstreamAborted = false;
        const harness = makeDeps({
            upstreamFetch: (async (_url: unknown, init?: RequestInit) => {
                init?.signal?.addEventListener('abort', () => {
                    upstreamAborted = true;
                });
                return new Response(body, {
                    status: 200,
                    headers: { 'Content-Type': 'text/event-stream' },
                });
            }) as typeof fetch,
        });
        const req = gatewayRequest({
            model: VALID_MODEL,
            messages: [{ role: 'user', content: 'hi' }],
        });
        const res = new FakeResponse();
        const pending = handleInferenceGatewayRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            harness.deps,
        );
        await waitFor(() => res.bodyText().includes('partial'));
        res.emit('close');
        await pending;
        expect(upstreamAborted).to.equal(true);
        expect(harness.usageEvents).to.have.lengthOf(1);
        expect(harness.usageEvents[0].outcome).to.equal('aborted');
        expect(harness.meterCalls.settle).to.equal(1);
        expect(harness.meterCalls.release).to.equal(0);
    });
});

describe('inferenceGateway BYOK branch', () => {

    it('streams text, reasoning, and indexed/index-less tool calls with zero metering', async () => {
        const harness = makeDeps({}, [
            sseResponse([
                { model: 'gpt-5', choices: [{ delta: { reasoning_content: 'thinking...' } }] },
                {
                    choices: [{
                        delta: {
                            tool_calls: [{
                                index: 0,
                                id: 'call-1',
                                function: { name: 'web_search', arguments: '{"q"' },
                            }],
                        },
                    }],
                },
                {
                    choices: [{
                        delta: {
                            tool_calls: [{ function: { arguments: ':"cats"}' } }],
                        },
                    }],
                },
                {
                    choices: [{
                        delta: {
                            tool_calls: [{
                                id: 'call-2',
                                function: { name: 'other_tool', arguments: '{}' },
                            }],
                        },
                    }],
                },
                { choices: [{ delta: { content: 'done text' }, finish_reason: 'tool_calls' }] },
                {
                    choices: [],
                    usage: { prompt_tokens: 12, completion_tokens: 7, cost: 0.001 },
                },
                '[DONE]',
            ]),
        ]);
        await seedByok(harness.store, harness.kms, 'openai', { openaiApiMode: 'chat_completions' });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.writeHeadStatus).to.equal(200);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/chat/completions');
        expect(harness.fetch.calls[0].init.headers?.Authorization).to.equal(`Bearer ${API_KEY}`);
        const events = res.parseEvents();
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'thinking...' });
        const toolDeltas = events.filter((event) => event.type === 'tool_call_delta');
        expect(toolDeltas.map((event) => event.index)).to.deep.equal([0, 0, 1]);
        expect(toolDeltas[0]).to.deep.include({ id: 'call-1', name: 'web_search' });
        const toolCalls = events.filter((event) => event.type === 'tool_call');
        expect(toolCalls).to.deep.equal([
            { type: 'tool_call', id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' },
            { type: 'tool_call', id: 'call-2', name: 'other_tool', arguments: '{}' },
        ]);
        expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: 'tool_use', resolvedModelId: 'gpt-5' });
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        expect(harness.usageEvents).to.have.lengthOf(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        expect(harness.catalogCalls()).to.equal(0);
    });

    it('maps a missing credential to 404 credential_not_found', async () => {
        const harness = makeDeps();
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('rejects an unsupported BYOK provider before unwrapping', async () => {
        const harness = makeDeps();
        await seedByok(harness.store, harness.kms, 'meta');
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('returns byok_key_unreadable when the vault secret cannot be opened', async () => {
        const harness = makeDeps();
        await seedByok(harness.store, harness.kms, 'openai', {
            ciphertextB64: Buffer.from('tampered-ciphertext-value').toString('base64'),
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('byok_key_unreadable');
        expectNoSecrets(res);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('classifies BYOK upstream 401/404 and redacts the key', async () => {
        for (const [status, code] of [[401, 'byok_key_rejected'], [404, 'byok_model_not_found']] as const) {
            const harness = makeDeps({}, [
                jsonResponse(status, {
                    error: { message: `bad ${API_KEY} Bearer abcdefghij` },
                }),
            ]);
            await seedByok(harness.store, harness.kms, 'openai');
            const res = await run(gatewayRequest(byokBody()), harness.deps);
            expect(res.statusCode).to.equal(status);
            expect(res.errorBody().error.code).to.equal(code);
            expectNoSecrets(res);
            expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        }
    });

    it('forwards a custom base URL through the pinned fetch', async () => {
        const pinnedCalls: { url: string; addresses: readonly string[] | undefined }[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (base, pathSuffix, _init) => {
                pinnedCalls.push({ url: `${base.url}${pathSuffix}`, addresses: base.addresses });
                return sseResponse([
                    { choices: [{ delta: { content: 'via custom' }, finish_reason: 'stop' }] },
                    '[DONE]',
                ]);
            },
        });
        await seedByok(harness.store, harness.kms, 'openai', {
            baseUrl: 'https://api.custom-proxy.com/v1',
            openaiApiMode: 'chat_completions',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(pinnedCalls).to.deep.equal([
            {
                url: 'https://api.custom-proxy.com/v1/chat/completions',
                addresses: ['93.184.216.34'],
            },
        ]);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(res.parseEvents()[0]).to.deep.equal({ type: 'text_delta', text: 'via custom' });
    });

    it('blocks a tampered custom base URL on a provider that cannot carry one', async () => {
        const harness = makeDeps({
            pinnedFetch: async () => { throw new Error('pinned fetch must not run'); },
        });
        await seedByok(harness.store, harness.kms, 'openrouter', {
            baseUrl: 'https://api.custom-proxy.com/v1',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('blocks a structurally invalid custom base URL without fetching', async () => {
        const harness = makeDeps({
            pinnedFetch: async () => { throw new Error('pinned fetch must not run'); },
        });
        await seedByok(harness.store, harness.kms, 'openai', {
            baseUrl: 'http://169.254.169.254/latest',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });
});

describe('inferenceGateway chomp fixes (ENC-1500)', () => {
    it('wakes a pending drain wait on disconnect instead of hanging', async () => {
        const harness = makeDeps({}, [
            sseResponse([
                { choices: [{ delta: { content: 'first' } }] },
                { choices: [{ delta: { content: 'second' }, finish_reason: 'stop' }] },
                '[DONE]',
            ]),
        ]);
        await seedByok(harness.store, harness.kms, 'openai', { openaiApiMode: 'chat_completions' });
        const req = gatewayRequest({
            model: 'gpt-5',
            credentialId: CREDENTIAL_ID,
            messages: [{ role: 'user', content: 'hi' }],
            stream: true,
        });
        const res = new FakeResponse();
        res.writeHook = () => false;
        const pending = handleInferenceGatewayRequest(
            req as unknown as InferenceProxyRequestLike,
            res as unknown as InferenceProxyResponseLike,
            harness.deps,
        );
        await waitFor(() => res.bodyText().includes('first'));
        res.emit('close');
        await pending;
        expect(res.ended).to.equal(true);
        expect(harness.fetch.calls[0].init.signal?.aborted).to.equal(true);
    });

    it('releases the reservation when the Provided stream truncates', async () => {
        const harness = makeDeps({}, [
            sseResponse([{ choices: [{ delta: { content: 'partial' } }] }]),
        ]);
        const res = await run(
            gatewayRequest({ model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] }),
            harness.deps,
        );
        const events = res.parseEvents();
        expect(events.at(-1)).to.deep.include({ type: 'error', code: 'provided_upstream_error' });
        expect(harness.meterCalls).to.deep.equal({ reserve: 1, settle: 0, release: 1 });
        expect(harness.usageEvents).to.have.lengthOf(0);
    });

    it('strips OpenRouter routing for BYOK openai but keeps it for BYOK openrouter', async () => {
        const routing = { order: ['openai'], sort: 'price' };
        const openaiHarness = makeDeps({}, [sseResponse(['[DONE]'])]);
        await seedByok(openaiHarness.store, openaiHarness.kms, 'openai', { openaiApiMode: 'chat_completions' });
        await run(
            gatewayRequest({
                model: 'gpt-5',
                credentialId: CREDENTIAL_ID,
                messages: [{ role: 'user', content: 'hi' }],
                openRouterRouting: routing,
            }),
            openaiHarness.deps,
        );
        const openaiBody = JSON.parse(openaiHarness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(openaiBody).to.not.have.property('provider');

        const routerHarness = makeDeps({}, [sseResponse(['[DONE]'])]);
        await seedByok(routerHarness.store, routerHarness.kms, 'openrouter');
        await run(
            gatewayRequest({
                model: 'openai/gpt-5',
                credentialId: CREDENTIAL_ID,
                messages: [{ role: 'user', content: 'hi' }],
                openRouterRouting: routing,
            }),
            routerHarness.deps,
        );
        const routerBody = JSON.parse(routerHarness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(routerBody.provider).to.deep.equal({ order: ['openai'], sort: 'price' });
        expect(routerHarness.fetch.calls[0].url).to.equal(
            'https://openrouter.ai/api/v1/chat/completions',
        );
    });

    it('emits top_k for Provided and BYOK openrouter bodies only', async () => {
        const provided = makeDeps({}, [sseResponse(['[DONE]'])]);
        await run(
            gatewayRequest({
                model: VALID_MODEL,
                messages: [{ role: 'user', content: 'hi' }],
                topK: 40,
            }),
            provided.deps,
        );
        const providedBody = JSON.parse(provided.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(providedBody.top_k).to.equal(40);

        for (const provider of ['openai', 'deepseek', 'xai', 'zai'] as const) {
            const harness = makeDeps({}, [sseResponse(['[DONE]'])]);
            await seedByok(harness.store, harness.kms, provider);
            await run(
                gatewayRequest({
                    model: 'some-model',
                    credentialId: CREDENTIAL_ID,
                    messages: [{ role: 'user', content: 'hi' }],
                    topK: 40,
                }),
                harness.deps,
            );
            const body = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
            expect(body, provider).to.not.have.property('top_k');
        }

        const router = makeDeps({}, [sseResponse(['[DONE]'])]);
        await seedByok(router.store, router.kms, 'openrouter');
        await run(
            gatewayRequest({
                model: 'openai/gpt-5',
                credentialId: CREDENTIAL_ID,
                messages: [{ role: 'user', content: 'hi' }],
                topK: 40,
            }),
            router.deps,
        );
        const routerBody = JSON.parse(router.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(routerBody.top_k).to.equal(40);
    });

    it('settles partial upstream usage at the reservation estimate', async () => {
        const upstream = sseResponse([
            { choices: [{ delta: { content: 'hi' }, finish_reason: 'stop' }] },
            { choices: [], usage: { prompt_tokens: 1000 } },
            '[DONE]',
        ]);
        const harness = makeDeps({}, [upstream]);
        const estimates: number[] = [];
        const originalReserve = harness.deps.usageMeter.reserveTokens;
        harness.deps.usageMeter = {
            ...harness.deps.usageMeter,
            reserveTokens: async (input) => {
                estimates.push(input.estimatedMicroUsd);
                return originalReserve(input);
            },
        };
        const res = await run(
            gatewayRequest({
                model: VALID_MODEL,
                messages: [{ role: 'user', content: 'hi' }],
            }),
            harness.deps,
        );
        const events = res.parseEvents();
        const usageEvent = events.find((event) => event.type === 'usage');
        expect(usageEvent?.usage).to.deep.include({ inputTokens: 1000, outputTokens: 0 });
        expect(harness.usageEvents).to.have.lengthOf(1);
        expect(harness.usageEvents[0].usage).to.deep.equal({ prompt_tokens: 1000 });
        expect(estimates).to.have.lengthOf(1);
        expect(estimates[0]).to.be.greaterThan(0);
        const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
        expect(entry?.status).to.equal('completed');
        expect(entry?.costMicroUsd).to.equal(estimates[0]);
    });

    it('sizes the reserve estimate from the built wire body', async () => {
        const harness = makeDeps({}, [sseResponse(['[DONE]'])]);
        const estimates: number[] = [];
        const originalReserve = harness.deps.usageMeter.reserveTokens;
        harness.deps.usageMeter = {
            ...harness.deps.usageMeter,
            reserveTokens: async (input) => {
                estimates.push(input.estimatedMicroUsd);
                return originalReserve(input);
            },
        };
        const body = {
            model: VALID_MODEL,
            systemPrompt: 's'.repeat(3500),
            volatileContext: 'v'.repeat(3500),
            messages: [
                {
                    role: 'assistant',
                    content: 'checking',
                    toolCalls: [
                        { id: 'call-1', name: 'web_search', arguments: 'a'.repeat(3500) },
                    ],
                },
                { role: 'user', content: 'hi' },
                { role: 'tool', toolCallId: 'call-1', content: '{}' },
                { role: 'user', content: 'and then?' },
            ],
            tools: [
                {
                    name: 'web_search',
                    description: 'd'.repeat(700),
                    parameters: { type: 'object' },
                },
            ],
            maxTokens: 10,
        };
        await run(gatewayRequest(body), harness.deps);
        const wireBody = buildChatCompletionsBody(toServerTurnRequest(parseEnclaveTurnRequestOrThrow(body)), {
            includeProviderRouting: true,
        });
        const expected = estimateTokensRequestMicroUsd({
            model: GPT5_MODEL,
            messages: wireBody.messages,
            maxTokens: 10,
            tools: wireBody.tools,
            toolChoice: wireBody.tool_choice,
        });
        const minimal = estimateTokensRequestMicroUsd({
            model: GPT5_MODEL,
            messages: [{ role: 'user', content: 'hi' }],
            maxTokens: 10,
        });
        expect(estimates).to.deep.equal([expected]);
        expect(expected).to.be.greaterThan(minimal);
    });
});

describe('inferenceGateway OpenAI Responses routing (ENC-1501)', () => {

    function responsesSse(): Response {
        return sseResponse([
            { type: 'response.created', response: { id: 'resp-1', model: 'gpt-5', status: 'in_progress' } },
            { type: 'response.output_text.delta', delta: 'Hel' },
            { type: 'response.output_text.delta', delta: 'lo' },
            {
                type: 'response.completed',
                response: {
                    id: 'resp-1',
                    model: 'gpt-5',
                    status: 'completed',
                    output: [],
                    usage: {
                        input_tokens: 12,
                        output_tokens: 7,
                        input_tokens_details: { cached_tokens: 3 },
                        output_tokens_details: { reasoning_tokens: 2 },
                    },
                },
            },
        ]);
    }

    it('routes a missing OpenAI mode to /responses with zero metering', async () => {
        const harness = makeDeps({}, [responsesSse()]);
        await seedByok(harness.store, harness.kms, 'openai');
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.writeHeadStatus).to.equal(200);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/responses');
        expect(harness.fetch.calls[0].init.headers?.Authorization).to.equal(`Bearer ${API_KEY}`);
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(sentBody.input).to.deep.equal([
            { role: 'user', content: [{ type: 'input_text', text: 'hi' }] },
        ]);
        expect(sentBody).to.not.have.property('messages');
        const events = res.parseEvents();
        expect(events.map((event) => event.type)).to.deep.equal([
            'text_delta',
            'text_delta',
            'usage',
            'done',
        ]);
        expect(events[2].usage).to.deep.equal({
            inputTokens: 12,
            outputTokens: 7,
            cachedTokens: 3,
            reasoningTokens: 2,
        });
        expect(events[3]).to.deep.include({ finishReason: 'stop', resolvedModelId: 'gpt-5' });
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        expect(harness.usageEvents).to.have.lengthOf(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
    });

    it('routes an explicit responses mode to /responses', async () => {
        const harness = makeDeps({}, [responsesSse()]);
        await seedByok(harness.store, harness.kms, 'openai', { openaiApiMode: 'responses' });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/responses');
        expect(res.parseEvents().at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
    });

    it('routes an explicit chat_completions mode to /chat/completions', async () => {
        const harness = makeDeps({}, [
            sseResponse([
                { model: 'gpt-5', choices: [{ delta: { content: 'cc text' }, finish_reason: 'stop' }] },
                '[DONE]',
            ]),
        ]);
        await seedByok(harness.store, harness.kms, 'openai', { openaiApiMode: 'chat_completions' });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/chat/completions');
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(sentBody.messages).to.deep.equal([{ role: 'user', content: 'hi' }]);
        expect(res.parseEvents()[0]).to.deep.equal({ type: 'text_delta', text: 'cc text' });
    });

    it('joins a custom base URL to /v1/responses in responses mode', async () => {
        const pinnedCalls: { url: string; addresses: readonly string[] | undefined }[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (base, pathSuffix, _init) => {
                pinnedCalls.push({ url: `${base.url}${pathSuffix}`, addresses: base.addresses });
                return responsesSse();
            },
        });
        await seedByok(harness.store, harness.kms, 'openai', {
            baseUrl: 'https://api.custom-proxy.com/v1',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(pinnedCalls).to.deep.equal([
            { url: 'https://api.custom-proxy.com/v1/responses', addresses: ['93.184.216.34'] },
        ]);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(res.parseEvents().at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
    });

    it('joins a custom base URL to /v1/chat/completions in chat_completions mode', async () => {
        const pinnedUrls: string[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (base, pathSuffix) => {
                pinnedUrls.push(`${base.url}${pathSuffix}`);
                return sseResponse([
                    { choices: [{ delta: { content: 'via custom cc' }, finish_reason: 'stop' }] },
                    '[DONE]',
                ]);
            },
        });
        await seedByok(harness.store, harness.kms, 'openai', {
            baseUrl: 'https://api.custom-proxy.com/v1',
            openaiApiMode: 'chat_completions',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(pinnedUrls).to.deep.equal(['https://api.custom-proxy.com/v1/chat/completions']);
        expect(res.parseEvents()[0]).to.deep.equal({ type: 'text_delta', text: 'via custom cc' });
    });

    it('makes exactly one attempt in responses mode for every upstream status (no fallback)', async () => {
        const cases: [number, string][] = [
            [400, 'byok_upstream_error'],
            [401, 'byok_key_rejected'],
            [403, 'byok_key_rejected'],
            [404, 'byok_model_not_found'],
            [405, 'byok_upstream_error'],
            [429, 'byok_upstream_error'],
        ];
        for (const [status, code] of cases) {
            const harness = makeDeps({}, [
                jsonResponse(status, { error: { message: `nope ${API_KEY}` } }),
            ]);
            await seedByok(harness.store, harness.kms, 'openai', { openaiApiMode: 'responses' });
            const res = await run(gatewayRequest(byokBody()), harness.deps);
            expect(harness.fetch.calls, `status ${status}`).to.have.lengthOf(1);
            expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/responses');
            expect(res.statusCode).to.equal(status);
            expect(res.errorBody().error.code).to.equal(code);
            expectNoSecrets(res);
            expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
            expect(harness.usageEvents).to.have.lengthOf(0);
        }
    });

    it('leaves other BYOK providers on Chat Completions', async () => {
        const harness = makeDeps({}, [
            sseResponse([
                { choices: [{ delta: { content: 'router text' }, finish_reason: 'stop' }] },
                '[DONE]',
            ]),
        ]);
        await seedByok(harness.store, harness.kms, 'openrouter');
        const res = await run(gatewayRequest(byokBody({ model: 'openai/gpt-5' })), harness.deps);
        expect(harness.fetch.calls[0].url).to.equal('https://openrouter.ai/api/v1/chat/completions');
        expect(res.parseEvents()[0]).to.deep.equal({ type: 'text_delta', text: 'router text' });
        expect(harness.fetch.calls[0].init.headers).to.not.have.property('x-opencode-session');
    });

    it('sends the session header only for custom base URLs in responses mode with a valid threadId', async () => {
        const canonicalHarness = makeDeps({}, [responsesSse()]);
        await seedByok(canonicalHarness.store, canonicalHarness.kms, 'openai', {
            openaiApiMode: 'responses',
        });
        await run(
            gatewayRequest(byokBody({ threadId: 'ses_abc-123' })),
            canonicalHarness.deps,
        );
        expect(canonicalHarness.fetch.calls[0].init.headers).to.not.have.property(
            'x-opencode-session',
        );
        const canonicalBody = JSON.parse(
            canonicalHarness.fetch.calls[0].init.body as string,
        ) as Record<string, unknown>;
        expect(canonicalBody.store).to.equal(false);
        expect(canonicalBody.prompt_cache_key).to.equal('ses_abc-123');

        const pinnedInits: RequestInit[] = [];
        const okHarness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (_base, _pathSuffix, init) => {
                pinnedInits.push(init);
                return responsesSse();
            },
        });
        await seedByok(okHarness.store, okHarness.kms, 'openai', {
            openaiApiMode: 'responses',
            baseUrl: 'https://api.custom-proxy.com/v1',
        });
        await run(gatewayRequest(byokBody({ threadId: 'ses_abc-123' })), okHarness.deps);
        expect(pinnedInits[0].headers).to.deep.include({
            'x-opencode-session': 'ses_abc-123',
        });
        const customBody = JSON.parse(pinnedInits[0].body as string) as Record<string, unknown>;
        expect(customBody.store).to.equal(false);
        expect(customBody.prompt_cache_key).to.equal('ses_abc-123');

        const ccHarness = makeDeps({}, [sseResponse(['[DONE]'])]);
        await seedByok(ccHarness.store, ccHarness.kms, 'openai', { openaiApiMode: 'chat_completions' });
        await run(gatewayRequest(byokBody({ threadId: 'ses_abc-123' })), ccHarness.deps);
        expect(ccHarness.fetch.calls[0].init.headers).to.not.have.property('x-opencode-session');

        const badHarness = makeDeps({}, [responsesSse()]);
        await seedByok(badHarness.store, badHarness.kms, 'openai', { openaiApiMode: 'responses' });
        await run(
            gatewayRequest(byokBody({ threadId: 'bad\r\nx-injected: 1' })),
            badHarness.deps,
        );
        expect(badHarness.fetch.calls[0].init.headers).to.not.have.property('x-opencode-session');

        const absentHarness = makeDeps({}, [responsesSse()]);
        await seedByok(absentHarness.store, absentHarness.kms, 'openai', { openaiApiMode: 'responses' });
        await run(gatewayRequest(byokBody()), absentHarness.deps);
        expect(absentHarness.fetch.calls[0].init.headers).to.not.have.property('x-opencode-session');
    });
});

describe('inferenceGateway Anthropic routing (ENC-1502)', () => {
    const ANTHROPIC_MODEL = 'claude-sonnet-4-20250514';

    function anthropicSse(): Response {
        return sseResponse([
            {
                type: 'message_start',
                message: {
                    id: 'msg-1',
                    type: 'message',
                    role: 'assistant',
                    model: ANTHROPIC_MODEL,
                    usage: { input_tokens: 12, output_tokens: 1 },
                },
            },
            { type: 'content_block_start', index: 0, content_block: { type: 'text', text: '' } },
            {
                type: 'content_block_delta',
                index: 0,
                delta: { type: 'text_delta', text: 'Hello' },
            },
            { type: 'content_block_stop', index: 0 },
            {
                type: 'message_delta',
                delta: { stop_reason: 'end_turn', stop_sequence: null },
                usage: { output_tokens: 7 },
            },
            { type: 'message_stop' },
        ]);
    }

    function anthropicBody(extra: Record<string, unknown> = {}): Record<string, unknown> {
        return byokBody({ model: ANTHROPIC_MODEL, ...extra });
    }

    it('routes anthropic BYOK to /v1/messages with matrix headers and zero metering', async () => {
        const harness = makeDeps({}, [anthropicSse()]);
        await seedByok(harness.store, harness.kms, 'anthropic');
        const res = await run(gatewayRequest(anthropicBody()), harness.deps);
        expect(res.writeHeadStatus).to.equal(200);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal('https://api.anthropic.com/v1/messages');
        expect(harness.fetch.calls[0].init.headers?.['x-api-key']).to.equal(API_KEY);
        expect(harness.fetch.calls[0].init.headers?.['anthropic-version']).to.equal('2023-06-01');
        expect(harness.fetch.calls[0].init.headers?.['Content-Type']).to.equal('application/json');
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<string, unknown>;
        expect(sentBody.model).to.equal(ANTHROPIC_MODEL);
        expect(sentBody.max_tokens).to.equal(4096);
        expect(sentBody.messages).to.deep.equal([
            { role: 'user', content: [{ type: 'text', text: 'hi' }] },
        ]);
        expect(sentBody).to.not.have.property('input');
        const events = res.parseEvents();
        expect(events.map((event) => event.type)).to.deep.equal([
            'text_delta',
            'usage',
            'done',
        ]);
        expect(events[1].usage).to.deep.equal({ inputTokens: 12, outputTokens: 7 });
        expect(events[2]).to.deep.include({
            finishReason: 'stop',
            resolvedModelId: ANTHROPIC_MODEL,
        });
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        expect(harness.usageEvents).to.have.lengthOf(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        expect(harness.catalogCalls()).to.equal(0);
    });

    it('joins a custom /v1 base URL to /messages through the pinned fetch', async () => {
        const pinnedCalls: { url: string; addresses: readonly string[] | undefined }[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (base, pathSuffix, _init) => {
                pinnedCalls.push({ url: `${base.url}${pathSuffix}`, addresses: base.addresses });
                return anthropicSse();
            },
        });
        await seedByok(harness.store, harness.kms, 'anthropic', {
            baseUrl: 'https://proxy.example.com/v1',
        });
        const res = await run(gatewayRequest(anthropicBody()), harness.deps);
        expect(pinnedCalls).to.deep.equal([
            {
                url: 'https://proxy.example.com/v1/messages',
                addresses: ['93.184.216.34'],
            },
        ]);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(res.parseEvents().at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
    });

    it('joins a bare custom base URL to /v1/messages through the pinned fetch', async () => {
        const pinnedUrls: string[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async (value) =>
                CustomBaseUrl.resolve(value, async () => ['93.184.216.34']),
            pinnedFetch: async (base, pathSuffix) => {
                pinnedUrls.push(`${base.url}${pathSuffix}`);
                return anthropicSse();
            },
        });
        await seedByok(harness.store, harness.kms, 'anthropic', {
            baseUrl: 'https://proxy.example.com',
        });
        await run(gatewayRequest(anthropicBody()), harness.deps);
        expect(pinnedUrls).to.deep.equal(['https://proxy.example.com/v1/messages']);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('makes exactly one attempt for an anthropic upstream error (no fallback)', async () => {
        const harness = makeDeps({}, [
            jsonResponse(401, { type: 'error', error: { message: `bad ${API_KEY}` } }),
        ]);
        await seedByok(harness.store, harness.kms, 'anthropic');
        const res = await run(gatewayRequest(anthropicBody()), harness.deps);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal('https://api.anthropic.com/v1/messages');
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('byok_key_rejected');
        expectNoSecrets(res);
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
    });
});

describe('inferenceGateway Gemini routing (ENC-1503)', () => {
    const GEMINI_MODEL = 'gemini-2.5-flash';
    const GEMINI_URL =
        'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash' +
        ':streamGenerateContent?alt=sse';

    function geminiSse(): Response {
        return sseResponse([
            {
                candidates: [{ content: { role: 'model', parts: [{ text: 'Hello' }] } }],
                modelVersion: GEMINI_MODEL,
            },
            {
                candidates: [
                    {
                        content: { role: 'model', parts: [{ text: ' world' }] },
                        finishReason: 'STOP',
                    },
                ],
                usageMetadata: {
                    promptTokenCount: 9,
                    candidatesTokenCount: 2,
                    cachedContentTokenCount: 4,
                    thoughtsTokenCount: 1,
                    totalTokenCount: 12,
                },
            },
        ]);
    }

    function geminiBody(extra: Record<string, unknown> = {}): Record<string, unknown> {
        return byokBody({ model: GEMINI_MODEL, ...extra });
    }

    it('routes google BYOK to streamGenerateContent with matrix headers and zero metering', async () => {
        const harness = makeDeps({}, [geminiSse()]);
        await seedByok(harness.store, harness.kms, 'google');
        const res = await run(
            gatewayRequest(
                geminiBody({ systemPrompt: 'Be helpful.', temperature: 0.7, maxTokens: 512 }),
            ),
            harness.deps,
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal(GEMINI_URL);
        expect(harness.fetch.calls[0].init.headers?.['x-goog-api-key']).to.equal(API_KEY);
        expect(harness.fetch.calls[0].init.headers).to.not.have.property('Authorization');
        expect(harness.fetch.calls[0].init.headers?.['Content-Type']).to.equal('application/json');
        const sentBody = JSON.parse(harness.fetch.calls[0].init.body as string) as Record<
            string,
            unknown
        >;
        expect(sentBody).to.not.have.property('model');
        expect(sentBody).to.not.have.property('stream');
        expect(sentBody.contents).to.deep.equal([
            { role: 'user', parts: [{ text: 'hi' }] },
        ]);
        expect(sentBody.systemInstruction).to.deep.equal({
            parts: [{ text: 'Be helpful.' }],
        });
        expect(sentBody.generationConfig).to.deep.equal({
            temperature: 0.7,
            maxOutputTokens: 512,
        });
        const events = res.parseEvents();
        expect(events.map((event) => event.type)).to.deep.equal([
            'text_delta',
            'text_delta',
            'usage',
            'done',
        ]);
        expect(events[2].usage).to.deep.equal({
            inputTokens: 9,
            outputTokens: 2,
            cachedTokens: 4,
            reasoningTokens: 1,
        });
        expect(events[3]).to.deep.include({
            finishReason: 'stop',
            resolvedModelId: GEMINI_MODEL,
        });
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        expect(harness.usageEvents).to.have.lengthOf(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        expect(harness.catalogCalls()).to.equal(0);
    });

    it('strips a models/ prefix from the requested model exactly once', async () => {
        const harness = makeDeps({}, [geminiSse()]);
        await seedByok(harness.store, harness.kms, 'google');
        const res = await run(
            gatewayRequest(geminiBody({ model: 'models/gemini-2.5-flash' })),
            harness.deps,
        );
        expect(harness.fetch.calls[0].url).to.equal(GEMINI_URL);
        expect(res.parseEvents().at(-1)).to.deep.include({ type: 'done', finishReason: 'stop' });
    });

    it('rejects a traversal model id before unwrapping or fetching', async () => {
        const harness = makeDeps();
        await seedByok(harness.store, harness.kms, 'google');
        const res = await run(gatewayRequest(geminiBody({ model: '../x' })), harness.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('rejects a custom base URL on a google credential (canonical only)', async () => {
        const harness = makeDeps({
            pinnedFetch: async () => { throw new Error('pinned fetch must not run'); },
        });
        await seedByok(harness.store, harness.kms, 'google', {
            baseUrl: 'https://proxy.example.com/v1beta',
        });
        const res = await run(gatewayRequest(geminiBody()), harness.deps);
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
    });

    it('makes exactly one attempt for a google upstream error (no fallback)', async () => {
        const harness = makeDeps({}, [
            jsonResponse(401, { error: { message: `bad ${API_KEY}` } }),
        ]);
        await seedByok(harness.store, harness.kms, 'google');
        const res = await run(gatewayRequest(geminiBody()), harness.deps);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal(GEMINI_URL);
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('byok_key_rejected');
        expectNoSecrets(res);
        expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
    });
});
