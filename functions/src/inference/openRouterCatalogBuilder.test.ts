import { expect } from 'chai';
import 'mocha';
import {
    buildMergedOpenRouterCatalog,
    CATALOG_BLOB_PATH,
    CATALOG_BUILD_LOCK_STALE_MS,
    CatalogBlobStore,
    CatalogMeta,
    CatalogMetaStore,
    createOpenRouterCatalogService,
    extractFreshnessFloorFromTemplate,
    isModelAllProvidersDown,
    MergedCatalogBlob,
    normalizeOpenRouterEndpoints,
    normalizeOpenRouterLiveModels,
    parseFreshnessFloorMinutes,
} from './openRouterCatalogBuilder';

const NOW = 1_700_000_000_000;

class InMemoryMetaStore implements CatalogMetaStore {
    meta: CatalogMeta | undefined;
    acquireCount = 0;
    commitCount = 0;
    releaseCount = 0;

    async read(): Promise<CatalogMeta | undefined> {
        return this.meta ? { ...this.meta } : undefined;
    }

    async tryAcquireBuildLock(nowMs: number, staleAfterMs: number): Promise<boolean> {
        this.acquireCount += 1;
        if (
            this.meta?.buildInProgress &&
            this.meta.buildStartedAt !== null &&
            nowMs - this.meta.buildStartedAt < staleAfterMs
        ) {
            return false;
        }
        this.meta = {
            builtAt: this.meta?.builtAt ?? 0,
            modelCount: this.meta?.modelCount ?? 0,
            blobPath: this.meta?.blobPath ?? CATALOG_BLOB_PATH,
            buildInProgress: true,
            buildStartedAt: nowMs,
        };
        return true;
    }

    async commitBuild(meta: { builtAt: number; modelCount: number; blobPath: string }): Promise<void> {
        this.commitCount += 1;
        this.meta = {
            ...meta,
            buildInProgress: false,
            buildStartedAt: null,
        };
    }

    async releaseBuildLock(): Promise<void> {
        this.releaseCount += 1;
        if (this.meta) {
            this.meta = { ...this.meta, buildInProgress: false, buildStartedAt: null };
        }
    }
}

class InMemoryBlobStore implements CatalogBlobStore {
    blobs = new Map<string, MergedCatalogBlob>();
    readCount = 0;
    writeCount = 0;

    async read(path: string): Promise<MergedCatalogBlob | undefined> {
        this.readCount += 1;
        const found = this.blobs.get(path);
        return found ? { ...found, models: [...found.models] } : undefined;
    }

    async write(path: string, blob: MergedCatalogBlob): Promise<number> {
        this.writeCount += 1;
        this.blobs.set(path, { ...blob, models: [...blob.models] });
        return JSON.stringify(blob).length;
    }
}

function modelsPayload() {
    return {
        data: [
            {
                id: 'nvidia/nemotron-3.5-super-vl:free',
                name: 'NVIDIA: Nemotron 3.5 Super VL (free)',
                context_length: 1000000,
                architecture: { modality: 'text+image->text' },
                pricing: { prompt: '0', completion: '0' },
                top_provider: { max_completion_tokens: 131072 },
            },
            {
                id: 'anthropic/claude-sonnet-4.5',
                name: 'Anthropic: Claude Sonnet 4.5',
                context_length: 1000000,
                architecture: { modality: 'text+image->text' },
                pricing: { prompt: '0.000003', completion: '0.000015' },
                top_provider: { max_completion_tokens: 64000 },
            },
        ],
    };
}

function endpointsPayload(status: number, providerName: string, tag: string) {
    return {
        data: {
            endpoints: [
                {
                    name: `${providerName} | model`,
                    provider_name: providerName,
                    tag,
                    quantization: 'fp8',
                    status,
                    context_length: 1000000,
                    max_completion_tokens: 64000,
                    pricing: {
                        prompt: '0.000003',
                        completion: '0.000015',
                        input_cache_read: '0.0000003',
                        discount: 0,
                    },
                    uptime_last_30m: status === 0 ? 100 : 12.5,
                },
            ],
        },
    };
}

describe('openRouterCatalogBuilder (ENC-1082)', () => {
    it('normalizes live models and endpoints with pricing and status', () => {
        const models = normalizeOpenRouterLiveModels(modelsPayload());
        expect(models).to.have.lengthOf(2);
        expect(models[0].maxOutputTokens).to.equal(131072);

        const endpoints = normalizeOpenRouterEndpoints(endpointsPayload(-2, 'Nvidia', 'nvidia'));
        expect(endpoints).to.deep.equal([
            {
                name: 'Nvidia | model',
                providerName: 'Nvidia',
                tag: 'nvidia',
                quantization: 'fp8',
                status: -2,
                contextLength: 1000000,
                maxCompletionTokens: 64000,
                pricing: {
                    promptUsdPerMillion: 3,
                    completionUsdPerMillion: 15,
                    cacheReadUsdPerMillion: 0.3,
                    discount: 0,
                },
                uptimeLast30m: 12.5,
            },
        ]);
        expect(isModelAllProvidersDown({ ...models[0], endpoints: endpoints! })).to.equal(true);
    });

    it('fans out endpoints in parallel batches and merges into one blob', async () => {
        const calls: string[] = [];
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            concurrency: 2,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                calls.push(u);
                if (u.endsWith('/models')) {
                    return new Response(JSON.stringify(modelsPayload()), { status: 200 });
                }
                if (u.includes('nemotron')) {
                    return new Response(JSON.stringify(endpointsPayload(-2, 'Nvidia', 'nvidia')), { status: 200 });
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Amazon Bedrock', 'amazon-bedrock')), { status: 200 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(calls).to.have.lengthOf(3);
        expect(result.stats.totalModels).to.equal(2);
        expect(result.stats.succeeded).to.equal(2);
        expect(result.stats.failed).to.equal(0);
        expect(result.stats.downModels).to.equal(1);
        expect(result.blob.models[0].endpoints[0].providerName).to.equal('Nvidia');
        expect(result.blob.models[1].endpoints[0].status).to.equal(0);
    });

    it('keeps colon literal in :free endpoint URLs and retries transient 429', async () => {
        let nemotronAttempts = 0;
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 2,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                if (u.endsWith('/models')) {
                    return new Response(JSON.stringify({ data: [modelsPayload().data[0]] }), { status: 200 });
                }
                expect(u).to.include('nvidia/nemotron-3.5-super-vl:free/endpoints');
                nemotronAttempts += 1;
                if (nemotronAttempts === 1) {
                    return new Response('slow down', { status: 429, headers: { 'Retry-After': '1' } });
                }
                return new Response(JSON.stringify(endpointsPayload(-2, 'Nvidia', 'nvidia')), { status: 200 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        expect(nemotronAttempts).to.equal(2);
    });

    it('treats partial fan-out failure as a failed build and returns stats', async () => {
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 1,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                if (u.endsWith('/models')) {
                    return new Response(JSON.stringify(modelsPayload()), { status: 200 });
                }
                if (u.includes('nemotron')) {
                    return new Response('boom', { status: 503 });
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Amazon Bedrock', 'amazon-bedrock')), { status: 200 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.stats?.succeeded).to.equal(1);
        expect(result.stats?.failed).to.equal(1);
    });

    it('parses and clamps freshness floor from Remote Config template', () => {
        expect(parseFreshnessFloorMinutes('5')).to.equal(15);
        expect(parseFreshnessFloorMinutes('20')).to.equal(20);
        expect(parseFreshnessFloorMinutes('90')).to.equal(30);
        expect(parseFreshnessFloorMinutes('nope')).to.equal(30);
        expect(
            extractFreshnessFloorFromTemplate({
                parameters: {
                    provided_catalog_freshness_floor_minutes: { defaultValue: { value: '25' } },
                },
            }),
        ).to.equal(25);
    });

    it('serves from memory keyed to builtAt, refuses rebuild inside floor, and rebuilds single-flight after floor', async () => {
        let now = NOW;
        let buildCalls = 0;
        const metaStore = new InMemoryMetaStore();
        const blobStore = new InMemoryBlobStore();
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => now,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                if (u.endsWith('/models')) {
                    buildCalls += 1;
                    return new Response(JSON.stringify(modelsPayload()), { status: 200 });
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Nvidia', 'nvidia')), { status: 200 });
            }) as typeof fetch,
        });

        // Cold boot triggers first build.
        const first = await service.getCatalog();
        expect(first.kind).to.equal('ok');
        if (first.kind !== 'ok') return;
        expect(first.rebuilt).to.equal(true);
        expect(buildCalls).to.equal(1);
        expect(blobStore.writeCount).to.equal(1);

        // Second call serves from memory without downloading the blob again.
        const second = await service.getCatalog();
        expect(second.kind).to.equal('ok');
        if (second.kind !== 'ok') return;
        expect(second.fromMemory).to.equal(true);
        expect(blobStore.readCount).to.equal(0);

        // Refresh inside freshness floor writes nothing and produces no rebuild.
        now += 10 * 60 * 1000;
        const insideFloor = await service.getCatalog({ refresh: true });
        expect(insideFloor.kind).to.equal('ok');
        if (insideFloor.kind !== 'ok') return;
        expect(insideFloor.rebuilt).to.equal(false);
        expect(buildCalls).to.equal(1);
        expect(blobStore.writeCount).to.equal(1);

        // Refresh past freshness floor triggers rebuild.
        now += 25 * 60 * 1000;
        const afterFloor = await service.getCatalog({ refresh: true });
        expect(afterFloor.kind).to.equal('ok');
        if (afterFloor.kind !== 'ok') return;
        expect(afterFloor.rebuilt).to.equal(true);
        expect(buildCalls).to.equal(2);
        expect(blobStore.writeCount).to.equal(2);
    });

    it('concurrent refreshers get the current cache while one build is in progress', async () => {
        let now = NOW;
        const metaStore = new InMemoryMetaStore();
        const blobStore = new InMemoryBlobStore();
        const existing: MergedCatalogBlob = {
            builtAt: NOW - 60 * 60 * 1000,
            modelCount: 1,
            models: [{ id: 'a/b', name: 'A B', endpoints: [] }],
        };
        await blobStore.write(CATALOG_BLOB_PATH, existing);
        metaStore.meta = {
            builtAt: existing.builtAt,
            modelCount: 1,
            blobPath: CATALOG_BLOB_PATH,
            buildInProgress: true,
            buildStartedAt: now - 5_000,
        };

        let fetchCalls = 0;
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => now,
            sleep: async () => undefined,
            upstreamFetch: (async () => {
                fetchCalls += 1;
                return new Response(JSON.stringify(modelsPayload()), { status: 200 });
            }) as typeof fetch,
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(res.builtAt).to.equal(existing.builtAt);
        expect(fetchCalls).to.equal(0);

        // Stale lock can be reclaimed.
        now += CATALOG_BUILD_LOCK_STALE_MS + 1;
        const reclaimed = await service.rebuildScheduled();
        expect(fetchCalls).to.be.greaterThan(0);
        expect(reclaimed.kind).to.equal('error'); // endpoint payload doesn't match, releases lock
        expect(metaStore.meta?.buildInProgress).to.equal(false);
    });

    it('failed rebuild preserves the previous blob and builtAt', async () => {
        let now = NOW;
        const metaStore = new InMemoryMetaStore();
        const blobStore = new InMemoryBlobStore();
        const existing: MergedCatalogBlob = {
            builtAt: NOW - 60 * 60 * 1000,
            modelCount: 1,
            models: [{ id: 'good/model', name: 'Good', endpoints: [] }],
        };
        await blobStore.write(CATALOG_BLOB_PATH, existing);
        metaStore.meta = {
            builtAt: existing.builtAt,
            modelCount: 1,
            blobPath: CATALOG_BLOB_PATH,
            buildInProgress: false,
            buildStartedAt: null,
        };

        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => now,
            sleep: async () => undefined,
            maxRetries: 0,
            upstreamFetch: (async (url: string | URL | Request) => {
                if (String(url).endsWith('/models')) {
                    return new Response(JSON.stringify(modelsPayload()), { status: 200 });
                }
                return new Response('err', { status: 502 });
            }) as typeof fetch,
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(res.builtAt).to.equal(existing.builtAt);
        expect(res.models[0].id).to.equal('good/model');
        expect(blobStore.writeCount).to.equal(1); // only the initial fixture write
        expect(metaStore.meta?.buildInProgress).to.equal(false);
    });
});
