import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { createFakeKmsEnvelopeClient, InMemoryByokVaultStore } from './byokTestFakes';
import {
    ByokModelDiscoveryDeps,
    handleByokModelDiscoveryRequest,
} from './byokModelDiscovery';
import { handleByokCredentialEnroll } from './byokVault';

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
        deps.byokStore = {
            put: (uid, record) => inner.put(uid, record),
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
            delete: (uid, id) => inner.delete(uid, id),
            getByProvider: (uid, provider) => inner.getByProvider(uid, provider),
        };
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
