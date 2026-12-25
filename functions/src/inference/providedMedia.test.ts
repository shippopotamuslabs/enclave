import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import * as functions from 'firebase-functions/v1';
import 'mocha';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
} from '../security/httpProxyGuard';
import { sealByokApiKey } from './byokKms';
import {
    BYOK_MEDIA_PROVIDER_MATRIX,
    byokMediaAuthHeader,
    isByokMediaProviderId,
    isByokProviderId,
    isByokVaultProviderId,
} from './byokProviderMatrix';
import {
    createFakeKmsEnvelopeClient,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    createFalPricingResolver,
    FalMediaPricingResolver,
    unitPriceMicroUsdForEntry,
} from './falPricingBuilder';
import { FalPricingBlob, FalPricingKind } from './falPricingStore';
import {
    handleProvidedMediaRequest,
    MEDIA_PROVIDER_RUNNERS,
    ProvidedMediaDeps,
    ProvidedMediaOperationId,
} from './providedMedia';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';
const PERIOD_END = Date.UTC(2027, 0, 1);
const ALLOWANCE_MICRO_USD = 50_000_000;
const SERVER_KEY = 'server-fal-key-do-not-leak';
const VAULT_KEY = 'vault-fal-key-do-not-log';
const STATUS_URL = 'https://queue.fal.run/fal-ai/test-model/requests/req-1/status';
const RESPONSE_URL = 'https://queue.fal.run/fal-ai/test-model/requests/req-1';

class FakeResponse implements HttpProxyResponseLike {
    statusCode = 0;
    body: unknown;
    headersSent = false;
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: string[] = [];

    status(code: number): HttpProxyResponseLike {
        this.statusCode = code;
        return this;
    }
    json(body: unknown): void {
        this.body = body;
        this.statusCode = this.statusCode || 200;
        this.headersSent = true;
    }
    writeHead(status: number, headers: Record<string, string>): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }
    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(String(chunk));
        return true;
    }
    end(): void {
        this.headersSent = true;
    }
    on(): void {}
    errorBody(): { error: { code: string } } {
        return this.body as { error: { code: string } };
    }
}

interface RecordedUpstreamCall {
    url: string;
    method: string;
    headers: Record<string, string>;
    body: unknown;
    redirect: unknown;
    signal: unknown;
}

const CANCEL_URL = 'https://queue.fal.run/fal-ai/test-model/requests/req-1/cancel';

interface FalMockOptions {
    submitStatus?: number;
    submitBody?: unknown;
    pollBodies?: unknown[];
    pollStatus?: number;
    resultStatus?: number;
    resultBody?: unknown;
    throwOn?: 'submit' | 'poll' | 'result';
}

const DEFAULT_IMAGE_RESULT = {
    images: [{ url: 'https://cdn.test/image.png', content_type: 'image/png' }],
    seed: 7,
};
const DEFAULT_VIDEO_RESULT = {
    video: { url: 'https://cdn.test/video.mp4', content_type: 'video/mp4' },
    seed: 9,
};

function makeFalFetch(calls: RecordedUpstreamCall[], options: FalMockOptions): typeof fetch {
    let pollIndex = 0;
    const pollBodies = options.pollBodies ?? [{ status: 'COMPLETED' }];
    const fetchImpl: typeof fetch = async (url, init) => {
        const urlString = String(url);
        const method = init?.method ?? 'GET';
        let parsedBody: unknown;
        if (typeof init?.body === 'string') {
            parsedBody = JSON.parse(init.body) as unknown;
        }
        calls.push({
            url: urlString,
            method,
            headers: (init?.headers ?? {}) as Record<string, string>,
            body: parsedBody,
            redirect: init?.redirect,
            signal: init?.signal,
        });
        const jsonResponse = (body: unknown, status = 200): Response =>
            new Response(JSON.stringify(body), {
                status,
                headers: { 'Content-Type': 'application/json' },
            });
        if (method === 'POST') {
            if (options.throwOn === 'submit') {
                throw new Error('network down');
            }
            return jsonResponse(
                options.submitBody ?? {
                    request_id: 'req-1',
                    status_url: STATUS_URL,
                    response_url: RESPONSE_URL,
                    cancel_url: CANCEL_URL,
                },
                options.submitStatus ?? 200,
            );
        }
        if (urlString === STATUS_URL) {
            if (options.throwOn === 'poll') {
                throw new Error('network down');
            }
            const body = pollBodies[Math.min(pollIndex, pollBodies.length - 1)];
            pollIndex += 1;
            return jsonResponse(body, options.pollStatus ?? 200);
        }
        if (urlString === RESPONSE_URL) {
            if (options.throwOn === 'result') {
                throw new Error('network down');
            }
            return jsonResponse(options.resultBody ?? DEFAULT_IMAGE_RESULT, options.resultStatus ?? 200);
        }
        if (method === 'DELETE') {
            return new Response(null, { status: 204 });
        }
        throw new Error(`unexpected upstream call: ${method} ${urlString}`);
    };
    return fetchImpl;
}

/**
 * ENC-1101 mock pricing-blob entries (micro-USD). Prices differ
 * per model on purpose so tests prove per-model resolution; none
 * of these values is a production price source.
 */
const DEFAULT_PRICING_ENTRIES: FalPricingBlob['entries'] = {
    'fal-ai/flux-pro/kontext': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' },
    'fal-ai/recraft/v3': { kind: 'image', unitPriceMicroUsd: 61_000, billingUnit: 'image', currency: 'USD' },
    'fal-ai/minimax/video-01': { kind: 'video', unitPriceMicroUsd: 1_200_000, billingUnit: 'video', currency: 'USD' },
    'fal-ai/kling-video/v2.1/master/image-to-video': {
        kind: 'video',
        unitPriceMicroUsd: 850_000,
        billingUnit: 'video_second',
        currency: 'USD',
    },
    'fal-ai/nano-banana-pro': { kind: 'image', unitPriceMicroUsd: 70_000, billingUnit: 'megapixel', currency: 'USD' },
    // Live-shaped entry (ENC-1101): Fal bills this edit model per image.
    'fal-ai/nano-banana-pro/edit': { kind: 'image', unitPriceMicroUsd: 150_000, billingUnit: 'images', currency: 'USD' },
    'fal-ai/img-eur': { kind: 'image', unitPriceMicroUsd: 44_000, billingUnit: 'image', currency: 'EUR' },
};

/** Real resolver over a fake cache reader, recording every consultation. */
function fakePricingResolver(
    resolverCalls: Array<[string, FalPricingKind]>,
    entries: FalPricingBlob['entries'] | null = DEFAULT_PRICING_ENTRIES,
): FalMediaPricingResolver {
    const real = createFalPricingResolver({
        async getPricing() {
            if (entries === null) {
                return { kind: 'error', status: 503, message: 'unavailable', reason: 'cache_unavailable' };
            }
            const pricing: FalPricingBlob = {
                builtAt: NOW,
                modelCount: Object.keys(entries).length,
                entries,
            };
            return { kind: 'ok', pricing, builtAt: NOW, rebuilt: false, fromMemory: true };
        },
    });
    return {
        resolveUnitPriceMicroUsd: async (model, kind) => {
            resolverCalls.push([model, kind]);
            return real.resolveUnitPriceMicroUsd(model, kind);
        },
    };
}

interface TestDeps extends ProvidedMediaDeps {
    repo: UsageLedgerRepository;
    upstreamCalls: RecordedUpstreamCall[];
    store: InMemoryByokVaultStore;
    sleepCalls: number[];
    resolverCalls: Array<[string, FalPricingKind]>;
}

async function enroll(
    store: InMemoryByokVaultStore,
    kms: ReturnType<typeof createFakeKmsEnvelopeClient>,
    provider: string,
    id = 'cred-1',
): Promise<void> {
    const sealed = await sealByokApiKey(kms, VAULT_KEY);
    await store.put('alice', {
        id,
        provider: provider as never,
        label: '',
        ...sealed,
        createdAtMs: NOW,
    });
}

async function makeDeps(
    overrides: Partial<ProvidedMediaDeps> = {},
    falOptions: FalMockOptions = {},
    vaultProvider = 'fal',
): Promise<TestDeps> {
    const repo = createInMemoryUsageLedgerRepository();
    const upstreamCalls: RecordedUpstreamCall[] = [];
    const sleepCalls: number[] = [];
    const resolverCalls: Array<[string, FalPricingKind]> = [];
    const store = new InMemoryByokVaultStore();
    const kms = createFakeKmsEnvelopeClient(randomBytes(32));
    await enroll(store, kms, vaultProvider);
    let reservationCounter = 0;
    return {
        verifyIdToken: async () => ({ uid: 'alice' }),
        pricingResolver: fakePricingResolver(resolverCalls),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        upstreamFetch: makeFalFetch(upstreamCalls, falOptions),
        getProviderApiKey: () => SERVER_KEY,
        nowMs: () => NOW,
        newReservationId: () => `res-${++reservationCounter}`,
        sleep: async (ms: number) => {
            sleepCalls.push(ms);
        },
        pollDelayMs: 0,
        maxPollAttempts: 10,
        upstreamTimeoutMs: 30_000,
        byokStore: store,
        byokKms: kms,
        ...overrides,
        repo: (overrides.repo ?? repo) as UsageLedgerRepository,
        upstreamCalls,
        store,
        sleepCalls,
        resolverCalls,
    };
}

function request(
    body: unknown,
    overrides: Partial<HttpProxyRequestLike> = {},
): HttpProxyRequestLike {
    return {
        method: 'POST',
        headers: { authorization: 'Bearer [REDACTED]' },
        body,
        ...overrides,
    };
}

async function run(
    deps: ProvidedMediaDeps,
    operation: ProvidedMediaOperationId,
    req: HttpProxyRequestLike,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleProvidedMediaRequest(req, res, deps, operation);
    return res;
}

async function expectNoLedger(deps: TestDeps): Promise<void> {
    expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
}

/** ENC-1101 slice 6: shared 400/no-meter shape for Provided pricing rejections. */
async function expectInvalidRequestNoMeter(deps: TestDeps, res: FakeResponse): Promise<void> {
    expect(res.statusCode).to.equal(400);
    expect(res.errorBody().error.code).to.equal('invalid_request');
    expect(deps.upstreamCalls).to.have.length(0);
    await expectNoLedger(deps);
}

/** ENC-1101: expected charge comes from the mock pricing blob, never a flat constant. */
function pricedUnitCostMicroUsd(model: string, kind: FalPricingKind): number {
    const unitCostMicroUsd = unitPriceMicroUsdForEntry(DEFAULT_PRICING_ENTRIES[model], kind);
    if (unitCostMicroUsd === undefined) {
        throw new Error(`expected a mock pricing entry for ${model} (${kind})`);
    }
    return unitCostMicroUsd;
}

async function seedSettledCompute(
    repo: UsageLedgerRepository,
    microUsd: number,
): Promise<void> {
    const period = {
        periodKey: PERIOD_KEY,
        allowanceMicroUsd: ALLOWANCE_MICRO_USD,
        periodEndMillis: PERIOD_END,
    };
    await repo.reserve({
        uid: 'alice',
        period,
        kind: 'compute',
        estimatedMicroUsd: Math.max(microUsd, 1),
        nowMs: NOW,
        holdTtlMs: 60_000,
        reservationId: 'seed-compute',
    });
    await repo.settle({
        uid: 'alice',
        periodKey: PERIOD_KEY,
        reservationId: 'seed-compute',
        actualMicroUsd: microUsd,
        outcome: 'completed',
        nowMs: NOW,
    });
}

describe('providedMedia provider matrix', () => {
    it('fal is a media provider, vaultable, but not a chat provider', () => {
        expect(isByokMediaProviderId('fal')).to.equal(true);
        expect(isByokMediaProviderId('higgsfield')).to.equal(false);
        expect(isByokMediaProviderId('constructor')).to.equal(false);
        expect(isByokVaultProviderId('fal')).to.equal(true);
        // Chat semantics unchanged: media ids are not chat providers.
        expect(isByokProviderId('fal')).to.equal(false);
        expect(BYOK_MEDIA_PROVIDER_MATRIX.fal.baseUrl).to.equal('https://queue.fal.run');
        expect(byokMediaAuthHeader('fal', 'secret-key')).to.deep.equal({
            Authorization: 'Key secret-key',
        });
        // The fal queue dialect lives behind the runner map seam.
        expect(MEDIA_PROVIDER_RUNNERS.fal).to.be.an('object');
    });
});

describe('providedMedia Provided gates', () => {
    const imageBody = { model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' };

    it('405 for non-POST', async () => {
        const deps = await makeDeps();
        const res = await run(deps, 'fal_image', request(imageBody, { method: 'GET' }));
        expect(res.statusCode).to.equal(405);
    });

    it('401 without a bearer token or when verification throws', async () => {
        const unauthenticated = await run(
            await makeDeps(),
            'fal_image',
            request(imageBody, { headers: {} }),
        );
        expect(unauthenticated.statusCode).to.equal(401);
        expect(unauthenticated.errorBody().error.code).to.equal('unauthenticated');

        const deps = await makeDeps({
            verifyIdToken: async () => {
                throw new Error('revoked');
            },
        });
        const res = await run(deps, 'fal_video', request(imageBody, { headers: {} }));
        expect(res.statusCode).to.equal(401);
        expect(deps.upstreamCalls).to.have.length(0);
    });

    it('403 entitlement_required when not entitled', async () => {
        const deps = await makeDeps({
            assertEntitled: async () => {
                throw new functions.https.HttpsError('permission-denied', 'Enclave subscription required.');
            },
        });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
        expect(deps.upstreamCalls).to.have.length(0);
    });

    it('429 rate_limited when the shared limiter rejects', async () => {
        const deps = await makeDeps({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw new functions.https.HttpsError('resource-exhausted', 'slow down');
                },
            },
        });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
    });

    it('400 invalid_request for bad params before reserve or upstream', async () => {
        const deps = await makeDeps();
        for (const body of [
            { prompt: 'a red square' },
            { model: 'fal-ai/test', prompt: '   ' },
            { model: '', prompt: 'a red square' },
            { model: '../evil', prompt: 'a red square' },
            { model: 'fal-ai//test', prompt: 'a red square' },
            { model: '/fal-ai/test', prompt: 'a red square' },
            { model: 'https://evil.example/run', prompt: 'a red square' },
            { model: 'fal-ai/test?x=1', prompt: 'a red square' },
            { model: 'fal-ai/test', prompt: 'a red square', provider: 'higgsfield' },
            { model: 'fal-ai/test', prompt: 'a red square', provider: 42 },
        ]) {
            const res = await run(deps, 'fal_image', request(body));
            expect(res.statusCode, JSON.stringify(body)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('Provided branch accepts priced models and meters each at its per-model cost', async () => {
        const pricedImage = await makeDeps();
        const image = await run(
            pricedImage,
            'fal_image',
            request({ model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' }),
        );
        expect(image.statusCode).to.equal(200);
        expect(pricedImage.upstreamCalls[0].url).to.equal(
            'https://queue.fal.run/fal-ai/flux-pro/kontext',
        );
        const imageSummary = await pricedImage.repo.getSummary('alice', PERIOD_KEY);
        expect(imageSummary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/flux-pro/kontext', 'image'),
        );

        const pricedVideo = await makeDeps({}, { resultBody: DEFAULT_VIDEO_RESULT });
        const video = await run(
            pricedVideo,
            'fal_video',
            request({ model: 'fal-ai/minimax/video-01', prompt: 'waves' }),
        );
        expect(video.statusCode).to.equal(200);
        expect(pricedVideo.upstreamCalls[0].url).to.equal(
            'https://queue.fal.run/fal-ai/minimax/video-01',
        );
        const videoSummary = await pricedVideo.repo.getSummary('alice', PERIOD_KEY);
        expect(videoSummary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/minimax/video-01', 'video'),
        );
    });

    it('400 for out-of-range num_images and absurd video durations', async () => {
        const deps = await makeDeps();
        for (const numImages of [0, 11, 1.5, '3']) {
            const res = await run(
                deps,
                'fal_image',
                request({
                    model: 'fal-ai/flux-pro/kontext',
                    prompt: 'a red square',
                    num_images: numImages,
                }),
            );
            expect(res.statusCode, `num_images=${String(numImages)}`).to.equal(400);
        }
        for (const duration of [999, 0, '999']) {
            const res = await run(
                deps,
                'fal_video',
                request({
                    model: 'fal-ai/minimax/video-01',
                    prompt: 'waves',
                    duration,
                }),
            );
            expect(res.statusCode, `duration=${String(duration)}`).to.equal(400);
        }
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
        // Count/duration validation runs before price resolution.
        expect(deps.resolverCalls).to.have.length(0);
    });

    it('503 media_not_configured when the fal secret is unset or empty', async () => {
        for (const getProviderApiKey of [() => '', () => undefined]) {
            const deps = await makeDeps({ getProviderApiKey });
            const res = await run(deps, 'fal_image', request(imageBody));
            expect(res.statusCode).to.equal(503);
            expect(res.errorBody().error.code).to.equal('media_not_configured');
            expect(deps.upstreamCalls).to.have.length(0);
            await expectNoLedger(deps);
        }
    });

    it('402 allowance_exhausted before upstream when the reserve fails', async () => {
        const deps = await makeDeps();
        await seedSettledCompute(deps.repo, ALLOWANCE_MICRO_USD - 1000);
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(402);
        expect(res.errorBody().error.code).to.equal('allowance_exhausted');
        expect(deps.upstreamCalls).to.have.length(0);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(ALLOWANCE_MICRO_USD - 1000);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});

describe('providedMedia per-model pricing (ENC-1101)', () => {
    it('Provided branch rejects unpriced and cross-operation models with 400 before reserve or upstream', async () => {
        const cases: Array<{
            label: string;
            operationId: ProvidedMediaOperationId;
            model: string;
            falOptions: FalMockOptions;
        }> = [
            {
                label: 'unpriced image model to fal_image',
                operationId: 'fal_image',
                model: 'fal-ai/custom-model',
                falOptions: {},
            },
            {
                label: 'unpriced video model to fal_video',
                operationId: 'fal_video',
                model: 'fal-ai/custom-video-model',
                falOptions: { resultBody: DEFAULT_VIDEO_RESULT },
            },
            {
                label: 'video model to fal_image',
                operationId: 'fal_image',
                model: 'fal-ai/minimax/video-01',
                falOptions: {},
            },
            {
                label: 'image model to fal_video',
                operationId: 'fal_video',
                model: 'fal-ai/flux-pro/kontext',
                falOptions: { resultBody: DEFAULT_VIDEO_RESULT },
            },
        ];
        for (const testCase of cases) {
            const deps = await makeDeps({}, testCase.falOptions);
            const res = await run(
                deps,
                testCase.operationId,
                request({ model: testCase.model, prompt: 'a test prompt' }),
            );
            await expectInvalidRequestNoMeter(deps, res);
        }
    });

    it('BYOK branch still accepts a free-form unpriced model unmetered', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({
                model: 'fal-ai/custom-model',
                prompt: 'a red square',
                credentialId: 'cred-1',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal(
            'https://queue.fal.run/fal-ai/custom-model',
        );
        expect(deps.upstreamCalls[0].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('charges distinct per-model prices for two priced image models', async () => {
        const kontextDeps = await makeDeps();
        const kontext = await run(
            kontextDeps,
            'fal_image',
            request({ model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' }),
        );
        expect(kontext.statusCode).to.equal(200);
        expect(kontextDeps.resolverCalls).to.deep.equal([['fal-ai/flux-pro/kontext', 'image']]);
        const kontextSummary = await kontextDeps.repo.getSummary('alice', PERIOD_KEY);
        expect(kontextSummary?.settledComputeMicroUsd).to.equal(40_000);

        const recraftDeps = await makeDeps();
        const recraft = await run(
            recraftDeps,
            'fal_image',
            request({ model: 'fal-ai/recraft/v3', prompt: 'a red square' }),
        );
        expect(recraft.statusCode).to.equal(200);
        const recraftSummary = await recraftDeps.repo.getSummary('alice', PERIOD_KEY);
        expect(recraftSummary?.settledComputeMicroUsd).to.equal(61_000);
    });

    it('400 before reserve or upstream for unpriceable billing units', async () => {
        const cases: Array<{ operationId: ProvidedMediaOperationId; model: string; falOptions: FalMockOptions }> = [
            {
                operationId: 'fal_video',
                model: 'fal-ai/kling-video/v2.1/master/image-to-video',
                falOptions: { resultBody: DEFAULT_VIDEO_RESULT },
            },
            { operationId: 'fal_image', model: 'fal-ai/nano-banana-pro', falOptions: {} },
        ];
        for (const testCase of cases) {
            const deps = await makeDeps({}, testCase.falOptions);
            const res = await run(
                deps,
                testCase.operationId,
                request({ model: testCase.model, prompt: 'a test prompt' }),
            );
            await expectInvalidRequestNoMeter(deps, res);
        }
    });

    it('400 before reserve or upstream for a non-USD priced model', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/img-eur', prompt: 'a red square' }),
        );
        await expectInvalidRequestNoMeter(deps, res);
    });

    it('400 before reserve or upstream when no pricing blob exists (cold start)', async () => {
        const resolverCalls: Array<[string, FalPricingKind]> = [];
        const deps = await makeDeps({
            pricingResolver: fakePricingResolver(resolverCalls, null),
        });
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' }),
        );
        await expectInvalidRequestNoMeter(deps, res);
    });

    it('BYOK branch never consults the pricing resolver', async () => {
        const deps = await makeDeps({}, { resultBody: DEFAULT_VIDEO_RESULT });
        const res = await run(
            deps,
            'fal_video',
            request({
                model: 'bytedance/seedance-2.0',
                prompt: 'waves crashing',
                credentialId: 'cred-1',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.resolverCalls).to.have.length(0);
        await expectNoLedger(deps);
    });
});

describe('providedMedia Provided success', () => {
    it('fal_image submits, polls, fetches the result, and settles the image charge', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({
                model: 'fal-ai/flux-pro/kontext',
                prompt: 'a red square',
                aspect_ratio: '1:1',
                num_images: 1,
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal(DEFAULT_IMAGE_RESULT);
        expect(JSON.stringify(res.body)).to.not.contain(SERVER_KEY);

        expect(deps.upstreamCalls.map((c) => `${c.method} ${c.url}`)).to.deep.equal([
            'POST https://queue.fal.run/fal-ai/flux-pro/kontext',
            `GET ${STATUS_URL}`,
            `GET ${RESPONSE_URL}`,
        ]);
        const submit = deps.upstreamCalls[0];
        expect(submit.headers.Authorization).to.equal(`Key ${SERVER_KEY}`);
        // Envelope fields (model) stripped; generation params forwarded.
        expect(submit.body).to.deep.equal({
            prompt: 'a red square',
            aspect_ratio: '1:1',
            num_images: 1,
        });
        expect(deps.upstreamCalls[1].headers.Authorization).to.equal(`Key ${SERVER_KEY}`);
        // Every upstream fetch is redirect- and timeout-bounded.
        for (const call of deps.upstreamCalls) {
            expect(call.redirect).to.equal('error');
            expect(call.signal).to.be.an.instanceOf(AbortSignal);
        }

        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/flux-pro/kontext', 'image'),
        );
        expect(summary?.settledTokensMicroUsd).to.equal(0);
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('fal_video polls through IN_PROGRESS and settles the video charge', async () => {
        const deps = await makeDeps(
            {},
            {
                pollBodies: [{ status: 'IN_PROGRESS' }, { status: 'COMPLETED' }],
                resultBody: DEFAULT_VIDEO_RESULT,
            },
        );
        const res = await run(
            deps,
            'fal_video',
            request({
                provider: 'fal',
                model: 'fal-ai/minimax/video-01',
                prompt: 'waves crashing',
                duration: '5',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal(DEFAULT_VIDEO_RESULT);
        expect(deps.upstreamCalls.map((c) => c.method)).to.deep.equal([
            'POST',
            'GET',
            'GET',
            'GET',
        ]);
        expect(deps.upstreamCalls[0].body).to.deep.equal({
            prompt: 'waves crashing',
            duration: '5',
        });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/minimax/video-01', 'video'),
        );
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('fal_image charges unit cost x validated num_images and forwards the count', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({
                model: 'fal-ai/flux-pro/kontext',
                prompt: 'three red squares',
                num_images: 3,
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].body).to.deep.equal({
            prompt: 'three red squares',
            num_images: 3,
        });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            3 * pricedUnitCostMicroUsd('fal-ai/flux-pro/kontext', 'image'),
        );
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('fal_image charges a live-shaped images-billed entry at unit price x num_images (ENC-1101)', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({
                model: 'fal-ai/nano-banana-pro/edit',
                prompt: 'edit two photos',
                num_images: 2,
            }),
        );
        expect(res.statusCode).to.equal(200);
        // The charge resolves through the real pricing resolver.
        expect(deps.resolverCalls).to.deep.equal([['fal-ai/nano-banana-pro/edit', 'image']]);
        expect(deps.upstreamCalls[0].body).to.deep.equal({
            prompt: 'edit two photos',
            num_images: 2,
        });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            2 * pricedUnitCostMicroUsd('fal-ai/nano-banana-pro/edit', 'image'),
        );
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });

    it('fal_image without num_images charges a single unit', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/recraft/v3', prompt: 'a red square' }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].body).to.deep.equal({
            prompt: 'a red square',
            num_images: 1,
        });
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/recraft/v3', 'image'),
        );
    });
});

describe('providedMedia completion rules', () => {
    const imageBody = { model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' };

    it('cancels the live queue job when polling times out', async () => {
        const deps = await makeDeps(
            { maxPollAttempts: 2 },
            { pollBodies: [{ status: 'IN_PROGRESS' }] },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const deletes = deps.upstreamCalls.filter((c) => c.method === 'DELETE');
        expect(deletes).to.have.length(1);
        expect(deletes[0].url).to.equal(CANCEL_URL);
        expect(deletes[0].headers.Authorization).to.equal(`Key ${SERVER_KEY}`);
        expect(deletes[0].redirect).to.equal('error');
        expect(deletes[0].signal).to.be.an.instanceOf(AbortSignal);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('cancels the live queue job when a poll fetch throws', async () => {
        const deps = await makeDeps({}, { throwOn: 'poll' });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        const deletes = deps.upstreamCalls.filter((c) => c.method === 'DELETE');
        expect(deletes).to.have.length(1);
        expect(deletes[0].url).to.equal(CANCEL_URL);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('poll backoff scales from the base delay capped at 5s', async () => {
        const deps = await makeDeps(
            { pollDelayMs: 2_000 },
            {
                pollBodies: [
                    { status: 'IN_PROGRESS' },
                    { status: 'IN_PROGRESS' },
                    { status: 'IN_PROGRESS' },
                    { status: 'COMPLETED' },
                ],
            },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(200);
        expect(deps.sleepCalls).to.deep.equal([2_000, 4_000, 5_000]);
    });

    it('502 and no charge when the terminal status payload carries an error field', async () => {
        const deps = await makeDeps(
            {},
            { pollBodies: [{ status: 'COMPLETED', error: 'provider boom' }] },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(JSON.stringify(res.body)).to.not.contain('provider boom');
        // Error short-circuits before any result fetch.
        expect(deps.upstreamCalls.map((c) => c.method)).to.deep.equal(['POST', 'GET']);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when the result payload carries an error field', async () => {
        const deps = await makeDeps(
            {},
            {
                resultBody: {
                    error: 'provider boom',
                    images: [{ url: 'https://cdn.test/image.png' }],
                },
            },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when no payload carries media URLs', async () => {
        const deps = await makeDeps({}, { resultBody: { seed: 42 } });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('falls back to a media-bearing status payload when the result fetch fails', async () => {
        const statusPayload = {
            status: 'COMPLETED',
            images: [{ url: 'https://cdn.test/from-status.png' }],
        };
        const deps = await makeDeps(
            {},
            { pollBodies: [statusPayload], resultStatus: 500 },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal(statusPayload);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd).to.equal(
            pricedUnitCostMicroUsd('fal-ai/flux-pro/kontext', 'image'),
        );
        expect(summary?.reservedComputeMicroUsd).to.equal(0);
    });
});

describe('providedMedia Provided upstream failures', () => {
    const imageBody = { model: 'fal-ai/flux-pro/kontext', prompt: 'a red square' };

    it('502 upstream_error and no charge when submit returns an error status', async () => {
        const deps = await makeDeps(
            {},
            { submitStatus: 500, submitBody: { error: 'provider boom' } },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(JSON.stringify(res.body)).to.not.contain('provider boom');
        expect(JSON.stringify(res.body)).to.not.contain(SERVER_KEY);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when the submit fetch throws', async () => {
        const deps = await makeDeps({}, { throwOn: 'submit' });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when the queue reports a failed status', async () => {
        const deps = await makeDeps({}, { pollBodies: [{ status: 'FAILED' }] });
        const res = await run(
            deps,
            'fal_video',
            request({ model: 'fal-ai/minimax/video-01', prompt: 'waves crashing' }),
        );
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when the result fetch returns an error status', async () => {
        const deps = await makeDeps({}, { resultStatus: 500 });
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });

    it('502 and no charge when submit returns an untrusted status_url', async () => {
        const deps = await makeDeps(
            {},
            {
                submitBody: {
                    request_id: 'req-1',
                    status_url: 'https://evil.example/status',
                    response_url: RESPONSE_URL,
                },
            },
        );
        const res = await run(deps, 'fal_image', request(imageBody));
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(deps.upstreamCalls).to.have.length(1);
        const summary = await deps.repo.getSummary('alice', PERIOD_KEY);
        expect(summary?.settledComputeMicroUsd ?? 0).to.equal(0);
        expect(summary?.reservedComputeMicroUsd ?? 0).to.equal(0);
    });
});

describe('providedMedia BYOK branch', () => {
    it('fal_image forwards with the vault Key, stripped envelope, and no ledger', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({
                model: 'fal-ai/flux-pro/kontext',
                prompt: 'a blue circle',
                aspect_ratio: '16:9',
                credentialId: 'cred-1',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal(DEFAULT_IMAGE_RESULT);
        expect(JSON.stringify(res.body)).to.not.contain(VAULT_KEY);
        expect(deps.upstreamCalls[0].url).to.equal(
            'https://queue.fal.run/fal-ai/flux-pro/kontext',
        );
        expect(deps.upstreamCalls[0].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        // num_images is normalized to the validated count (default 1).
        expect(deps.upstreamCalls[0].body).to.deep.equal({
            prompt: 'a blue circle',
            aspect_ratio: '16:9',
            num_images: 1,
        });
        expect(deps.upstreamCalls[1].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('fal_video BYOK succeeds unmetered with an explicit fal provider', async () => {
        const deps = await makeDeps({}, { resultBody: DEFAULT_VIDEO_RESULT });
        const res = await run(
            deps,
            'fal_video',
            request({
                provider: 'fal',
                model: 'fal-ai/minimax/video-01',
                prompt: 'waves crashing',
                credentialId: 'cred-1',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(res.body).to.deep.equal(DEFAULT_VIDEO_RESULT);
        expect(deps.upstreamCalls[0].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('BYOK branch allows free-form models unmetered', async () => {
        const deps = await makeDeps({}, { resultBody: DEFAULT_VIDEO_RESULT });
        const res = await run(
            deps,
            'fal_video',
            request({
                model: 'bytedance/seedance-2.0',
                prompt: 'waves crashing',
                credentialId: 'cred-1',
            }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal(
            'https://queue.fal.run/bytedance/seedance-2.0',
        );
        expect(deps.upstreamCalls[0].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('BYOK branch does not need the server secret', async () => {
        const deps = await makeDeps({ getProviderApiKey: () => undefined });
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: 'a red square', credentialId: 'cred-1' }),
        );
        expect(res.statusCode).to.equal(200);
        expect(deps.upstreamCalls[0].headers.Authorization).to.equal(`Key ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('missing credential is 404 credential_not_found before upstream', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: 'a red square', credentialId: 'nope' }),
        );
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('provider mismatch is 404 (tavily credential on the media handler)', async () => {
        const deps = await makeDeps({}, {}, 'tavily');
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: 'a red square', credentialId: 'cred-1' }),
        );
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('non-string or empty credentialId is 400 invalid_request', async () => {
        const deps = await makeDeps();
        for (const credentialId of [42, '']) {
            const res = await run(
                deps,
                'fal_image',
                request({ model: 'fal-ai/test', prompt: 'a red square', credentialId }),
            );
            expect(res.statusCode, String(credentialId)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('malformed credentialId is 400 invalid_request with zero store calls (ENC-1020)', async () => {
        const deps = await makeDeps();
        const inner = deps.byokStore!;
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
        for (const credentialId of ['a/b', '..', '__x__']) {
            const res = await run(
                deps,
                'fal_image',
                request({ model: 'fal-ai/test', prompt: 'a red square', credentialId }),
            );
            expect(res.statusCode, credentialId).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(getCalls).to.equal(0);
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('upstream failure on the BYOK branch is the 502 envelope with no leak and no ledger', async () => {
        const deps = await makeDeps(
            {},
            { submitStatus: 401, submitBody: { error: `bad key ${VAULT_KEY}` } },
        );
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: 'a red square', credentialId: 'cred-1' }),
        );
        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(JSON.stringify(res.body)).to.not.contain(VAULT_KEY);
        await expectNoLedger(deps);
    });

    it('gate order: 401 before credential lookup', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request(
                { model: 'fal-ai/test', prompt: 'a red square', credentialId: 'nope' },
                { headers: {} },
            ),
        );
        expect(res.statusCode).to.equal(401);
        expect(deps.upstreamCalls).to.have.length(0);
    });

    it('gate order: 403 before credential lookup', async () => {
        const deps = await makeDeps({
            assertEntitled: async () => {
                throw new functions.https.HttpsError('permission-denied', 'Enclave subscription required.');
            },
        });
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: 'a red square', credentialId: 'nope' }),
        );
        expect(res.statusCode).to.equal(403);
        expect(deps.upstreamCalls).to.have.length(0);
    });

    it('bad params on the BYOK branch are 400 before credential load or upstream', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'fal_image',
            request({ model: 'fal-ai/test', prompt: '  ', credentialId: 'nope' }),
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });
});
