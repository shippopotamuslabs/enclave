import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import type { CatalogServeResult, OpenRouterCatalogReader, OpenRouterCatalogService } from './openRouterCatalogBuilder';
import {
    CATALOG_REFRESH_RATE_LIMIT,
    catalogModelFromLiveModel,
    createProvidedLiveModelResolver,
    getDefaultProvidedLiveModelResolver,
    handleProvidedLiveCatalogRequest,
    handleRebuildOpenRouterCatalog,
    normalizeOpenRouterLiveModels,
    openRouterApiKey,
    ProvidedLiveCatalogDeps,
    providedLiveCatalogOptions,
    rebuildOpenRouterCatalogOptions,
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

    catalogBody(): { models: Array<Record<string, unknown>>; builtAt: number; trendingModelIds: string[] } {
        return this.jsonBody as { models: Array<Record<string, unknown>>; builtAt: number; trendingModelIds: string[] };
    }
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

const verifyIdToken = async (idToken: string): Promise<{ uid: string }> => {
    if (idToken === VALID_TOKEN) return { uid: 'alice' };
    throw codedError('auth/invalid');
};

function makeFakeReader(
    result: CatalogServeResult = {
        kind: 'ok',
        builtAt: BUILT_AT,
        rebuilt: false,
        fromMemory: true,
        trendingModelIds: ['acme/special-model:free'],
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
): { reader: OpenRouterCatalogReader; calls: Array<{ refresh?: boolean; allowBuild?: boolean }> } {
    const calls: Array<{ refresh?: boolean; allowBuild?: boolean }> = [];
    const reader: OpenRouterCatalogReader = {
        async getCatalog(options) {
            calls.push(options ?? {});
            return result;
        },
    };
    return { reader, calls };
}

function makeHarness(
    overrides: Partial<ProvidedLiveCatalogDeps> = {},
    catalogResult?: CatalogServeResult,
): {
    deps: ProvidedLiveCatalogDeps;
    calls: Array<{ refresh?: boolean; allowBuild?: boolean }>;
} {
    const fake = makeFakeReader(catalogResult);
    return {
        deps: {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            catalogService: fake.reader,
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

    it('rate-limits callers with 429 rate_limited', async () => {
        const { deps, calls } = makeHarness({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw codedError('resource-exhausted');
                },
            } as ProvidedLiveCatalogDeps['rateLimiter'],
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(calls).to.have.lengthOf(0);
    });

    it('returns 500 internal when the gate throws unexpectedly', async () => {
        const { deps, calls } = makeHarness({
            assertEntitled: async () => {
                throw new Error('boom');
            },
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('internal');
        expect(calls).to.have.lengthOf(0);
    });

    it('returns merged models and builtAt ignoring client-supplied apiKey', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(
            new FakeRequest({ body: { apiKey: 'sk-client-supplied' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().builtAt).to.equal(BUILT_AT);
        expect(res.catalogBody().models[0].id).to.equal('acme/special-model:free');
        expect(res.catalogBody().trendingModelIds).to.deep.equal(['acme/special-model:free']);
        expect(calls).to.deep.equal([{ refresh: false }]);
    });

    it('treats non-boolean refresh values as false', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ body: { refresh: 'yes' } }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(calls).to.deep.equal([{ refresh: false }]);
    });

    it('forwards refresh:true after checking the dedicated refresh rate limit', async () => {
        const checkedBuckets: string[] = [];
        const { deps, calls } = makeHarness({
            rateLimiter: {
                assertAndRecord: async (_uid, policy) => {
                    checkedBuckets.push(policy.bucket);
                },
            } as ProvidedLiveCatalogDeps['rateLimiter'],
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ body: { refresh: true } }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(calls).to.deep.equal([{ refresh: true }]);
        expect(checkedBuckets).to.include(CATALOG_REFRESH_RATE_LIMIT.bucket);
    });

    it('returns 429 when refresh:true exceeds the refresh rate limit', async () => {
        const { deps, calls } = makeHarness({
            rateLimiter: {
                assertAndRecord: async (_uid, policy) => {
                    if (policy.bucket === CATALOG_REFRESH_RATE_LIMIT.bucket) {
                        throw codedError('resource-exhausted');
                    }
                },
            } as ProvidedLiveCatalogDeps['rateLimiter'],
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest({ body: { refresh: true } }), res, deps);

        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(calls).to.have.lengthOf(0);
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

    it('maps internal build_in_progress 503 to unavailable with Retry-After', async () => {
        const { deps } = makeHarness({}, {
            kind: 'error',
            status: 503,
            message: 'Catalog is currently building.',
            reason: 'build_in_progress',
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('unavailable');
        expect(res.headers['Retry-After']).to.equal('30');
    });

    it('returns 500 internal when catalogService throws unexpectedly', async () => {
        const { deps } = makeHarness({
            catalogService: {
                async getCatalog() {
                    throw new Error('unexpected boom');
                },
            },
        });
        const res = new FakeResponse();
        await handleProvidedLiveCatalogRequest(new FakeRequest(), res, deps);

        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('internal');
    });

    it('falls back to a single /models fetch when cache is unavailable in the proxy resolver', async () => {
        const { reader, calls } = makeFakeReader({
            kind: 'error',
            status: 503,
            message: 'unavailable',
            reason: 'cache_unavailable',
        });
        let fallbackCalls = 0;
        const resolver = createProvidedLiveModelResolver(reader, (async () => {
            fallbackCalls += 1;
            return new Response(
                JSON.stringify({
                    data: [{ id: 'acme/m', name: 'M', pricing: { prompt: '0.000003', completion: '0.000015' } }],
                }),
                { status: 200 },
            );
        }) as typeof fetch);

        const resolved = await resolver.resolveLiveCatalogModel('alice', 'acme/m');
        expect(resolved.kind).to.equal('found');
        expect(calls).to.deep.equal([{ refresh: false, allowBuild: false }]);
        expect(fallbackCalls).to.equal(1);
    });

    it('maps proxy resolver fallback failures to unavailable', async () => {
        const { reader } = makeFakeReader({
            kind: 'error',
            status: 503,
            message: 'unavailable',
            reason: 'cache_unavailable',
        });
        const resolver = createProvidedLiveModelResolver(reader, (async () => {
            throw new Error('network down');
        }) as typeof fetch);
        expect(await resolver.resolveLiveCatalogModel('alice', 'acme/m')).to.deep.equal({
            kind: 'unavailable',
        });
    });

    it('resolves a priced live text model from cached catalog without fallback fetch', async () => {
        const { reader } = makeFakeReader();
        let fallbackCalls = 0;
        const resolver = createProvidedLiveModelResolver(reader, (async () => {
            fallbackCalls += 1;
            throw new Error('should not be called');
        }) as typeof fetch);
        const resolved = await resolver.resolveLiveCatalogModel('alice', 'acme/special-model:free');
        expect(resolved.kind).to.equal('found');
        expect(fallbackCalls).to.equal(0);
    });

    it('rejects image-only and audio-only modalities in catalogModelFromLiveModel', () => {
        const base = { id: 'acme/m', name: 'M', promptUsdPerMillion: 3, completionUsdPerMillion: 15 };
        expect(catalogModelFromLiveModel({ ...base, modality: 'image->image' })).to.equal(undefined);
        expect(catalogModelFromLiveModel({ ...base, modality: 'audio->audio' })).to.equal(undefined);
    });

    it('accepts text, multimodal, and absent modalities in catalogModelFromLiveModel', () => {
        const base = { id: 'acme/m', name: 'M', promptUsdPerMillion: 3, completionUsdPerMillion: 15 };
        expect(catalogModelFromLiveModel({ ...base, modality: 'text->text' })?.modelId).to.equal('acme/m');
        expect(catalogModelFromLiveModel({ ...base, modality: 'text+image->text' })?.modelId).to.equal('acme/m');
        expect(catalogModelFromLiveModel(base)?.modelId).to.equal('acme/m');
    });

    it('rejects omitted prompt pricing in catalogModelFromLiveModel', () => {
        expect(catalogModelFromLiveModel({ id: 'acme/m', name: 'M', completionUsdPerMillion: 15 })).to.equal(undefined);
    });

    it('rejects omitted completion pricing in catalogModelFromLiveModel', () => {
        expect(catalogModelFromLiveModel({ id: 'acme/m', name: 'M', promptUsdPerMillion: 3 })).to.equal(undefined);
    });

    it('carries requiresDataCollection from a merged live model (ENC-1306)', () => {
        const base = { id: 'acme/m', name: 'M', promptUsdPerMillion: 0, completionUsdPerMillion: 0 };
        expect(catalogModelFromLiveModel({ ...base, requiresDataCollection: true })?.requiresDataCollection).to.equal(true);
        expect(catalogModelFromLiveModel(base)).to.not.have.property('requiresDataCollection');
        expect(catalogModelFromLiveModel({ ...base, requiresDataCollection: false })).to.not.have.property('requiresDataCollection');
    });

    it('re-exports normalizeOpenRouterLiveModels', () => {
        expect(normalizeOpenRouterLiveModels({ data: [] })).to.deep.equal([]);
    });

    it('binds the regular OpenRouter API key secret in both catalog function options', () => {
        expect(providedLiveCatalogOptions.secrets).to.have.lengthOf(1);
        expect(providedLiveCatalogOptions.secrets).to.include(openRouterApiKey);
        expect(rebuildOpenRouterCatalogOptions.secrets).to.have.lengthOf(1);
        expect(rebuildOpenRouterCatalogOptions.secrets).to.include(openRouterApiKey);
        expect(openRouterApiKey.name).to.equal('OPENROUTER_API_KEY');
    });

    it('memoizes getDefaultProvidedLiveModelResolver', () => {
        expect(getDefaultProvidedLiveModelResolver()).to.equal(getDefaultProvidedLiveModelResolver());
    });
});

describe('handleRebuildOpenRouterCatalog (ENC-1082)', () => {
    it('returns cleanly when scheduled rebuild skips due to build_in_progress', async () => {
        const svc: Pick<OpenRouterCatalogService, 'rebuildScheduled'> = {
            async rebuildScheduled() {
                return { kind: 'error', status: 409, message: 'busy', reason: 'build_in_progress' };
            },
        };
        await handleRebuildOpenRouterCatalog(svc);
    });

    it('throws preserving cause on non-lock scheduled rebuild failure', async () => {
        const rootCause = new Error('boom');
        const svc: Pick<OpenRouterCatalogService, 'rebuildScheduled'> = {
            async rebuildScheduled() {
                return { kind: 'error', status: 502, message: 'err', reason: 'partial_fanout_failure', cause: rootCause };
            },
        };
        let caught: unknown;
        try {
            await handleRebuildOpenRouterCatalog(svc);
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error & { cause?: unknown }).cause).to.equal(rootCause);
    });
});
