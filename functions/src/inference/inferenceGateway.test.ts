import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { KmsEnvelopeClient, sealByokApiKey } from './byokKms';
import {
    countingByokVaultStore,
    createFakeKmsEnvelopeClient,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    buildChatCompletionsBody,
    createChatCompletionsAdapter,
    GatewayUpstreamHttpError,
    handleInferenceGatewayRequest,
    InferenceGatewayDeps,
} from './inferenceGateway';
import {
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
} from './inferenceProxyContract';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';
import { createUsageMeter, UsageMeter } from './usageMeter';
import { CatalogModel } from './providedRoster';
import { ProvidedLiveModelResolver } from './providedLiveCatalog';
import { toServerTurnRequest, parseEnclaveTurnRequestOrThrow } from './gatewayBoundary';
import { KeyNotProvisionedError } from './upstreamKeyResolver';

/**
 * ENC-1500: inferenceGateway handler + ChatCompletions adapter. Provided
 * turns reserve/settle through the usage meter; BYOK turns never touch
 * the meter, onUsage, or the Provided key resolver.
 */

const RAW_KEY = '[REDACTED]';
const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const VALID_MODEL = 'openai/gpt-5';
const PERIOD_KEY = 'm_2023-11';
const CREDENTIAL_ID = 'cred-1';

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(overrides: Partial<FakeRequest> = {}) {
        super();
        Object.assign(this, overrides);
        if (overrides.headers) this.headers = overrides.headers;
        if (overrides.body !== undefined) this.body = overrides.body;
    }
}

class FakeResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;
    headers: Record<string, string> = {};
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: Buffer[] = [];
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    setHeader(name: string, value: string): void {
        this.headers[name] = value;
    }

    writeHead(status: number, headers: Record<string, string> = {}): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    bodyText(): string {
        return Buffer.concat(this.chunks).toString('utf8');
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }

    expectNoSecrets(): void {
        expect(JSON.stringify(this.jsonBody ?? '')).to.not.include(API_KEY);
        expect(JSON.stringify(this.jsonBody ?? '')).to.not.include(RAW_KEY);
        expect(this.bodyText()).to.not.include(API_KEY);
        expect(this.bodyText()).to.not.include(RAW_KEY);
    }
}

interface FetchCall {
    url: string;
    init: { method?: string; headers?: Record<string, string>; body?: string; signal?: AbortSignal; redirect?: string };
}

class FakeFetch {
    readonly calls: FetchCall[] = [];
    private readonly queue: Array<(init: FetchCall['init']) => Response>;

    constructor(responses: Response[] = []) {
        this.queue = responses.map((response) => () => response);
    }

    push(factory: (init: FetchCall['init']) => Response): void {
        this.queue.push(factory);
    }

    readonly fetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : (input as { url: string }).url;
        const callInit = (init ?? {}) as FetchCall['init'];
        this.calls.push({ url, init: callInit });
        const next = this.queue.shift();
        if (!next) throw new Error('FakeFetch: no queued response');
        return next(callInit);
    };
}

function sseResponse(payloads: unknown[]): Response {
    const text = payloads
        .map((payload) => `data: ${typeof payload === 'string' ? payload : JSON.stringify(payload)}\n\n`)
        .join('');
    return new Response(text, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

function jsonResponse(status: number, body: unknown): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': 'application/json' },
    });
}

function parseEvents(res: FakeResponse): Record<string, unknown>[] {
    return res
        .bodyText()
        .split('\n\n')
        .filter((block) => block.length > 0)
        .map((block) => {
            const line = block.split('\n').find((entry) => entry.startsWith('data:'));
            return JSON.parse(line!.slice('data:'.length)) as Record<string, unknown>;
        });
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
    extra: { baseUrl?: string; ciphertextB64?: string } = {},
): Promise<void> {
    const sealed = await sealByokApiKey(kms, API_KEY);
    await store.put('alice', {
        id: CREDENTIAL_ID,
        provider: provider as never,
        label: 'Main',
        ...(extra.baseUrl !== undefined ? { baseUrl: extra.baseUrl } : {}),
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
                stream: false,
            }),
            harness.deps,
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.writeHeadHeaders['Content-Type']).to.equal('text/event-stream');
        const events = parseEvents(res);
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
        const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
        // Token-priced: 600*1.25 + 400*1.25 (no cache rate) + 500*10 = 6250.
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
        res.expectNoSecrets();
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
        expect(parseEvents(res)[0]).to.deep.equal({ type: 'text_delta', text: 'ok' });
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
    function byokBody(extra: Record<string, unknown> = {}): Record<string, unknown> {
        return {
            model: 'gpt-5',
            credentialId: CREDENTIAL_ID,
            messages: [{ role: 'user', content: 'hi' }],
            stream: true,
            ...extra,
        };
    }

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
        await seedByok(harness.store, harness.kms, 'openai');
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(res.writeHeadStatus).to.equal(200);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/chat/completions');
        expect(harness.fetch.calls[0].init.headers?.Authorization).to.equal(`Bearer ${API_KEY}`);
        const events = parseEvents(res);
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
        await seedByok(harness.store, harness.kms, 'anthropic');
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
        res.expectNoSecrets();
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
            res.expectNoSecrets();
            expect(harness.meterCalls).to.deep.equal({ reserve: 0, settle: 0, release: 0 });
        }
    });

    it('forwards a custom base URL through the pinned fetch', async () => {
        const pinnedCalls: { url: string; addresses: readonly string[] }[] = [];
        const harness = makeDeps({
            resolveCustomBaseUrl: async () => ({
                normalized: 'https://api.custom-proxy.com/v1',
                addresses: ['93.184.216.34'],
            }),
            pinnedFetch: async (url, _init, addresses) => {
                pinnedCalls.push({ url, addresses });
                return sseResponse([
                    { choices: [{ delta: { content: 'via custom' }, finish_reason: 'stop' }] },
                    '[DONE]',
                ]);
            },
        });
        await seedByok(harness.store, harness.kms, 'openai', {
            baseUrl: 'https://api.custom-proxy.com/v1',
        });
        const res = await run(gatewayRequest(byokBody()), harness.deps);
        expect(pinnedCalls).to.deep.equal([
            {
                url: 'https://api.custom-proxy.com/v1/chat/completions',
                addresses: ['93.184.216.34'],
            },
        ]);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(parseEvents(res)[0]).to.deep.equal({ type: 'text_delta', text: 'via custom' });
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

describe('ChatCompletions adapter body (ENC-1500)', () => {
    it('builds system, volatile, parts, tools, sampling, and routing', () => {
        const boundary = parseEnclaveTurnRequestOrThrow({
            model: 'gpt-5',
            systemPrompt: 'Be helpful.',
            volatileContext: 'Today is Tuesday.',
            messages: [
                { role: 'user', content: 'earlier' },
                {
                    role: 'assistant',
                    content: 'checking',
                    reasoningContent: 'hidden reasoning',
                    toolCalls: [{ id: 'call-1', name: 'web_search', arguments: '{"q":"cats"}' }],
                },
                { role: 'tool', toolCallId: 'call-1', content: '{"results":[]}' },
                {
                    role: 'user',
                    parts: [
                        { type: 'text', text: 'What is this?' },
                        { type: 'image', url: 'https://example.com/cat.png' },
                        { type: 'image', data: 'aGVsbG8=', mimeType: 'image/jpeg' },
                    ],
                },
            ],
            tools: [
                { name: 'z_tool', parameters: { type: 'object' } },
                { name: 'web_search', description: 'Search.', parameters: { type: 'object' } },
            ],
            toolChoice: { type: 'function', name: 'web_search' },
            temperature: 0.7,
            topP: 0.9,
            topK: 40,
            maxTokens: 2048,
            reasoningEffort: 'high',
            includeReasoningContent: true,
            openRouterRouting: { order: ['openai'], allowFallbacks: false, dataCollection: 'deny', sort: 'price' },
            stream: true,
        });
        const body = buildChatCompletionsBody(toServerTurnRequest(boundary));
        const messages = body.messages as Record<string, unknown>[];
        expect(messages[0]).to.deep.equal({ role: 'system', content: 'Be helpful.' });
        expect(messages[2]).to.deep.include({ role: 'assistant', reasoning_content: 'hidden reasoning' });
        expect(messages[3]).to.deep.equal({
            role: 'tool',
            tool_call_id: 'call-1',
            content: '{"results":[]}',
        });
        const lastUserContent = messages[4].content as Record<string, unknown>[];
        expect(lastUserContent[0]).to.deep.equal({ type: 'text', text: 'Today is Tuesday.' });
        expect(lastUserContent[1]).to.deep.equal({ type: 'text', text: 'What is this?' });
        expect(lastUserContent[2]).to.deep.equal({
            type: 'image_url',
            image_url: { url: 'https://example.com/cat.png' },
        });
        expect(lastUserContent[3]).to.deep.equal({
            type: 'image_url',
            image_url: { url: 'data:image/jpeg;base64,aGVsbG8=' },
        });
        const tools = body.tools as { function: { name: string } }[];
        expect(tools.map((tool) => tool.function.name)).to.deep.equal(['web_search', 'z_tool']);
        expect(body.tool_choice).to.deep.equal({
            type: 'function',
            function: { name: 'web_search' },
        });
        expect(body).to.deep.include({
            temperature: 0.7,
            top_p: 0.9,
            top_k: 40,
            max_tokens: 2048,
            reasoning_effort: 'high',
            stream: true,
        });
        expect(body.provider).to.deep.equal({
            order: ['openai'],
            allow_fallbacks: false,
            data_collection: 'deny',
            sort: 'price',
        });
        expect(body.stream_options).to.deep.equal({ include_usage: true });
    });

    it('prepends volatile text to a string user message and gates reasoning replay', () => {
        const noReasoning = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                volatileContext: '  volatile note  ',
                messages: [
                    { role: 'assistant', content: 'x', reasoningContent: 'secret chain' },
                    { role: 'user', content: 'live question' },
                ],
            }),
        );
        const body = buildChatCompletionsBody(noReasoning);
        const messages = body.messages as Record<string, unknown>[];
        expect(messages[0]).to.not.have.property('reasoning_content');
        expect(messages[1].content).to.equal('volatile note\n\nlive question');
        expect(body).to.not.have.property('reasoning_effort');
    });

    it('omits reasoning_effort none', () => {
        const request = toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                reasoningEffort: 'none',
            }),
        );
        expect(buildChatCompletionsBody(request)).to.not.have.property('reasoning_effort');
    });
});

describe('ChatCompletions adapter stream (ENC-1500)', () => {
    function serverRequest() {
        return toServerTurnRequest(
            parseEnclaveTurnRequestOrThrow({
                model: 'gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
                stream: true,
            }),
        );
    }

    it('normalizes finish reasons', async () => {
        const cases: [string, string][] = [
            ['stop', 'stop'],
            ['tool_calls', 'tool_use'],
            ['length', 'max_tokens'],
            ['content_filter', 'other'],
        ];
        for (const [raw, expected] of cases) {
            const adapter = createChatCompletionsAdapter({
                callUpstream: async () =>
                    sseResponse([
                        { choices: [{ delta: { content: 'x' }, finish_reason: raw }] },
                        '[DONE]',
                    ]),
                inStreamErrorCode: 'byok_upstream_error',
            });
            const events: unknown[] = [];
            for await (const event of adapter.streamTurn(serverRequest())) {
                events.push(event);
            }
            expect(events.at(-1)).to.deep.include({ type: 'done', finishReason: expected });
        }
    });

    it('normalizes usage including cached and reasoning tokens', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                sseResponse([
                    {
                        choices: [{ delta: { reasoning: 'hmm' } }],
                        usage: {
                            prompt_tokens: 10,
                            completion_tokens: 5,
                            prompt_tokens_details: { cached_tokens: 3 },
                            completion_tokens_details: { reasoning_tokens: 2 },
                            cost: 0.002,
                        },
                    },
                    '[DONE]',
                ]),
            inStreamErrorCode: 'byok_upstream_error',
        });
        const events = [];
        for await (const event of adapter.streamTurn(serverRequest())) {
            events.push(event);
        }
        expect(events[0]).to.deep.equal({ type: 'thinking_delta', text: 'hmm' });
        expect(events[1]).to.deep.equal({
            type: 'usage',
            usage: { inputTokens: 10, outputTokens: 5, cachedTokens: 3, reasoningTokens: 2, costUsd: 0.002 },
        });
    });

    it('throws GatewayUpstreamHttpError on a non-2xx response', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () => jsonResponse(502, { error: { message: 'no' } }),
            inStreamErrorCode: 'byok_upstream_error',
        });
        let caught: unknown;
        try {
            for await (const _event of adapter.streamTurn(serverRequest())) {
                // collect
            }
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(GatewayUpstreamHttpError);
        expect((caught as GatewayUpstreamHttpError).response.status).to.equal(502);
    });

    it('yields a terminal error event for an in-stream error chunk', async () => {
        const adapter = createChatCompletionsAdapter({
            callUpstream: async () =>
                sseResponse([
                    { choices: [{ delta: { content: 'before' } }] },
                    { error: { message: 'provider blew up' } },
                    '[DONE]',
                ]),
            inStreamErrorCode: 'provided_upstream_error',
        });
        const events = [];
        for await (const event of adapter.streamTurn(serverRequest())) {
            events.push(event);
        }
        expect(events.at(-1)).to.deep.equal({
            type: 'error',
            code: 'provided_upstream_error',
            message: 'provider blew up',
        });
    });
});
