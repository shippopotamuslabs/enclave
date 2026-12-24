import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import type { CatalogServeResult, OpenRouterCatalogService } from './openRouterCatalogBuilder';
import {
    catalogModelFromLiveModel,
    createProvidedLiveModelResolver,
    getDefaultProvidedLiveModelResolver,
    handleProvidedLiveCatalogRequest,
    normalizeOpenRouterLiveModels,
    ProvidedLiveCatalogDeps,
} from './providedLiveCatalog';

const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const BUILT_AT = 1_700_000_000_000;

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(overrides: { headers?: { authorization?: string }; body?: unknown } = {}) {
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

    catalogBody(): { models: Array<Record<string, unknown>>; builtAt: number } {
        return this.jsonBody as { models: Array<Record<string, unknown>>; builtAt: number };
    }
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

const verifyIdToken = async (idToken: string): Promise<{ uid: string }> => {
    if (idToken === VALID_TOKEN) return { uid: 'alice' };
    throw codedError('auth/invalid');
};

function makeFakeCatalogService(
    result: CatalogServeResult = {
        kind: 'ok',
        builtAt: BUILT_AT,
        rebuilt: false,
        fromMemory: true,
        models: [
            {
                id: 'acme/special-model:free',
                name: 'Acme: Special Model',
                isMultimodal: true,
                contextWindowTokens: 200000,
                maxOutputTokens: 8192,
                promptUsdPerMillion: 1,
                completionUsdPerMillion: 2,
                endpoints: [
                    {
                        name: 'Nvidia | special',
                        providerName: 'Nvidia',
                        tag: 'nvidia',
                        status: -2,
                        pricing: { promptUsdPerMillion: 0, completionUsdPerMillion: 0 },
                    },
                ],
            },
        ],
    },
): { service: OpenRouterCatalogService; calls: Array<{ refresh?: boolean }> } {
    const calls: Array<{ refresh?: boolean }> = [];
    const service: OpenRouterCatalogService = {
        async getCatalog(options) {
            calls.push(options ?? {});
            return result;
        },
        async rebuildScheduled() {
            throw new Error('unexpected rebuildScheduled');
        },
    };
    return { service, calls };
}

function makeHarness(
    overrides: Partial<ProvidedLiveCatalogDeps> = {},
    catalogResult?: CatalogServeResult,
): {
    deps: ProvidedLiveCatalogDeps;
    calls: Array<{ refresh?: boolean }>;
} {
    const fake = makeFakeCatalogService(catalogResult);
    return {
        deps: {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            catalogService: fake.service,
            nowMs: () => BUILT_AT,
            ...overrides,
        },
        calls: fake.calls,
    };
}

describe('providedLiveCatalog (ENC-1072 / ENC-1082)', () => {
    it('rejects unauthenticated callers with 401 unauthenticated', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ headers: {} }), res, deps);

        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
        expect(calls).to.have.lengthOf(0);
    });

    it('rejects unentitled callers with 403 entitlement_required', async () => {
        const { deps, calls } = makeHarness({
            assertEntitled: async () => {
                throw codedError('permission-denied');
            },
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
        expect(calls).to.have.lengthOf(0);
    });

    it('rejects non-POST with 405 method_not_allowed', async () => {
        const { deps, calls } = makeHarness();
        const req = new FakeRequest();
        req.method = 'GET';
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(req, res, deps);

        expect(res.statusCode).to.equal(405);
        expect(res.errorBody().error.code).to.equal('method_not_allowed');
        expect(calls).to.have.lengthOf(0);
    });

    it('returns merged models and builtAt to a keyless entitled caller', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ body: {} }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().builtAt).to.equal(BUILT_AT);
        expect(res.catalogBody().models[0].id).to.equal('acme/special-model:free');
        expect(calls).to.deep.equal([{ refresh: false }]);
    });

    it('forwards refresh:true from request body to catalogService', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ body: { refresh: true } }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(calls).to.deep.equal([{ refresh: true }]);
    });

    it('forwards upstream error status and Retry-After header', async () => {
        const { deps } = makeHarness({}, {
            kind: 'error',
            status: 429,
            message: 'Slow down.',
            reason: 'models_upstream_error',
            retryAfter: '17',
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(res.headers['Retry-After']).to.equal('17');
    });

    it('maps catalogService failures to unavailable in the proxy resolver', async () => {
        const { service } = makeFakeCatalogService({
            kind: 'error',
            status: 502,
            message: 'Upstream provider error.',
            reason: 'models_fetch_failed',
        });
        const resolver = createProvidedLiveModelResolver(service);
        expect(await resolver.resolveLiveCatalogModel('alice', 'acme/special-model:free')).to.deep.equal({
            kind: 'unavailable',
        });
    });

    it('resolves a priced live text model for proxy metering', async () => {
        const { service } = makeFakeCatalogService();
        const resolver = createProvidedLiveModelResolver(service);
        const resolved = await resolver.resolveLiveCatalogModel('alice', 'acme/special-model:free');
        expect(resolved.kind).to.equal('found');
    });

    it('rejects non-text modality and missing pricing in catalogModelFromLiveModel', () => {
        const base = { id: 'acme/m', name: 'M', promptUsdPerMillion: 3, completionUsdPerMillion: 15 };
        expect(catalogModelFromLiveModel({ ...base, modality: 'image->image' })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ id: 'acme/m', name: 'M', promptUsdPerMillion: 3 })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ ...base, modality: 'text->text' })?.modelId).to.equal('acme/m');
    });

    it('re-exports normalizeOpenRouterLiveModels and memoizes getDefaultProvidedLiveModelResolver', () => {
        expect(normalizeOpenRouterLiveModels({ data: [] })).to.deep.equal([]);
        expect(getDefaultProvidedLiveModelResolver()).to.equal(getDefaultProvidedLiveModelResolver());
    });
});
