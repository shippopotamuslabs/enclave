import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    catalogModelFromLiveModel,
    createInMemoryLiveCatalogCache,
    createProvidedLiveModelResolver,
    getDefaultProvidedLiveModelResolver,
    handleProvidedLiveCatalogRequest,
    LIVE_CATALOG_CACHE_TTL_MS,
    normalizeOpenRouterLiveModels,
    ProvidedLiveCatalogDeps,
} from './providedLiveCatalog';
import { KeyNotProvisionedError } from './upstreamKeyResolver';

/**
 * ENC-1042: the Provided live catalog is auth + entitlement gated,
 * uses only the server-resolved key, caches server-side, and never
 * serves a garbage upstream payload as success.
 */

const SERVER_KEY = 'sk-server-provisioned-key';
const REVOKED_KEY = 'revoked-key-value';
const CLIENT_KEY = 'sk-client-supplied-key';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const NOW = 1_700_000_000_000;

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
    headers: Record<string, string> = {};

    setHeader(name: string, value: string): this {
        this.headers[name] = value;
        return this;
    }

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
    responseFactory: () => Response | Promise<Response> = () =>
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

function livePayload(): unknown {
    return {
        data: [
            {
                id: 'acme/special-model:free',
                name: 'Acme: Special Model',
                context_length: 200000,
                architecture: { modality: 'text+image->text' },
                pricing: { prompt: '0.000001', completion: '0.000002' },
                top_provider: { context_length: 200000, max_completion_tokens: 8192, is_moderated: false },
            },
            {
                id: 'openai/gpt-5',
                context_length: 400000,
                architecture: { modality: 'text->text' },
                pricing: { prompt: '-1', completion: '-1' },
                top_provider: { context_length: 400000, max_completion_tokens: null, is_moderated: true },
            },
        ],
    };
}

function makeHarness(overrides: Partial<ProvidedLiveCatalogDeps> = {}): {
    deps: ProvidedLiveCatalogDeps;
    fetch: FakeFetch;
    setNow: (ms: number) => void;
} {
    const fakeFetch = new FakeFetch();
    fakeFetch.responseFactory = () => new Response(JSON.stringify(livePayload()), { status: 200 });
    let now = NOW;
    const deps: ProvidedLiveCatalogDeps = {
        verifyIdToken,
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        upstreamKey: async () => ({ rawKey: SERVER_KEY, fromCache: false }),
        upstreamFetch: fakeFetch.fetch,
        cache: createInMemoryLiveCatalogCache(),
        nowMs: () => now,
        ...overrides,
    };
    return { deps, fetch: fakeFetch, setNow: (ms: number) => { now = ms; } };
}

describe('providedLiveCatalog (ENC-1042)', () => {
    it('rejects unauthenticated callers with 401 unauthenticated and no upstream call', async () => {
        const { deps, fetch } = makeHarness();

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(
            new FakeRequest({ headers: {} }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects unentitled callers with 403 entitlement_required and no upstream call', async () => {
        const { deps, fetch } = makeHarness({
            assertEntitled: async () => { throw codedError('permission-denied'); },
        });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('entitled caller gets the normalized live list including non-curated ids, with the server-held key only', async () => {
        const { deps, fetch } = makeHarness();

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(
            new FakeRequest({ body: { apiKey: CLIENT_KEY } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        const models = res.modelsBody().models;
        expect(models.map((m) => m.id)).to.deep.equal(['acme/special-model:free', 'openai/gpt-5']);
        const special = models[0];
        expect(special.name).to.equal('Acme: Special Model');
        expect(special.isMultimodal).to.equal(true);
        expect(special.contextWindowTokens).to.equal(200000);
        expect(special.maxOutputTokens).to.equal(8192);
        expect(special.promptUsdPerMillion).to.equal(1);
        expect(special.completionUsdPerMillion).to.equal(2);
        expect(models[1].isMultimodal).to.equal(false);
        expect(models[1].name).to.equal('openai/gpt-5');
        expect(models[1]).to.not.have.property('maxOutputTokens');
        expect(models[1]).to.not.have.property('promptUsdPerMillion');
        expect(fetch.calls).to.have.lengthOf(1);
        expect(fetch.calls[0].url).to.equal('https://openrouter.ai/api/v1/models');
        expect(fetch.calls[0].init.method).to.equal('GET');
        const auth = (fetch.calls[0].init.headers as Record<string, string>).Authorization;
        expect(auth).to.equal(`Bearer ${SERVER_KEY}`);
        expect(auth).to.not.contain(CLIENT_KEY);
        expect(fetch.calls[0].init.signal).to.be.instanceOf(AbortSignal);
    });

    it('normalization maps only evidenced fields (top_provider.max_completion_tokens)', () => {
        const models = normalizeOpenRouterLiveModels(livePayload());
        expect(models).to.have.lengthOf(2);
        expect(models[0].maxOutputTokens).to.equal(8192);
        expect(models[1].maxOutputTokens).to.equal(undefined);
    });

    it('second call within TTL does not refetch upstream; after TTL it refetches', async () => {
        const { deps, fetch, setNow } = makeHarness();

        const first = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), first, deps);
        expect(first.statusCode).to.equal(200);

        const second = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), second, deps);
        expect(second.statusCode).to.equal(200);
        expect(second.modelsBody().models.map((m) => m.id)).to.deep.equal(
            first.modelsBody().models.map((m) => m.id),
        );
        expect(fetch.calls).to.have.lengthOf(1);

        setNow(NOW + LIVE_CATALOG_CACHE_TTL_MS + 1);
        const third = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), third, deps);
        expect(third.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('missing provisioned key is 403 key_not_provisioned with no upstream call', async () => {
        const { deps, fetch } = makeHarness({
            upstreamKey: async () => { throw new KeyNotProvisionedError(); },
        });
        // A warm cache must not bypass key resolution.
        deps.cache.write([{ id: 'vendor/cached', name: 'Cached' }], NOW);

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('key_not_provisioned');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('upstream non-2xx surfaces upstream_error and caches nothing', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ error: { message: 'Provider down.' } }), { status: 503 });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(res.errorBody().error.message).to.equal('Provider down.');

        fetch.responseFactory = () => new Response(JSON.stringify(livePayload()), { status: 200 });
        const retry = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), retry, deps);
        expect(retry.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('upstream fetch failure surfaces a 502 upstream_error', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = async () => { throw new Error('network down'); };

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
    });

    it('malformed upstream payload is a 502 upstream_error, never a success', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ nope: true }), { status: 200 });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
    });

    it('rejects non-POST with 405 method_not_allowed and no upstream call', async () => {
        const { deps, fetch } = makeHarness();
        const req = new FakeRequest();
        req.method = 'GET';

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(req, res, deps);

        expect(res.statusCode).to.equal(405);
        expect(res.errorBody().error.code).to.equal('method_not_allowed');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rate-limited callers get 429 rate_limited and no upstream call', async () => {
        const { deps, fetch } = makeHarness({
            rateLimiter: {
                assertAndRecord: async () => { throw codedError('resource-exhausted'); },
            } as ProvidedLiveCatalogDeps['rateLimiter'],
        });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('an unexpected gate throw is a 500 internal, never a hang', async () => {
        const { deps, fetch } = makeHarness({
            assertEntitled: async () => { throw new Error('boom'); },
        });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('internal');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('a generic upstreamKey throw is a 500 internal', async () => {
        const { deps, fetch } = makeHarness({
            upstreamKey: async () => { throw new Error('secret store down'); },
        });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('internal');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('200 with an unparseable JSON body is a 502 upstream_error', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () => new Response('not json', { status: 200 });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(fetch.calls).to.have.lengthOf(1);
    });

    it('a non-JSON upstream error body passes through with the generic message', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () => new Response('Bad Gateway', { status: 503 });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(res.errorBody().error.message).to.equal('Upstream provider error.');
    });

    it('cache is a miss exactly at expiresAt', async () => {
        const { deps, fetch, setNow } = makeHarness();

        const first = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), first, deps);
        expect(fetch.calls).to.have.lengthOf(1);

        setNow(NOW + LIVE_CATALOG_CACHE_TTL_MS);
        const second = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), second, deps);
        expect(second.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('concurrent cold-cache requests trigger exactly one upstream fetch', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = async () => {
            await new Promise((resolve) => setTimeout(resolve, 20));
            return new Response(JSON.stringify(livePayload()), { status: 200 });
        };

        const first = new FakeResponse();
        const second = new FakeResponse();
        await Promise.all([
            handleProvidedLiveCatalogRequest(new FakeRequest(), first, deps),
            handleProvidedLiveCatalogRequest(new FakeRequest(), second, deps),
        ]);

        expect(first.statusCode).to.equal(200);
        expect(second.statusCode).to.equal(200);
        expect(second.modelsBody().models.map((m) => m.id)).to.deep.equal(
            first.modelsBody().models.map((m) => m.id),
        );
        expect(fetch.calls).to.have.lengthOf(1);
    });

    it('two deps objects sharing one cache dedupe to exactly one upstream fetch', async () => {
        // ENC-1042 M3: production builds a fresh deps object per request,
        // so dedupe must key on the shared cache, not the deps object.
        const sharedCache = createInMemoryLiveCatalogCache();
        const { deps: firstDeps, fetch } = makeHarness({ cache: sharedCache });
        const { deps: secondDeps } = makeHarness({ cache: sharedCache, upstreamFetch: fetch.fetch });
        fetch.responseFactory = async () => {
            await new Promise((resolve) => setTimeout(resolve, 20));
            return new Response(JSON.stringify(livePayload()), { status: 200 });
        };

        const first = new FakeResponse();
        const second = new FakeResponse();
        await Promise.all([
            handleProvidedLiveCatalogRequest(new FakeRequest(), first, firstDeps),
            handleProvidedLiveCatalogRequest(new FakeRequest(), second, secondDeps),
        ]);

        expect(first.statusCode).to.equal(200);
        expect(second.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(1);
    });

    it('duplicate ids in the live payload keep the first maxOutputTokens value', () => {
        const models = normalizeOpenRouterLiveModels({
            data: [
                { id: 'acme/dup', top_provider: { max_completion_tokens: 111 } },
                { id: 'acme/dup', top_provider: { max_completion_tokens: 222 } },
            ],
        });
        const dup = models.find((m) => m.id === 'acme/dup');
        // normalizeProviderModels keeps both rows; the max-output map is first-wins.
        expect(models.filter((m) => m.id === 'acme/dup').every((m) => m.maxOutputTokens === 111)).to.equal(true);
        expect(dup?.maxOutputTokens).to.equal(111);
    });

    it('upstream 429 forwards the Retry-After header to the client (ENC-1042)', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ error: { message: 'Slow down.' } }), {
                status: 429,
                headers: { 'Retry-After': '17' },
            });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(res.headers['Retry-After']).to.equal('17');
    });

    it('waiter with a valid key retries with its own key after a shared 401 (ENC-1042)', async () => {
        const sharedCache = createInMemoryLiveCatalogCache();
        const { deps: firstDeps, fetch } = makeHarness({
            cache: sharedCache,
            upstreamKey: async () => ({ rawKey: REVOKED_KEY, fromCache: false }),
        });
        const { deps: secondDeps } = makeHarness({
            cache: sharedCache,
            upstreamFetch: fetch.fetch,
            upstreamKey: async () => ({ rawKey: SERVER_KEY, fromCache: false }),
        });
        fetch.responseFactory = async () => {
            await new Promise((resolve) => setTimeout(resolve, 20));
            const last = fetch.calls[fetch.calls.length - 1];
            const auth = (last.init.headers as Record<string, string>).Authorization;
            if (auth === `Bearer ${REVOKED_KEY}`) {
                return new Response(JSON.stringify({ error: { message: 'Revoked.' } }), { status: 401 });
            }
            return new Response(JSON.stringify(livePayload()), { status: 200 });
        };

        const first = new FakeResponse();
        const second = new FakeResponse();
        await Promise.all([
            handleProvidedLiveCatalogRequest(new FakeRequest(), first, firstDeps),
            handleProvidedLiveCatalogRequest(new FakeRequest(), second, secondDeps),
        ]);

        expect(first.statusCode).to.equal(401);
        expect(second.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('waiter with a valid key retries with its own key after a shared 403 (ENC-1042 R4 #6)', async () => {
        const sharedCache = createInMemoryLiveCatalogCache();
        const { deps: firstDeps, fetch } = makeHarness({
            cache: sharedCache,
            upstreamKey: async () => ({ rawKey: REVOKED_KEY, fromCache: false }),
        });
        const { deps: secondDeps } = makeHarness({
            cache: sharedCache,
            upstreamFetch: fetch.fetch,
            upstreamKey: async () => ({ rawKey: SERVER_KEY, fromCache: false }),
        });
        fetch.responseFactory = async () => {
            await new Promise((resolve) => setTimeout(resolve, 20));
            const last = fetch.calls[fetch.calls.length - 1];
            const auth = (last.init.headers as Record<string, string>).Authorization;
            if (auth === `Bearer ${REVOKED_KEY}`) {
                return new Response(JSON.stringify({ error: { message: 'Forbidden.' } }), { status: 403 });
            }
            return new Response(JSON.stringify(livePayload()), { status: 200 });
        };

        const first = new FakeResponse();
        const second = new FakeResponse();
        await Promise.all([
            handleProvidedLiveCatalogRequest(new FakeRequest(), first, firstDeps),
            handleProvidedLiveCatalogRequest(new FakeRequest(), second, secondDeps),
        ]);

        expect(first.statusCode).to.equal(403);
        expect(second.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('two waiters sharing one own key after a shared 401 fire one retry fetch (ENC-1042 R4 #5)', async () => {
        const sharedCache = createInMemoryLiveCatalogCache();
        const { deps: originatorDeps, fetch } = makeHarness({
            cache: sharedCache,
            upstreamKey: async () => ({ rawKey: REVOKED_KEY, fromCache: false }),
        });
        const { deps: waiterDepsA } = makeHarness({
            cache: sharedCache,
            upstreamFetch: fetch.fetch,
            upstreamKey: async () => ({ rawKey: SERVER_KEY, fromCache: false }),
        });
        const { deps: waiterDepsB } = makeHarness({
            cache: sharedCache,
            upstreamFetch: fetch.fetch,
            upstreamKey: async () => ({ rawKey: SERVER_KEY, fromCache: false }),
        });
        fetch.responseFactory = async () => {
            await new Promise((resolve) => setTimeout(resolve, 20));
            const last = fetch.calls[fetch.calls.length - 1];
            const auth = (last.init.headers as Record<string, string>).Authorization;
            if (auth === `Bearer ${REVOKED_KEY}`) {
                return new Response(JSON.stringify({ error: { message: 'Revoked.' } }), { status: 401 });
            }
            return new Response(JSON.stringify(livePayload()), { status: 200 });
        };

        const originator = new FakeResponse();
        const waiterA = new FakeResponse();
        const waiterB = new FakeResponse();
        await Promise.all([
            handleProvidedLiveCatalogRequest(new FakeRequest(), originator, originatorDeps),
            handleProvidedLiveCatalogRequest(new FakeRequest(), waiterA, waiterDepsA),
            handleProvidedLiveCatalogRequest(new FakeRequest(), waiterB, waiterDepsB),
        ]);

        expect(originator.statusCode).to.equal(401);
        expect(waiterA.statusCode).to.equal(200);
        expect(waiterB.statusCode).to.equal(200);
        const serverKeyCalls = fetch.calls.filter(
            (call) =>
                (call.init.headers as Record<string, string>).Authorization ===
                `Bearer ${SERVER_KEY}`,
        );
        expect(serverKeyCalls).to.have.lengthOf(1);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('normalization carries architecture.modality onto DiscoveredModel (ENC-1044 R1 #3)', () => {
        const models = normalizeOpenRouterLiveModels(livePayload());
        expect(models[0].modality).to.equal('text+image->text');
        expect(models[1].modality).to.equal('text->text');
        const noModality = normalizeOpenRouterLiveModels({
            data: [{ id: 'acme/no-modality', pricing: { prompt: '0.000001', completion: '0.000002' } }],
        });
        expect(noModality[0]).to.not.have.property('modality');
    });

    it('catalogModelFromLiveModel rejects a non-text modality and accepts text or absent modality (ENC-1044 R1 #3)', () => {
        const base = {
            id: 'acme/model',
            name: 'Acme Model',
            promptUsdPerMillion: 3,
            completionUsdPerMillion: 15,
        };
        expect(catalogModelFromLiveModel({ ...base, modality: 'image->image' })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ ...base, modality: 'audio->audio' })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ ...base, modality: 'text->text' })?.modelId).to.equal('acme/model');
        expect(catalogModelFromLiveModel({ ...base, modality: 'text+image->text' })?.modelId).to.equal('acme/model');
        expect(catalogModelFromLiveModel(base)?.modelId).to.equal('acme/model');
    });

    it('catalogModelFromLiveModel rejects omitted prompt pricing and omitted completion pricing', () => {
        expect(catalogModelFromLiveModel({ id: 'acme/a', name: 'A', completionUsdPerMillion: 15 })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ id: 'acme/a', name: 'A', promptUsdPerMillion: 3 })).to.equal(undefined);
    });

    it('createProvidedLiveModelResolver maps key failures to unavailable (ENC-1044 R1 #11)', async () => {
        const makeResolver = (upstreamKey: ProvidedLiveCatalogDeps['upstreamKey']) =>
            createProvidedLiveModelResolver({
                upstreamKey,
                upstreamFetch: (async () =>
                    new Response(JSON.stringify(livePayload()), { status: 200 })) as typeof fetch,
                cache: createInMemoryLiveCatalogCache(),
                nowMs: () => NOW,
            });
        const notProvisioned = makeResolver(async () => {
            throw new KeyNotProvisionedError();
        });
        expect(await notProvisioned.resolveLiveCatalogModel('alice', 'acme/special-model:free')).to.deep.equal({
            kind: 'unavailable',
        });
        const generic = makeResolver(async () => {
            throw new Error('secret store down');
        });
        expect(await generic.resolveLiveCatalogModel('alice', 'acme/special-model:free')).to.deep.equal({
            kind: 'unavailable',
        });
    });

    it('getDefaultProvidedLiveModelResolver is memoized (ENC-1044 R1 nit)', () => {
        expect(getDefaultProvidedLiveModelResolver()).to.equal(getDefaultProvidedLiveModelResolver());
    });

    it('empty upstream data array is malformed, not an empty success', async () => {
        const { deps, fetch } = makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ data: [] }), { status: 200 });

        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(502);
        expect(fetch.calls).to.have.lengthOf(1);
    });
});
