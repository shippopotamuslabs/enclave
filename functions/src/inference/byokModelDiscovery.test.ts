import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    createFakeKmsEnvelopeClient,
    delegatingByokVaultStore,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    ByokModelDiscoveryDeps,
    handleByokModelDiscoveryRequest,
} from './byokModelDiscovery';
import { ResolvedCustomBaseUrl } from './customBaseUrl';
import { handleByokCredentialEnroll, sealByokApiKey } from './byokVault';

/**
 * ENC-1035: BYOK discovery returns the provider's live catalog through
 * the proxy — never the server Provided catalog. The OpenRouter case
 * pins independence: eight live rows (one absent from the Provided
 * catalog) all come back, including pricing/context normalization.
 */

const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(overrides: { headers?: { authorization?: string }; body?: unknown } = {}) {
        super();
        Object.assign(this, overrides);
        if (overrides.headers) {
            this.headers = overrides.headers;
        }
        if (overrides.body !== undefined) {
            this.body = overrides.body;
        }
    }
}

class FakeResponse extends EventEmitter {
    statusCode = 0;
    headersSent = false;
    jsonBody: unknown;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    writeHead(): this {
        this.headersSent = true;
        return this;
    }

    write(): boolean {
        return true;
    }

    end(): void {
        this.headersSent = true;
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }

    modelsBody(): { models: Array<Record<string, unknown>> } {
        return this.jsonBody as { models: Array<Record<string, unknown>> };
    }
}

interface FetchCall {
    url: string;
    init: RequestInit;
}

class FakeFetch {
    calls: FetchCall[] = [];
    responseFactory: () => Response = () =>
        new Response(JSON.stringify({ data: [] }), { status: 200 });

    fetch: typeof fetch = async (url, init) => {
        this.calls.push({ url: String(url), init: init ?? {} });
        return this.responseFactory();
    };
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

const verifyIdToken = async (idToken: string): Promise<{ uid: string }> => {
    if (idToken === VALID_TOKEN) {
        return { uid: 'alice' };
    }
    throw codedError('auth/invalid');
};

async function makeHarness(): Promise<{ deps: ByokModelDiscoveryDeps; fetch: FakeFetch }> {
    const store = new InMemoryByokVaultStore();
    const kms = createFakeKmsEnvelopeClient(randomBytes(32));
    await handleByokCredentialEnroll(
        new FakeRequest({ body: { provider: 'openrouter', label: 'Main', apiKey: API_KEY } }),
        new FakeResponse(),
        {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            store,
            kms,
            nowMs: () => 1_700_000_000_000,
            newId: () => 'cred-1',
        },
    );
    const fakeFetch = new FakeFetch();
    return {
        fetch: fakeFetch,
        deps: {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            byokStore: store,
            byokKms: kms,
            upstreamFetch: fakeFetch.fetch,
            nowMs: () => 1_700_000_000_000,
        },
    };
}

describe('byokModelDiscovery (ENC-1035)', () => {
    it('returns the full live OpenRouter catalog for a vaulted credential, uncapped by the Provided catalog', async () => {
        const { deps, fetch } = await makeHarness();
        const liveIds = [
            'openai/gpt-5',
            'google/gemini-3-flash-preview',
            'anthropic/claude-sonnet-4.5',
            'deepseek/deepseek-chat-v3.1',
            'x-ai/grok-4.20',
            'acme/special-model:free',
            'acme/another-model',
            'mistralai/mistral-large',
        ];
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    data: liveIds.map((id) => ({
                        id,
                        name: `Name ${id}`,
                        context_length: 200000,
                        architecture: { modality: 'text+image->text' },
                        pricing: { prompt: '0.000001', completion: '0.000002' },
                    })),
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openrouter', credentialId: 'cred-1' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(res.modelsBody().models.map((m) => m.id)).to.deep.equal(liveIds);
        const special = res.modelsBody().models.find((m) => m.id === 'acme/special-model:free');
        expect(special?.isMultimodal).to.equal(true);
        expect(special?.contextWindowTokens).to.equal(200000);
        expect(special?.promptUsdPerMillion).to.equal(1);
        expect(special?.completionUsdPerMillion).to.equal(2);
        expect(fetch.calls).to.have.lengthOf(1);
        expect(fetch.calls[0].url).to.equal('https://openrouter.ai/api/v1/models');
        expect(fetch.calls[0].init.method).to.equal('GET');
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            `Bearer ${API_KEY}`,
        );
        expect(fetch.calls[0].init.signal).to.be.instanceOf(AbortSignal);
    });

    it('discovers with a just-typed apiKey before enrollment (openai shape)', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({ data: [{ id: 'gpt-5' }, { id: 'gpt-5-mini' }] }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: 'sk-typed' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(res.modelsBody().models.map((m) => m.id)).to.deep.equal(['gpt-5', 'gpt-5-mini']);
        expect(fetch.calls[0].url).to.equal('https://api.openai.com/v1/models');
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            'Bearer sk-typed',
        );
    });

    it('strips the models/ prefix from google rows', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    models: [
                        {
                            name: 'models/gemini-2.5-pro',
                            displayName: 'Gemini 2.5 Pro',
                            inputTokenLimit: 1048576,
                            outputTokenLimit: 65536,
                        },
                    ],
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'google', apiKey: 'goog-typed' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        const [model] = res.modelsBody().models;
        expect(model.id).to.equal('gemini-2.5-pro');
        expect(model.name).to.equal('Gemini 2.5 Pro');
        expect(model.contextWindowTokens).to.equal(1048576);
        expect((fetch.calls[0].init.headers as Record<string, string>)['x-goog-api-key']).to.equal(
            'goog-typed',
        );
        expect(fetch.calls[0].url).to.equal(
            'https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000',
        );
    });

    it('anthropic rows use display_name and the URL carries limit=1000', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    data: [{ id: 'claude-sonnet-4-5', display_name: 'Claude Sonnet 4.5' }],
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'anthropic', apiKey: 'sk-ant-typed' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        const [model] = res.modelsBody().models;
        expect(model.id).to.equal('claude-sonnet-4-5');
        expect(model.name).to.equal('Claude Sonnet 4.5');
        expect(fetch.calls[0].url).to.equal('https://api.anthropic.com/v1/models?limit=1000');
    });

    it('typed key with a control character is a 400 with no upstream call', async () => {
        const { deps, fetch } = await makeHarness();

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: 'sk-bad\nkey' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('typed key over 1024 chars is a 400 with no upstream call', async () => {
        const { deps, fetch } = await makeHarness();

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: 'k'.repeat(1025) } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('padded valid typed key works and is trimmed before header use', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'gpt-5' }] }), { status: 200 });

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: '  tok-padded  ' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            'Bearer tok-padded',
        );
    });

    it('both credentialId and apiKey is a 400 with no upstream call', async () => {
        const { deps, fetch } = await makeHarness();

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: { provider: 'openrouter', credentialId: 'cred-1', apiKey: 'sk-typed' },
            }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('vault credential enrolled for another provider is a 404 with no upstream call', async () => {
        const { deps, fetch } = await makeHarness();

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', credentialId: 'cred-1' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('present-but-malformed credentialId is a 400 with no store or upstream call, even with a typed apiKey (ENC-1020)', async () => {
        const { deps, fetch } = await makeHarness();
        const inner = deps.byokStore;
        let getCalls = 0;
        deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        for (const body of [
            { provider: 'openai', credentialId: 'a/b', apiKey: 'sk-typed' },
            { provider: 'openai', credentialId: '..', apiKey: 'sk-typed' },
            { provider: 'openai', credentialId: '' },
            { provider: 'openai', credentialId: '__x__' },
            { provider: 'openai', credentialId: 42, apiKey: 'sk-typed' },
        ]) {
            const res = new FakeResponse();
            await handleByokModelDiscoveryRequest(new FakeRequest({ body }), res, deps);
            expect(res.statusCode, JSON.stringify(body)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(getCalls).to.equal(0);
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('missing credential and apiKey is a 400 with no upstream call', async () => {
        const { deps, fetch } = await makeHarness();

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openrouter' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });
});

describe('byokModelDiscovery custom base URL (ENC-1499)', () => {
    const publicResolver = async (): Promise<string[]> => ['93.184.216.34'];
    const privateResolver = async (): Promise<string[]> => ['10.0.0.5'];

    interface PinnedCall {
        url: string;
        base: ResolvedCustomBaseUrl;
        pathSuffix: string;
        init: RequestInit;
        addresses: readonly string[] | undefined;
    }

    class FakePinnedFetch {
        calls: PinnedCall[] = [];
        responseFactory: () => Response = () =>
            new Response(JSON.stringify({ data: [] }), { status: 200 });

        fetch = async (
            base: ResolvedCustomBaseUrl,
            pathSuffix: string,
            init: RequestInit,
        ): Promise<Response> => {
            this.calls.push({
                url: `${base.url}${pathSuffix}`,
                base,
                pathSuffix,
                init,
                addresses: base.addresses,
            });
            return this.responseFactory();
        };
    }

    async function makeCustomHarness(
        discoveryResolver: () => Promise<string[]> = publicResolver,
    ): Promise<{
        deps: ByokModelDiscoveryDeps;
        fetch: FakeFetch;
        pinned: FakePinnedFetch;
        store: InMemoryByokVaultStore;
        kms: ReturnType<typeof createFakeKmsEnvelopeClient>;
    }> {
        const store = new InMemoryByokVaultStore();
        const kms = createFakeKmsEnvelopeClient(randomBytes(32));
        await handleByokCredentialEnroll(
            new FakeRequest({
                body: {
                    provider: 'openai',
                    apiKey: API_KEY,
                    baseUrl: 'https://proxy.example.com/v1',
                },
            }),
            new FakeResponse(),
            {
                verifyIdToken,
                assertEntitled: async () => undefined,
                rateLimiter: new InMemoryCallableRateLimiter(),
                store,
                kms,
                nowMs: () => 1_700_000_000_000,
                newId: () => 'cred-custom',
                customBaseUrlResolver: publicResolver,
            },
        );
        const fakeFetch = new FakeFetch();
        const fakePinned = new FakePinnedFetch();
        return {
            fetch: fakeFetch,
            pinned: fakePinned,
            store,
            kms,
            deps: {
                verifyIdToken,
                assertEntitled: async () => undefined,
                rateLimiter: new InMemoryCallableRateLimiter(),
                byokStore: store,
                byokKms: kms,
                upstreamFetch: fakeFetch.fetch,
                pinnedFetch: fakePinned.fetch,
                nowMs: () => 1_700_000_000_000,
                customBaseUrlResolver: discoveryResolver,
            },
        };
    }

    it('vaulted custom base URL replaces the canonical upstream for the models fetch', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        pinned.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'custom-model' }] }), { status: 200 });

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', credentialId: 'cred-custom' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(res.modelsBody().models.map((m) => m.id)).to.deep.equal(['custom-model']);
        expect(pinned.calls).to.have.lengthOf(1);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/v1/models');
        expect(pinned.calls[0].addresses).to.deep.equal(['93.184.216.34']);
        expect(pinned.calls[0].init.method).to.equal('GET');
        expect((pinned.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            `Bearer ${API_KEY}`,
        );
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('typed apiKey with a baseUrl discovers against the custom upstream (openai)', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        pinned.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'gpt-x' }] }), { status: 200 });

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'openai',
                    apiKey: 'sk-typed',
                    baseUrl: 'https://proxy.example.com/v1/',
                },
            }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/v1/models');
        expect(pinned.calls[0].addresses).to.deep.equal(['93.184.216.34']);
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('typed apiKey with a baseUrl keeps the anthropic models path and auth', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        pinned.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'claude-x' }] }), { status: 200 });

        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'anthropic',
                    apiKey: 'sk-ant-typed',
                    baseUrl: 'https://proxy.example.com/v1',
                },
            }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/v1/models?limit=1000');
        expect((pinned.calls[0].init.headers as Record<string, string>)['x-api-key']).to.equal(
            'sk-ant-typed',
        );
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('typed baseUrl on google is a 400 with no upstream call', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'google',
                    apiKey: 'goog-typed',
                    baseUrl: 'https://proxy.example.com/v1',
                },
            }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('SSRF targets are a 400 with no upstream call (typed and vaulted)', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();

        const typed = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'openai',
                    apiKey: 'sk-typed',
                    baseUrl: 'https://169.254.169.254/v1',
                },
            }),
            typed,
            deps,
        );
        expect(typed.statusCode).to.equal(400);
        expect(typed.errorBody().error.code).to.equal('invalid_request');

        const dnsBlocked = await makeCustomHarness(privateResolver);
        const vaulted = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', credentialId: 'cred-custom' } }),
            vaulted,
            dnsBlocked.deps,
        );
        expect(vaulted.statusCode).to.equal(400);
        expect(vaulted.errorBody().error.code).to.equal('invalid_request');
        expect(dnsBlocked.fetch.calls).to.have.lengthOf(0);
        expect(dnsBlocked.pinned.calls).to.have.lengthOf(0);

        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('typed baseUrl resolving to a private address is a 400 with no upstream call', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness(privateResolver);
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'openai',
                    apiKey: 'sk-typed',
                    baseUrl: 'https://proxy.example.com/v1',
                },
            }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('a tampered stored baseUrl is re-validated and never fetched', async () => {
        const { deps, fetch, pinned, store, kms } = await makeCustomHarness();
        const sealed = await sealByokApiKey(kms, API_KEY);
        await store.put('alice', {
            id: 'cred-bad',
            provider: 'openai',
            label: '',
            baseUrl: 'http://proxy.example.com/v1',
            ...sealed,
            createdAtMs: 1,
        });
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', credentialId: 'cred-bad' } }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('canonical typed discovery never consults the resolver', async () => {
        let resolverCalls = 0;
        const { deps, fetch, pinned } = await makeCustomHarness(async () => {
            resolverCalls += 1;
            return ['93.184.216.34'];
        });
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'gpt-5' }] }), { status: 200 });
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: 'sk-typed' } }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        expect(fetch.calls[0].url).to.equal('https://api.openai.com/v1/models');
        expect(pinned.calls).to.have.lengthOf(0);
        expect(resolverCalls).to.equal(0);
    });

    it('vaulted google credential with a stored custom URL fails closed (400, no fetch)', async () => {
        const { deps, fetch, pinned, store, kms } = await makeCustomHarness();
        const sealed = await sealByokApiKey(kms, API_KEY);
        await store.put('alice', {
            id: 'cred-google',
            provider: 'google',
            label: '',
            baseUrl: 'https://proxy.example.com/v1',
            ...sealed,
            createdAtMs: 1,
        });
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'google', credentialId: 'cred-google' } }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('typed anthropic baseUrl without /v1 gets the /v1 models path', async () => {
        const { deps, pinned } = await makeCustomHarness();
        pinned.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'claude-x' }] }), { status: 200 });
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'anthropic',
                    apiKey: 'sk-ant-typed',
                    baseUrl: 'https://proxy.example.com',
                },
            }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/v1/models?limit=1000');

        pinned.calls.length = 0;
        const upper = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'anthropic',
                    apiKey: 'sk-ant-typed',
                    baseUrl: 'https://proxy.example.com/V1',
                },
            }),
            upper,
            deps,
        );
        expect(upper.statusCode).to.equal(200);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/V1/models?limit=1000');
    });

    it('vaulted anthropic baseUrl without /v1 gets the /v1 models path', async () => {
        const { deps, pinned, store, kms } = await makeCustomHarness();
        const sealed = await sealByokApiKey(kms, API_KEY);
        await store.put('alice', {
            id: 'cred-ant-custom',
            provider: 'anthropic',
            label: '',
            baseUrl: 'https://proxy.example.com',
            ...sealed,
            createdAtMs: 1,
        });
        pinned.responseFactory = () =>
            new Response(JSON.stringify({ data: [{ id: 'claude-y' }] }), { status: 200 });
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'anthropic', credentialId: 'cred-ant-custom' } }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        expect(pinned.calls[0].url).to.equal('https://proxy.example.com/v1/models?limit=1000');
    });

    it('valid body baseUrl alongside credentialId is a 400 with no fetch', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({
                body: {
                    provider: 'openai',
                    credentialId: 'cred-custom',
                    baseUrl: 'https://proxy.example.com/v1',
                },
            }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('does not unwrap the vault key when a stored custom URL is invalid or unsupported', async () => {
        const { deps, fetch, pinned, store, kms } = await makeCustomHarness();
        const sealed = await sealByokApiKey(kms, API_KEY);
        await store.put('alice', {
            id: 'cred-bad-kms',
            provider: 'openai',
            label: '',
            baseUrl: 'http://proxy.example.com/v1',
            ...sealed,
            createdAtMs: 1,
        });
        await store.put('alice', {
            id: 'cred-google-kms',
            provider: 'google',
            label: '',
            baseUrl: 'https://proxy.example.com/v1',
            ...sealed,
            createdAtMs: 1,
        });
        let unwrapCalls = 0;
        const countingDeps: ByokModelDiscoveryDeps = {
            ...deps,
            byokKms: {
                wrapDek: (dek) => kms.wrapDek(dek),
                unwrapDek: async (wrapped) => {
                    unwrapCalls += 1;
                    return kms.unwrapDek(wrapped);
                },
            },
        };
        for (const [provider, credentialId] of [
            ['openai', 'cred-bad-kms'],
            ['google', 'cred-google-kms'],
        ] as const) {
            const res = new FakeResponse();
            await handleByokModelDiscoveryRequest(
                new FakeRequest({ body: { provider, credentialId } }),
                res,
                countingDeps,
            );
            expect(res.statusCode, provider).to.equal(400);
        }
        expect(unwrapCalls).to.equal(0);
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });

    it('redacts the api key from upstream error messages', async () => {
        const { deps, fetch } = await makeCustomHarness();
        const typedKey = 'sk-typed-secret-12345';
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    error: { message: `bad key ${typedKey} Bearer ${typedKey}` },
                }),
                { status: 401 },
            );
        const res = new FakeResponse();
        await handleByokModelDiscoveryRequest(
            new FakeRequest({ body: { provider: 'openai', apiKey: typedKey } }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.message).to.not.include(typedKey);
        expect(res.errorBody().error.message).to.include('[redacted]');
    });

    it('malformed body baseUrl with a credentialId is a 400 with no fetch', async () => {
        const { deps, fetch, pinned } = await makeCustomHarness();
        for (const baseUrl of [42, { host: 'proxy.example.com' }, ['https://proxy.example.com']]) {
            const res = new FakeResponse();
            await handleByokModelDiscoveryRequest(
                new FakeRequest({
                    body: { provider: 'openai', credentialId: 'cred-custom', baseUrl },
                }),
                res,
                deps,
            );
            expect(res.statusCode, JSON.stringify(baseUrl)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(fetch.calls).to.have.lengthOf(0);
        expect(pinned.calls).to.have.lengthOf(0);
    });
});

