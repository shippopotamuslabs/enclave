import { expect } from 'chai';
import 'mocha';
import {
    buildMergedFalPricing,
    createFalPricingResolver,
    createFalPricingService,
    FalPricingPopulationEntry,
    PRICING_BUILD_DEADLINE_MS,
    PricingBuildResult,
    unitPriceMicroUsdForEntry,
} from './falPricingBuilder';
import { FAL_PRICING_BATCH_SIZE, FalPricingUpstreamCause } from './falPricingFetch';
import {
    FalPricingBlob,
    PricingBlobReadResult,
    PricingBlobStore,
    PricingCommitResult,
    PricingLockAcquireResult,
    PricingMeta,
    PricingMetaStore,
    versionedPricingBlobPath,
} from './falPricingStore';

const NOW = 1_700_000_000_000;
const API_KEY = 'server-fal-key';

class FakeMetaStore implements PricingMetaStore {
    meta: PricingMeta | undefined;
    acquireCalls = 0;

    async read(): Promise<PricingMeta | undefined> {
        return this.meta ? { ...this.meta } : undefined;
    }

    async tryAcquireBuildLock({
        nowMs,
        staleAfterMs,
        minAgeMs,
        failureBackoffMs,
        expectedMissingBlobPath,
        token,
    }: {
        nowMs: number;
        staleAfterMs: number;
        minAgeMs?: number;
        failureBackoffMs?: number;
        expectedMissingBlobPath?: string;
        token?: string;
    }): Promise<PricingLockAcquireResult> {
        this.acquireCalls += 1;
        if (
            this.meta &&
            expectedMissingBlobPath &&
            this.meta.blobPath.length > 0 &&
            this.meta.blobPath !== expectedMissingBlobPath
        ) {
            return { kind: 'stale_meta', meta: { ...this.meta } };
        }
        if (this.meta && minAgeMs !== undefined && this.meta.builtAt > 0 && nowMs - this.meta.builtAt < minAgeMs) {
            return { kind: 'fresh', meta: { ...this.meta } };
        }
        if (
            this.meta &&
            failureBackoffMs !== undefined &&
            this.meta.lastFailedAt !== null &&
            nowMs - this.meta.lastFailedAt < failureBackoffMs
        ) {
            return { kind: 'backoff', meta: { ...this.meta } };
        }
        if (
            this.meta?.buildInProgress &&
            this.meta.buildStartedAt !== null &&
            nowMs - this.meta.buildStartedAt < staleAfterMs
        ) {
            return { kind: 'locked', meta: { ...this.meta } };
        }
        const ownerToken = token ?? `tok-${this.acquireCalls}`;
        this.meta = {
            builtAt: this.meta?.builtAt ?? 0,
            modelCount: this.meta?.modelCount ?? 0,
            blobPath: this.meta?.blobPath ?? '',
            buildInProgress: true,
            buildStartedAt: nowMs,
            buildToken: ownerToken,
            lastFailedAt: this.meta?.lastFailedAt ?? null,
        };
        return { kind: 'acquired', token: ownerToken };
    }

    async commitBuild(params: {
        token: string;
        builtAt: number;
        modelCount: number;
        blobPath: string;
    }): Promise<PricingCommitResult> {
        if (!this.meta || !this.meta.buildInProgress || this.meta.buildToken !== params.token) {
            return { committed: false };
        }
        const previousBlobPath = this.meta.blobPath.length > 0 ? this.meta.blobPath : null;
        this.meta = {
            builtAt: params.builtAt,
            modelCount: params.modelCount,
            blobPath: params.blobPath,
            buildInProgress: false,
            buildStartedAt: null,
            buildToken: null,
            lastFailedAt: null,
        };
        return { committed: true, previousBlobPath };
    }

    async releaseBuildLock(token: string, failedAtMs?: number): Promise<boolean> {
        if (!this.meta || !this.meta.buildInProgress || this.meta.buildToken !== token) {
            return false;
        }
        this.meta = {
            ...this.meta,
            buildInProgress: false,
            buildStartedAt: null,
            buildToken: null,
            ...(failedAtMs !== undefined ? { lastFailedAt: failedAtMs } : {}),
        };
        return true;
    }
}

class FakeBlobStore implements PricingBlobStore {
    blobs = new Map<string, FalPricingBlob>();
    readCount = 0;
    writeCount = 0;
    deletedPaths: string[] = [];
    deleteShouldThrow = false;

    async read(path: string): Promise<PricingBlobReadResult> {
        this.readCount += 1;
        const found = this.blobs.get(path);
        if (!found) return { kind: 'missing' };
        return { kind: 'ok', blob: { ...found, entries: { ...found.entries } } };
    }

    async write(path: string, blob: FalPricingBlob): Promise<number> {
        this.writeCount += 1;
        this.blobs.set(path, { ...blob, entries: { ...blob.entries } });
        return JSON.stringify(blob).length;
    }

    async delete(path: string): Promise<void> {
        this.deletedPaths.push(path);
        if (this.deleteShouldThrow) {
            throw new Error('storage delete failed');
        }
        this.blobs.delete(path);
    }
}

function okBuild(builtAt: number, entries: FalPricingBlob['entries']): PricingBuildResult {
    const priced = Object.keys(entries).length;
    return {
        kind: 'ok',
        blob: { builtAt, modelCount: priced, entries },
        stats: {
            totalPopulation: priced,
            priced,
            skippedUnpriced: 0,
            failedBatches: 0,
            durationMs: 10,
            builtAt,
        },
    };
}

const IMG_ENTRY = { kind: 'image' as const, unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'USD' };
const VID_ENTRY = { kind: 'video' as const, unitPriceMicroUsd: 1_200_000, billingUnit: 'video', currency: 'USD' };

describe('fal pricing charging rule (ENC-1101)', () => {
    it('applies the charging rule: kind, currency, and mappable unit must all match', () => {
        expect(unitPriceMicroUsdForEntry(IMG_ENTRY, 'image')).to.equal(40_000);
        expect(unitPriceMicroUsdForEntry(IMG_ENTRY, 'video')).to.equal(undefined);
        expect(unitPriceMicroUsdForEntry(VID_ENTRY, 'video')).to.equal(1_200_000);
        expect(unitPriceMicroUsdForEntry(undefined, 'image')).to.equal(undefined);
        expect(
            unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'video_second' }, 'video'),
        ).to.equal(undefined);
        expect(
            unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'megapixel' }, 'image'),
        ).to.equal(undefined);
        expect(
            unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'gpu_second' }, 'image'),
        ).to.equal(undefined);
        expect(
            unitPriceMicroUsdForEntry({ ...IMG_ENTRY, currency: 'EUR' }, 'image'),
        ).to.equal(undefined);
        expect(
            unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'video' }, 'image'),
        ).to.equal(undefined);
    });

    it('accepts the live Fal per-image and per-video billing units (ENC-1101)', () => {
        // Live spellings from the 2026-12-25 pricing build; the
        // legacy singular spellings stay accepted alongside them.
        expect(unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'images' }, 'image')).to.equal(40_000);
        expect(unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'units' }, 'image')).to.equal(40_000);
        expect(unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'Images' }, 'image')).to.equal(40_000);
        expect(unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'videos' }, 'video')).to.equal(1_200_000);
        expect(unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'units' }, 'video')).to.equal(1_200_000);
        expect(unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'VIDEOS' }, 'video')).to.equal(1_200_000);
    });

    it('rejects unmappable live billing units and cross-kind units fail-closed (ENC-1101)', () => {
        // `generations` is deliberately unmapped (per-generation vs
        // per-image ambiguity); credits/seconds/megapixels cannot be
        // priced from the request. Neither kind accepts them.
        for (const billingUnit of ['generations', 'credits', 'seconds', 'megapixels']) {
            expect(
                unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit }, 'image'),
                `image/${billingUnit}`,
            ).to.equal(undefined);
            expect(
                unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit }, 'video'),
                `video/${billingUnit}`,
            ).to.equal(undefined);
        }
        // Cross-kind stays rejected: entry kind mismatch, and the
        // other kind's per-output spelling even on a matching kind.
        expect(unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'images' }, 'video')).to.equal(undefined);
        expect(unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'videos' }, 'image')).to.equal(undefined);
        expect(unitPriceMicroUsdForEntry({ ...VID_ENTRY, billingUnit: 'images' }, 'video')).to.equal(undefined);
        expect(unitPriceMicroUsdForEntry({ ...IMG_ENTRY, billingUnit: 'videos' }, 'image')).to.equal(undefined);
    });
});

describe('buildMergedFalPricing (ENC-1101)', () => {
    it('fans out in batches of at most 50 endpoint IDs and merges with population kinds', async () => {
        const population: FalPricingPopulationEntry[] = Array.from({ length: 120 }, (_, i) => ({
            endpointId: `vendor/model-${i}`,
            kind: i % 2 === 0 ? 'image' : 'video',
        }));
        const batchSizes: number[] = [];
        const authHeaders: Array<Record<string, string>> = [];
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({ kind: 'ok', population }),
            upstreamFetch: (async (url: string | URL | Request, init?: RequestInit) => {
                const params = new URL(String(url)).searchParams.getAll('endpoint_id');
                batchSizes.push(params.length);
                authHeaders.push((init?.headers ?? {}) as Record<string, string>);
                return new Response(
                    JSON.stringify({
                        pricing: params.map((id, i) => ({
                            endpoint_id: id,
                            unit_price: i % 2 === 0 ? 0.04 : 1.2,
                            unit: i % 2 === 0 ? 'image' : 'video',
                            currency: 'USD',
                        })),
                    }),
                    { status: 200 },
                );
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(batchSizes.every((n) => n <= FAL_PRICING_BATCH_SIZE)).to.equal(true);
        expect([...batchSizes].sort((a, b) => a - b)).to.deep.equal([20, 50, 50]);
        expect(authHeaders.every((h) => h.Authorization === `Key ${API_KEY}`)).to.equal(true);
        expect(result.stats.totalPopulation).to.equal(120);
        expect(result.stats.priced).to.equal(120);
        expect(result.blob.entries['vendor/model-0']).to.deep.equal({
            kind: 'image',
            unitPriceMicroUsd: 40_000,
            billingUnit: 'image',
            currency: 'USD',
        });
        expect(result.blob.entries['vendor/model-1'].kind).to.equal('video');
    });

    it('leaves endpoints absent from the response unpriced without failing the build', async () => {
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [
                    { endpointId: 'fal-ai/priced', kind: 'image' },
                    { endpointId: 'fal-ai/unpriced', kind: 'image' },
                ],
            }),
            upstreamFetch: (async () =>
                new Response(
                    JSON.stringify({
                        pricing: [{ endpoint_id: 'fal-ai/priced', unit_price: 0.04, unit: 'image', currency: 'USD' }],
                    }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.stats.priced).to.equal(1);
        expect(result.stats.skippedUnpriced).to.equal(1);
        expect(result.blob.entries).to.not.have.property('fal-ai/unpriced');
    });

    it('fails the whole build when a batch keeps failing after retries', async () => {
        let attempts = 0;
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 1,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [{ endpointId: 'fal-ai/img-a', kind: 'image' }],
            }),
            upstreamFetch: (async () => {
                attempts += 1;
                return new Response('boom', { status: 503 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('partial_fanout_failure');
        expect(result.stats?.failedBatches).to.equal(1);
        expect(attempts).to.equal(2);
    });

    it('fails closed without any pricing call when the server key is unset', async () => {
        let calls = 0;
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            getApiKey: () => undefined,
            listPopulation: async () => ({
                kind: 'ok',
                population: [{ endpointId: 'fal-ai/img-a', kind: 'image' }],
            }),
            upstreamFetch: (async () => {
                calls += 1;
                return new Response('{}', { status: 200 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('pricing_not_configured');
        expect(calls).to.equal(0);
    });

    it('propagates population fetch failures as build errors', async () => {
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'error',
                status: 502,
                message: 'Upstream provider error.',
                reason: 'catalog_missing_schema',
            }),
            upstreamFetch: (async () => new Response('{}', { status: 200 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('catalog_missing_schema');
    });

    it('fails with empty_pricing when the population is empty', async () => {
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({ kind: 'ok', population: [] }),
            upstreamFetch: (async () => new Response('{}', { status: 200 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(502);
        expect(result.reason).to.equal('empty_pricing');
        expect(result.stats?.totalPopulation).to.equal(0);
        expect(result.stats?.priced).to.equal(0);
    });

    it('fails with partial_fanout_failure and the payload cause when a 200 batch yields no priced entries', async () => {
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [
                    { endpointId: 'fal-ai/img-a', kind: 'image' },
                    { endpointId: 'fal-ai/img-b', kind: 'image' },
                ],
            }),
            upstreamFetch: (async () =>
                // Rows present, but none carry price fields the
                // parser understands: the batch fails with the
                // payload snippet as its cause.
                new Response(
                    JSON.stringify({
                        pricing: [
                            { endpoint_id: 'fal-ai/img-a', unit: 'image', currency: 'USD' },
                            { endpoint_id: 'fal-ai/img-b', unit: 'image', currency: 'USD' },
                        ],
                    }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(502);
        expect(result.reason).to.equal('partial_fanout_failure');
        expect(result.stats?.priced).to.equal(0);
        expect(result.stats?.skippedUnpriced).to.equal(2);
        expect(result.stats?.failedBatches).to.equal(1);
        const cause = result.cause as FalPricingUpstreamCause;
        expect(cause.status).to.equal(200);
        expect(cause.body).to.be.a('string').and.include('fal-ai/img-a');
        expect(cause.endpointIdCount).to.equal(2);
    });

    it('builds ok when one batch returns no rows and another prices normally', async () => {
        const population: FalPricingPopulationEntry[] = Array.from({ length: 51 }, (_, i) => ({
            endpointId: `vendor/model-${i}`,
            kind: 'image',
        }));
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({ kind: 'ok', population }),
            upstreamFetch: (async (url: string | URL | Request) => {
                const params = new URL(String(url)).searchParams.getAll('endpoint_id');
                if (params.includes('vendor/model-50')) {
                    return new Response(
                        JSON.stringify({
                            pricing: [
                                { endpoint_id: 'vendor/model-50', unit_price: 0.04, unit: 'image', currency: 'USD' },
                            ],
                        }),
                        { status: 200 },
                    );
                }
                // Fal omitted every endpoint in this batch: the
                // batch stays ok and its models remain unpriced.
                return new Response(JSON.stringify({ pricing: [] }), { status: 200 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.stats.totalPopulation).to.equal(51);
        expect(result.stats.priced).to.equal(1);
        expect(result.stats.skippedUnpriced).to.equal(50);
        expect(result.stats.failedBatches).to.equal(0);
        expect(result.blob.entries['vendor/model-50'].unitPriceMicroUsd).to.equal(40_000);
    });

    it('still runs batches and prices with NaN concurrency', async () => {
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            concurrency: NaN,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [
                    { endpointId: 'fal-ai/img-a', kind: 'image' },
                    { endpointId: 'fal-ai/vid-a', kind: 'video' },
                ],
            }),
            upstreamFetch: (async () =>
                new Response(
                    JSON.stringify({
                        pricing: [
                            { endpoint_id: 'fal-ai/img-a', unit_price: 0.04, unit: 'image', currency: 'USD' },
                            { endpoint_id: 'fal-ai/vid-a', unit_price: 1.2, unit: 'video', currency: 'USD' },
                        ],
                    }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.stats.priced).to.equal(2);
        expect(result.blob.entries['fal-ai/img-a'].unitPriceMicroUsd).to.equal(40_000);
    });

    it('negative maxRetries follows the fetch-layer default attempt count', async () => {
        let calls = 0;
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: -3,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [{ endpointId: 'fal-ai/img-a', kind: 'image' }],
            }),
            upstreamFetch: (async () => {
                calls += 1;
                return new Response('boom', { status: 503 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('partial_fanout_failure');
        // Fetch layer default: 1 initial attempt + 4 retries.
        expect(calls).to.equal(5);
    });

    it('large maxRetries follows the fetch-layer capped attempt count', async () => {
        let calls = 0;
        const result = await buildMergedFalPricing({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 999,
            getApiKey: () => API_KEY,
            listPopulation: async () => ({
                kind: 'ok',
                population: [{ endpointId: 'fal-ai/img-a', kind: 'image' }],
            }),
            upstreamFetch: (async () => {
                calls += 1;
                return new Response('boom', { status: 503 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('partial_fanout_failure');
        // Fetch layer cap: 1 initial attempt + 5 retries.
        expect(calls).to.equal(6);
    });

    it('bounds cumulative retry sleeps by the build deadline across sequential batches (ENC-1101)', async () => {
        // 200 endpoints = 4 batches of 50. Every batch always
        // answers 429 Retry-After: 60. Without a deadline the
        // fake clock would advance 4 batches worth of max-retry
        // sleeps (well past the 480s budget); the deadline must
        // stop the build as partial_fanout_failure first.
        const population: FalPricingPopulationEntry[] = Array.from({ length: 200 }, (_, i) => ({
            endpointId: `vendor/model-${i}`,
            kind: 'image',
        }));
        let fakeNow = NOW;
        const sleeps: number[] = [];
        const result = await buildMergedFalPricing({
            nowMs: () => fakeNow,
            sleep: async (ms: number) => {
                sleeps.push(ms);
                fakeNow += ms;
            },
            getApiKey: () => API_KEY,
            listPopulation: async () => ({ kind: 'ok', population }),
            upstreamFetch: (async () =>
                new Response('slow down', { status: 429, headers: { 'Retry-After': '60' } })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('partial_fanout_failure');
        expect(result.stats?.failedBatches).to.be.at.least(1);
        // Elapsed fake time stays inside the deadline budget:
        // every sleep that ran fit before the deadline, and
        // the stop happened without sleeping past it.
        expect(fakeNow - NOW).to.be.at.most(PRICING_BUILD_DEADLINE_MS);
        expect(sleeps.every((ms) => ms === 60_000)).to.equal(true);
        expect(sleeps.reduce((sum, ms) => sum + ms, 0)).to.equal(fakeNow - NOW);
    });
});

async function seedService(opts: {
    builtAt: number;
    nowMs: number;
    buildPricing: () => Promise<PricingBuildResult>;
    entries?: FalPricingBlob['entries'];
    lockActive?: boolean;
    onBuildCommitted?: (info: { stats: unknown; blobBytes: number; blobPath: string }) => void;
}): Promise<{ service: ReturnType<typeof createFalPricingService>; metaStore: FakeMetaStore; blobStore: FakeBlobStore }> {
    const metaStore = new FakeMetaStore();
    const blobStore = new FakeBlobStore();
    if (opts.builtAt > 0) {
        const entries = opts.entries ?? { 'fal-ai/img-a': IMG_ENTRY };
        const path = versionedPricingBlobPath(opts.builtAt, 'old');
        await blobStore.write(path, { builtAt: opts.builtAt, modelCount: Object.keys(entries).length, entries });
        metaStore.meta = {
            builtAt: opts.builtAt,
            modelCount: Object.keys(entries).length,
            blobPath: path,
            buildInProgress: opts.lockActive === true,
            buildStartedAt: opts.lockActive === true ? opts.nowMs - 5_000 : null,
            buildToken: opts.lockActive === true ? 'active-owner' : null,
            lastFailedAt: null,
        };
    }
    const service = createFalPricingService({
        metaStore,
        blobStore,
        readFreshnessFloorMs: async () => 30 * 60 * 1000,
        nowMs: () => opts.nowMs,
        buildPricing: opts.buildPricing,
        onBuildCommitted: opts.onBuildCommitted,
    });
    return { service, metaStore, blobStore };
}

describe('falPricingService (ENC-1101)', () => {
    it('builds on cold boot and serves subsequent reads from memory', async () => {
        let builds = 0;
        const { service, blobStore } = await seedService({
            builtAt: 0,
            nowMs: NOW,
            buildPricing: async () => {
                builds += 1;
                return okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY });
            },
        });
        const first = await service.getPricing();
        const second = await service.getPricing();
        expect(first.kind).to.equal('ok');
        expect(second.kind).to.equal('ok');
        if (first.kind !== 'ok' || second.kind !== 'ok') return;
        expect(first.rebuilt).to.equal(true);
        expect(second.fromMemory).to.equal(true);
        expect(builds).to.equal(1);
        expect(blobStore.readCount).to.equal(0);
    });

    it('two refreshes inside the freshness floor produce zero additional builds', async () => {
        let builds = 0;
        const { service, blobStore } = await seedService({
            builtAt: NOW,
            nowMs: NOW + 10 * 60 * 1000,
            buildPricing: async () => {
                builds += 1;
                return okBuild(NOW + 10 * 60 * 1000, { 'fal-ai/img-a': IMG_ENTRY });
            },
        });
        const writesBefore = blobStore.writeCount;
        const first = await service.getPricing({ refresh: true });
        const second = await service.getPricing({ refresh: true });
        expect(first.kind).to.equal('ok');
        expect(second.kind).to.equal('ok');
        if (first.kind !== 'ok' || second.kind !== 'ok') return;
        expect(first.rebuilt).to.equal(false);
        expect(second.rebuilt).to.equal(false);
        expect(builds).to.equal(0);
        expect(blobStore.writeCount).to.equal(writesBefore);
    });

    it('refresh outside the freshness floor rebuilds exactly once', async () => {
        let builds = 0;
        const { service } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            buildPricing: async () => {
                builds += 1;
                return okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY });
            },
        });
        const res = await service.getPricing({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(true);
        expect(builds).to.equal(1);
    });

    it('refresh outside the floor single-flights while another build holds the lock', async () => {
        let builds = 0;
        const { service, metaStore } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            lockActive: true,
            buildPricing: async () => {
                builds += 1;
                return okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY });
            },
        });
        const res = await service.getPricing({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(builds).to.equal(0);
        expect(metaStore.acquireCalls).to.equal(0);
    });

    it('returns 409 from rebuildScheduled when another build holds the lock', async () => {
        const { service } = await seedService({
            builtAt: NOW,
            nowMs: NOW,
            lockActive: true,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
        });
        const res = await service.rebuildScheduled();
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.status).to.equal(409);
        expect(res.reason).to.equal('build_in_progress');
    });

    it('keeps the previous blob untouched when the build fails', async () => {
        const { service, metaStore, blobStore } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            buildPricing: async () => ({
                kind: 'error',
                status: 503,
                message: 'Upstream provider error.',
                reason: 'partial_fanout_failure',
            }),
        });
        const pathBefore = metaStore.meta?.blobPath;
        const res = await service.getPricing({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(res.pricing.entries['fal-ai/img-a']).to.deep.equal(IMG_ENTRY);
        expect(metaStore.meta?.blobPath).to.equal(pathBefore);
        expect(metaStore.meta?.buildInProgress).to.equal(false);
        expect(blobStore.blobs.has(pathBefore!)).to.equal(true);
    });

    it('does not trigger a build when allowBuild is false and cache is missing', async () => {
        let builds = 0;
        const { service } = await seedService({
            builtAt: 0,
            nowMs: NOW,
            buildPricing: async () => {
                builds += 1;
                return okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY });
            },
        });
        const res = await service.getPricing({ refresh: false, allowBuild: false });
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.reason).to.equal('cache_unavailable');
        expect(builds).to.equal(0);
    });

    it('keeps the previous blob untouched when the build fails with empty_pricing', async () => {
        const { service, metaStore, blobStore } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            buildPricing: async () => ({
                kind: 'error',
                status: 502,
                message: 'Upstream provider error.',
                reason: 'empty_pricing',
                stats: {
                    totalPopulation: 0,
                    priced: 0,
                    skippedUnpriced: 0,
                    failedBatches: 0,
                    durationMs: 1,
                    builtAt: NOW,
                },
            }),
        });
        const pathBefore = metaStore.meta?.blobPath;
        const res = await service.getPricing({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(res.pricing.entries['fal-ai/img-a']).to.deep.equal(IMG_ENTRY);
        expect(metaStore.meta?.blobPath).to.equal(pathBefore);
        expect(blobStore.blobs.has(pathBefore!)).to.equal(true);
    });

    it('served blobs are copies: mutating a returned blob does not corrupt later reads', async () => {
        const { service } = await seedService({
            builtAt: NOW,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
        });
        const first = await service.getPricing();
        expect(first.kind).to.equal('ok');
        if (first.kind !== 'ok') return;
        delete first.pricing.entries['fal-ai/img-a'];
        first.pricing.entries['fal-ai/bogus'] = IMG_ENTRY;
        const second = await service.getPricing();
        expect(second.kind).to.equal('ok');
        if (second.kind !== 'ok') return;
        expect(second.pricing.entries).to.deep.equal({ 'fal-ai/img-a': IMG_ENTRY });
    });

    it('rebuilt blobs are copies: mutating the rebuilt result does not corrupt memory reads', async () => {
        const { service } = await seedService({
            builtAt: 0,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
        });
        const first = await service.getPricing();
        expect(first.kind).to.equal('ok');
        if (first.kind !== 'ok') return;
        expect(first.rebuilt).to.equal(true);
        delete first.pricing.entries['fal-ai/img-a'];
        const second = await service.getPricing();
        expect(second.kind).to.equal('ok');
        if (second.kind !== 'ok') return;
        expect(second.pricing.entries).to.deep.equal({ 'fal-ai/img-a': IMG_ENTRY });
    });

    it('post-commit previous-blob delete failure never reclassifies a committed build', async () => {
        const { service, metaStore, blobStore } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
        });
        const pathBefore = metaStore.meta?.blobPath;
        blobStore.deleteShouldThrow = true;
        const res = await service.rebuildScheduled();
        expect(res.kind).to.equal('ok');
        expect(metaStore.meta?.blobPath).to.not.equal(pathBefore);
        expect(metaStore.meta?.buildInProgress).to.equal(false);
        expect(blobStore.blobs.has(metaStore.meta!.blobPath)).to.equal(true);
    });

    it('post-commit callback failure never reclassifies a committed build', async () => {
        const { service, metaStore } = await seedService({
            builtAt: NOW - 60 * 60 * 1000,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
            onBuildCommitted: () => {
                throw new Error('logger exploded');
            },
        });
        const pathBefore = metaStore.meta?.blobPath;
        const res = await service.rebuildScheduled();
        expect(res.kind).to.equal('ok');
        expect(metaStore.meta?.blobPath).to.not.equal(pathBefore);
        expect(metaStore.meta?.buildInProgress).to.equal(false);
    });
});

describe('createFalPricingResolver (ENC-1101)', () => {
    it('resolves distinct per-model unit prices from the cached blob', async () => {
        const { service } = await seedService({
            builtAt: NOW,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, {}),
            entries: {
                'fal-ai/img-a': IMG_ENTRY,
                'fal-ai/img-b': { ...IMG_ENTRY, unitPriceMicroUsd: 70_000 },
                'fal-ai/vid-a': VID_ENTRY,
                'fal-ai/vid-per-second': { kind: 'video', unitPriceMicroUsd: 900_000, billingUnit: 'video_second', currency: 'USD' },
                'fal-ai/img-eur': { kind: 'image', unitPriceMicroUsd: 40_000, billingUnit: 'image', currency: 'EUR' },
            },
        });
        const resolver = createFalPricingResolver(service);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/img-a', 'image')).to.equal(40_000);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/img-b', 'image')).to.equal(70_000);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/vid-a', 'video')).to.equal(1_200_000);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/vid-a', 'image')).to.equal(undefined);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/absent', 'image')).to.equal(undefined);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/vid-per-second', 'video')).to.equal(undefined);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/img-eur', 'image')).to.equal(undefined);
    });

    it('returns undefined on cold start with no blob at all', async () => {
        const { service } = await seedService({
            builtAt: 0,
            nowMs: NOW,
            buildPricing: async () => okBuild(NOW, { 'fal-ai/img-a': IMG_ENTRY }),
        });
        const resolver = createFalPricingResolver(service);
        expect(await resolver.resolveUnitPriceMicroUsd('fal-ai/img-a', 'image')).to.equal(undefined);
    });
});
