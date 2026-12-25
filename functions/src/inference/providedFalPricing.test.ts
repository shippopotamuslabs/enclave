import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import type { FalModelDescriptor } from './falModelCatalog';
import type { PricingServeResult } from './falPricingBuilder';
import {
    getDefaultFalPricingResolver,
    handleProvidedFalPricingRefreshRequest,
    handleRebuildFalPricing,
    pricingPopulationFromDescriptors,
    PRICING_REFRESH_RATE_LIMIT,
    ProvidedFalPricingDeps,
    rebuildFalPricingOptions,
    refreshFalPricingOptions,
} from './providedFalPricing';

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

    pricingBody(): { builtAt: number; pricedModelCount: number; rebuilt: boolean } {
        return this.jsonBody as { builtAt: number; pricedModelCount: number; rebuilt: boolean };
    }
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

const verifyIdToken = async (idToken: string): Promise<{ uid: string }> => {
    if (idToken === VALID_TOKEN) return { uid: 'alice' };
    throw codedError('auth/invalid');
};

function makeHarness(
    overrides: Partial<ProvidedFalPricingDeps> = {},
    serveResult?: PricingServeResult,
): { deps: ProvidedFalPricingDeps; calls: Array<{ refresh?: boolean; allowBuild?: boolean }> } {
    const calls: Array<{ refresh?: boolean; allowBuild?: boolean }> = [];
    const fallback: PricingServeResult = {
        kind: 'ok',
        builtAt: BUILT_AT,
        rebuilt: false,
        fromMemory: true,
        pricing: {
            builtAt: BUILT_AT,
            modelCount: 2,
            entries: {
                'fal-ai/img-a': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
                'fal-ai/vid-a': { kind: 'video', unitPriceMicroUsd: 1_200_000, billingUnit: 'video', currency: 'USD' },
            },
        },
    };
    return {
        deps: {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            pricingService: {
                async getPricing(options) {
                    calls.push(options ?? {});
                    return serveResult ?? fallback;
                },
            },
            nowMs: () => BUILT_AT,
            ...overrides,
        },
        calls,
    };
}

describe('providedFalPricing refresh (ENC-1101)', () => {
    it('rejects unauthenticated callers with 401 unauthenticated', async () => {
        const { deps, calls } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest({ headers: {} }), res, deps);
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
        await handleProvidedFalPricingRefreshRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
        expect(calls).to.have.lengthOf(0);
    });

    it('rejects non-POST with 405 method_not_allowed', async () => {
        const { deps, calls } = makeHarness();
        const req = new FakeRequest();
        req.method = 'GET';
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(req, res, deps);
        expect(res.statusCode).to.equal(405);
        expect(res.errorBody().error.code).to.equal('method_not_allowed');
        expect(calls).to.have.lengthOf(0);
    });

    it('checks the dedicated refresh rate limit and forwards refresh:true', async () => {
        const checkedBuckets: string[] = [];
        const { deps, calls } = makeHarness({
            rateLimiter: {
                assertAndRecord: async (_uid, policy) => {
                    checkedBuckets.push(policy.bucket);
                },
            } as ProvidedFalPricingDeps['rateLimiter'],
        });
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(200);
        expect(calls).to.deep.equal([{ refresh: true }]);
        expect(checkedBuckets).to.include(PRICING_REFRESH_RATE_LIMIT.bucket);
    });

    it('returns 429 when the refresh rate limit is exceeded', async () => {
        const { deps, calls } = makeHarness({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw codedError('resource-exhausted');
                },
            } as ProvidedFalPricingDeps['rateLimiter'],
        });
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(calls).to.have.lengthOf(0);
    });

    it('returns builtAt, pricedModelCount, and rebuilt from the service', async () => {
        const { deps } = makeHarness();
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest({ body: {} }), res, deps);
        expect(res.statusCode).to.equal(200);
        expect(res.pricingBody()).to.deep.equal({
            builtAt: BUILT_AT,
            pricedModelCount: 2,
            rebuilt: false,
        });
    });

    it('maps build_in_progress 503 to unavailable with Retry-After', async () => {
        const { deps } = makeHarness({}, {
            kind: 'error',
            status: 503,
            message: 'Pricing is currently building.',
            reason: 'build_in_progress',
        });
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('unavailable');
        expect(res.headers['Retry-After']).to.equal('30');
    });

    it('returns 500 internal when the pricing service throws unexpectedly', async () => {
        const { deps } = makeHarness({
            pricingService: {
                async getPricing() {
                    throw new Error('unexpected boom');
                },
            },
        });
        const res = new FakeResponse();
        await handleProvidedFalPricingRefreshRequest(new FakeRequest(), res, deps);
        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('internal');
    });

    it('memoizes getDefaultFalPricingResolver', () => {
        expect(getDefaultFalPricingResolver()).to.equal(getDefaultFalPricingResolver());
    });
});

describe('pricingPopulationFromDescriptors (ENC-1101)', () => {
    function descriptor(id: string, image: boolean, video: boolean): FalModelDescriptor {
        return {
            id,
            name: id,
            isImageGenerationCapable: image,
            isVideoGenerationCapable: video,
            isAudioGenerationCapable: false,
            tasks: [],
            inputSchema: {
                aspectRatioOptions: [],
                resolutionOptions: [],
                videoDurationSeconds: [],
                videoDurationTokens: [],
                imageInput: 'NONE',
            },
            outputSchema: { mediaUrlPaths: [] },
        };
    }

    it('classifies image-only, video-only, both-capable, and neither descriptors', () => {
        const population = pricingPopulationFromDescriptors([
            descriptor('fal-ai/img', true, false),
            descriptor('fal-ai/vid', false, true),
            descriptor('fal-ai/both', true, true),
            descriptor('fal-ai/audio', false, false),
        ]);
        // Neither-image-nor-video descriptors are absent; the
        // both-capable descriptor appears once, as video.
        expect(population).to.deep.equal([
            { endpointId: 'fal-ai/img', kind: 'image' },
            { endpointId: 'fal-ai/vid', kind: 'video' },
            { endpointId: 'fal-ai/both', kind: 'video' },
        ]);
    });
});

describe('handleRebuildFalPricing (ENC-1101)', () => {
    it('returns cleanly when scheduled rebuild skips due to build_in_progress', async () => {
        const svc = {
            async rebuildScheduled() {
                return { kind: 'error' as const, status: 409, message: 'busy', reason: 'build_in_progress' };
            },
        };
        await handleRebuildFalPricing(svc);
    });

    it('throws preserving cause on non-lock scheduled rebuild failure', async () => {
        const rootCause = new Error('boom');
        const svc = {
            async rebuildScheduled() {
                return {
                    kind: 'error' as const,
                    status: 502,
                    message: 'err',
                    reason: 'partial_fanout_failure',
                    cause: rootCause,
                };
            },
        };
        let caught: unknown;
        try {
            await handleRebuildFalPricing(svc);
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(Error);
        expect((caught as Error & { cause?: unknown }).cause).to.equal(rootCause);
    });
});

describe('fal pricing endpoint timeouts (ENC-1101)', () => {
    it('gives refresh and rebuild 540s for rate-limit backoff headroom', () => {
        expect(refreshFalPricingOptions.timeoutSeconds).to.equal(540);
        expect(rebuildFalPricingOptions.timeoutSeconds).to.equal(540);
    });
});
