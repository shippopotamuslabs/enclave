import { expect } from 'chai';
import 'mocha';
import {
    buildMergedOpenRouterCatalog,
    CatalogBuildResult,
    createOpenRouterCatalogService,
    encodeModelPath,
    isModelAllProvidersDown,
    MergedCatalogBlob,
    modelRequiresDataCollection,
    OpenRouterModelEndpoint,
    normalizeOpenRouterEndpoints,
    normalizeOpenRouterLiveModels,
} from './openRouterCatalogBuilder';
import { OPENROUTER_RANKINGS_DAILY_URL } from './openRouterRankings';
import {
    CATALOG_BUILD_LOCK_STALE_MS,
    CatalogBlobReadResult,
    CatalogBlobStore,
    CatalogMeta,
    CatalogMetaStore,
    CommitBuildResult,
    LockAcquireResult,
    versionedCatalogBlobPath,
} from './openRouterCatalogStore';

const NOW = 1_700_000_000_000;

class FakeMetaStore implements CatalogMetaStore {
    meta: CatalogMeta | undefined;
    acquireCalls = 0;
    lastMinAgeMs: number | undefined;
    commitShouldFail = false;

    async read(): Promise<CatalogMeta | undefined> {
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
    }): Promise<LockAcquireResult> {
        this.acquireCalls += 1;
        this.lastMinAgeMs = minAgeMs;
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
    }): Promise<CommitBuildResult> {
        if (this.commitShouldFail) {
            throw new Error('firestore commit failed');
        }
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

class FakeBlobStore implements CatalogBlobStore {
    blobs = new Map<string, MergedCatalogBlob>();
    corruptPaths = new Map<string, { reason: string; cause?: unknown }>();
    readCount = 0;
    writeCount = 0;
    deletedPaths: string[] = [];

    async read(path: string): Promise<CatalogBlobReadResult> {
        this.readCount += 1;
        const corrupt = this.corruptPaths.get(path);
        if (corrupt) return { kind: 'corrupt', ...corrupt };
        const found = this.blobs.get(path);
        if (!found) return { kind: 'missing' };
        return { kind: 'ok', blob: { ...found, models: [...found.models] } };
    }

    async write(path: string, blob: MergedCatalogBlob): Promise<number> {
        this.writeCount += 1;
        this.blobs.set(path, { ...blob, models: [...blob.models] });
        return JSON.stringify(blob).length;
    }

    async delete(path: string): Promise<void> {
        this.deletedPaths.push(path);
        this.blobs.delete(path);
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

function endpointsPayload(status: number | undefined, providerName: string, tag: string) {
    return {
        data: {
            endpoints: [
                {
                    name: `${providerName} | model`,
                    provider_name: providerName,
                    tag,
                    quantization: 'fp8',
                    ...(status !== undefined ? { status } : {}),
                    context_length: 1000000,
                    max_completion_tokens: 64000,
                    pricing: {
                        prompt: '0.000003',
                        completion: '0.000015',
                        input_cache_read: '0.0000003',
                        discount: 0,
                    },
                    uptime_last_30m: status === 0 ? 100 : 12.5,
                    uptime_last_1d: 96.5,
                },
            ],
        },
    };
}

function okBuild(builtAt: number, modelId = 'a/b'): CatalogBuildResult {
    return {
        kind: 'ok',
        blob: {
            builtAt,
            modelCount: 1,
            models: [{ id: modelId, name: modelId, endpoints: [] }],
        },
        stats: {
            totalModels: 1,
            succeeded: 1,
            notFound: 0,
            failed: 0,
            totalEndpoints: 0,
            downModels: 0,
            durationMs: 10,
            builtAt,
        },
    };
}

describe('openRouterCatalogBuilder (ENC-1082)', () => {
    it('normalizes live models carrying maxOutputTokens', () => {
        const models = normalizeOpenRouterLiveModels(modelsPayload());
        expect(models).to.have.lengthOf(2);
        expect(models[0].maxOutputTokens).to.equal(131072);
    });

    it('normalizes endpoints with pricing, status, and uptime', () => {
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
                uptimeLast1d: 96.5,
            },
        ]);
    });

    it('omits status when upstream omits it rather than defaulting to online', () => {
        const endpoints = normalizeOpenRouterEndpoints(endpointsPayload(undefined, 'Nvidia', 'nvidia'));
        expect(endpoints?.[0]).to.not.have.property('status');
        expect(isModelAllProvidersDown({ id: 'x', name: 'x', endpoints: endpoints! })).to.equal(false);
    });

    it('reports all providers down only when every endpoint has a negative status', () => {
        const down = normalizeOpenRouterEndpoints(endpointsPayload(-2, 'Nvidia', 'nvidia'))!;
        const mixed = [...down, ...normalizeOpenRouterEndpoints(endpointsPayload(0, 'Bedrock', 'bedrock'))!];
        expect(isModelAllProvidersDown({ id: 'x', name: 'x', endpoints: down })).to.equal(true);
        expect(isModelAllProvidersDown({ id: 'x', name: 'x', endpoints: mixed })).to.equal(false);
    });

    // ENC-1306: synthetic fixtures only — classification reads endpoint
    // pricing, never model ids or names.
    const pricedEndpoint = (
        promptUsdPerMillion: number | undefined,
        completionUsdPerMillion: number | undefined,
    ): OpenRouterModelEndpoint => ({
        name: 'Synthetic | synthetic/model',
        providerName: 'Synthetic',
        tag: 'synthetic',
        pricing: {
            ...(promptUsdPerMillion !== undefined ? { promptUsdPerMillion } : {}),
            ...(completionUsdPerMillion !== undefined ? { completionUsdPerMillion } : {}),
        },
    });

    it('flags a model when every endpoint is zero-priced (ENC-1306)', () => {
        expect(modelRequiresDataCollection([pricedEndpoint(0, 0)])).to.equal(true);
        expect(
            modelRequiresDataCollection([pricedEndpoint(0, 0), pricedEndpoint(0, 0)]),
        ).to.equal(true);
    });

    it('does not flag a model with any deny-capable (priced) endpoint (ENC-1306)', () => {
        expect(modelRequiresDataCollection([pricedEndpoint(3, 15)])).to.equal(false);
        expect(
            modelRequiresDataCollection([pricedEndpoint(0, 0), pricedEndpoint(3, 15)]),
        ).to.equal(false);
        expect(modelRequiresDataCollection([pricedEndpoint(0, 15)])).to.equal(false);
        expect(modelRequiresDataCollection([pricedEndpoint(3, 0)])).to.equal(false);
    });

    it('does not flag a model with empty or unpriced endpoint data (ENC-1306)', () => {
        expect(modelRequiresDataCollection([])).to.equal(false);
        expect(modelRequiresDataCollection([pricedEndpoint(undefined, undefined)])).to.equal(false);
        expect(modelRequiresDataCollection([pricedEndpoint(0, undefined)])).to.equal(false);
        expect(modelRequiresDataCollection([pricedEndpoint(undefined, 0)])).to.equal(false);
    });

    it('derives requiresDataCollection per model during the merged build (ENC-1306)', async () => {
        const syntheticModels = {
            data: [
                {
                    id: 'synthetic/alpha:free',
                    name: 'Synthetic Alpha (free)',
                    context_length: 8000,
                    architecture: { modality: 'text->text' },
                    pricing: { prompt: '0', completion: '0' },
                    top_provider: { max_completion_tokens: 1000 },
                },
                {
                    id: 'synthetic/beta',
                    name: 'Synthetic Beta',
                    context_length: 8000,
                    architecture: { modality: 'text->text' },
                    pricing: { prompt: '0.000001', completion: '0.000005' },
                    top_provider: { max_completion_tokens: 1000 },
                },
            ],
        };
        const zeroEndpoints = {
            data: {
                endpoints: [
                    {
                        name: 'Synthetic | synthetic/alpha:free',
                        provider_name: 'Synthetic',
                        tag: 'synthetic',
                        status: 0,
                        pricing: { prompt: '0', completion: '0', discount: 0 },
                    },
                ],
            },
        };
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                if (u.endsWith('/models')) {
                    return new Response(JSON.stringify(syntheticModels), { status: 200 });
                }
                if (u.includes('alpha')) {
                    return new Response(JSON.stringify(zeroEndpoints), { status: 200 });
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Synthetic', 'synthetic')), {
                    status: 200,
                });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.blob.models[0].id).to.equal('synthetic/alpha:free');
        expect(result.blob.models[0].requiresDataCollection).to.equal(true);
        expect(result.blob.models[1].id).to.equal('synthetic/beta');
        expect(result.blob.models[1].requiresDataCollection).to.equal(false);
    });

    it('encodes model paths keeping colons literal and rejecting traversal', () => {
        expect(encodeModelPath('nvidia/nemotron-3.5-super-vl:free')).to.equal('nvidia/nemotron-3.5-super-vl:free');
        expect(encodeModelPath('../etc/passwd')).to.equal(undefined);
        expect(encodeModelPath('a/b?foo=1')).to.equal(undefined);
        expect(encodeModelPath('a/b#frag')).to.equal(undefined);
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
        expect(result.stats.trendingReason).to.equal('rankings_missing_api_key');
        expect(result.stats.downModels).to.equal(1);
        expect(result.blob.models[0].endpoints[0].providerName).to.equal('Nvidia');
    });

    it('retries transient 429 on endpoint fetches and cancels the response body', async () => {
        let attempts = 0;
        let cancelled = 0;
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 2,
            upstreamFetch: (async (url: string | URL | Request) => {
                const u = String(url);
                if (u === OPENROUTER_RANKINGS_DAILY_URL) {
                    return new Response(JSON.stringify({ data: [] }), { status: 200 });
                }
                if (u.endsWith('/models')) {
                    return new Response(JSON.stringify({ data: [modelsPayload().data[0]] }), { status: 200 });
                }
                attempts += 1;
                if (attempts === 1) {
                    const stream = new ReadableStream({
                        cancel() {
                            cancelled += 1;
                        },
                    });
                    return new Response(stream, { status: 429, headers: { 'Retry-After': '1' } });
                }
                return new Response(JSON.stringify(endpointsPayload(-2, 'Nvidia', 'nvidia')), { status: 200 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        expect(attempts).to.equal(2);
        expect(cancelled).to.equal(1);
    });

    it('treats endpoint 404 as empty endpoints and counts it under notFound', async () => {
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                if (String(url).endsWith('/models')) {
                    return new Response(JSON.stringify({ data: [modelsPayload().data[0]] }), { status: 200 });
                }
                return new Response('missing', { status: 404 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.stats.notFound).to.equal(1);
        expect(result.blob.models[0].endpoints).to.deep.equal([]);
    });

    it('fails the build when any endpoint fails after retries', async () => {
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            sleep: async () => undefined,
            maxRetries: 1,
            upstreamFetch: (async (url: string | URL | Request) => {
                if (String(url).endsWith('/models')) {
                    return new Response(JSON.stringify(modelsPayload()), { status: 200 });
                }
                if (String(url).includes('nemotron')) {
                    return new Response('boom', { status: 503 });
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Bedrock', 'bedrock')), { status: 200 });
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('partial_fanout_failure');
        expect(result.stats?.succeeded).to.equal(1);
        expect(result.stats?.failed).to.equal(1);
    });

    it('returns models_upstream_error when /models returns non-2xx', async () => {
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            upstreamFetch: (async () => new Response('down', { status: 503 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('models_upstream_error');
        expect(result.status).to.equal(503);
    });

    it('keeps first maxOutputTokens value for duplicate model ids', () => {
        const models = normalizeOpenRouterLiveModels({
            data: [
                { id: 'acme/dup', top_provider: { max_completion_tokens: 111 } },
                { id: 'acme/dup', top_provider: { max_completion_tokens: 222 } },
            ],
        });
        expect(models.every((m) => m.maxOutputTokens === 111)).to.equal(true);
    });

    it('omits maxOutputTokens when top_provider.max_completion_tokens is null', () => {
        const models = normalizeOpenRouterLiveModels({
            data: [{ id: 'acme/no-max', top_provider: { max_completion_tokens: null } }],
        });
        expect(models[0]).to.not.have.property('maxOutputTokens');
    });

    it('preserves architecture.modality when present and omits it when absent', () => {
        const withModality = normalizeOpenRouterLiveModels(modelsPayload());
        const withoutModality = normalizeOpenRouterLiveModels({
            data: [{ id: 'acme/plain' }],
        });
        expect(withModality[0].modality).to.equal('text+image->text');
        expect(withoutModality[0]).to.not.have.property('modality');
    });

    it('rejects empty /models data array as malformed', async () => {
        const result = await buildMergedOpenRouterCatalog({
            nowMs: () => NOW,
            upstreamFetch: (async () => new Response(JSON.stringify({ data: [] }), { status: 200 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('models_malformed_payload');
    });
});

describe('openRouterCatalogService (ENC-1082)', () => {
    it('builds on cold boot and serves subsequent reads from memory', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        let builds = 0;
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => {
                builds += 1;
                return okBuild(NOW);
            },
        });

        const first = await service.getCatalog();
        const second = await service.getCatalog();
        expect(first.kind).to.equal('ok');
        expect(second.kind).to.equal('ok');
        if (first.kind !== 'ok' || second.kind !== 'ok') return;
        expect(first.rebuilt).to.equal(true);
        expect(second.fromMemory).to.equal(true);
        expect(builds).to.equal(1);
        expect(blobStore.readCount).to.equal(0);
    });

    it('does not rebuild when refresh is called inside the freshness floor', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const path = versionedCatalogBlobPath(NOW, 'old');
        await blobStore.write(path, { builtAt: NOW, modelCount: 1, models: [{ id: 'a/b', name: 'A', endpoints: [] }] });
        metaStore.meta = { builtAt: NOW, modelCount: 1, blobPath: path, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };
        let builds = 0;
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW + 10 * 60 * 1000,
            buildCatalog: async () => {
                builds += 1;
                return okBuild(NOW + 10 * 60 * 1000);
            },
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(builds).to.equal(0);
        expect(blobStore.writeCount).to.equal(1);
    });

    it('passes minAgeMs to lock acquisition so a racing refresh inside the floor skips rebuild', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const stalePath = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        const freshPath = versionedCatalogBlobPath(NOW, 'new');
        await blobStore.write(stalePath, { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, models: [{ id: 'old', name: 'Old', endpoints: [] }] });
        await blobStore.write(freshPath, { builtAt: NOW, modelCount: 1, models: [{ id: 'new', name: 'New', endpoints: [] }] });
        metaStore.meta = { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, blobPath: stalePath, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };

        let builds = 0;
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => {
                // Simulate another caller finishing a rebuild while RC read was in flight.
                metaStore.meta = { builtAt: NOW, modelCount: 1, blobPath: freshPath, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };
                return 30 * 60 * 1000;
            },
            nowMs: () => NOW + 1_000,
            buildCatalog: async () => {
                builds += 1;
                return okBuild(NOW + 1_000);
            },
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(false);
        expect(res.models[0].id).to.equal('new');
        expect(metaStore.lastMinAgeMs).to.equal(30 * 60 * 1000);
        expect(builds).to.equal(0);
    });

    it('skips the lock transaction when meta already shows an active non-stale build', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const path = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        await blobStore.write(path, { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, models: [{ id: 'old', name: 'Old', endpoints: [] }] });
        metaStore.meta = {
            builtAt: NOW - 60 * 60 * 1000,
            modelCount: 1,
            blobPath: path,
            buildInProgress: true,
            buildStartedAt: NOW - 5_000,
            buildToken: 'active-owner',
            lastFailedAt: null,
        };

        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW),
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        expect(metaStore.acquireCalls).to.equal(0);
    });

    it('returns 503 on cold boot when another build holds the lock', async () => {
        const metaStore = new FakeMetaStore();
        metaStore.meta = {
            builtAt: 0,
            modelCount: 0,
            blobPath: '',
            buildInProgress: true,
            buildStartedAt: NOW - 5_000,
            buildToken: 'other',
            lastFailedAt: null,
        };
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore: new FakeBlobStore(),
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW),
        });

        const res = await service.getCatalog();
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.status).to.equal(503);
    });

    it('returns 409 from rebuildScheduled when another build holds the lock', async () => {
        const metaStore = new FakeMetaStore();
        metaStore.meta = {
            builtAt: NOW,
            modelCount: 1,
            blobPath: 'old',
            buildInProgress: true,
            buildStartedAt: NOW - 5_000,
            buildToken: 'other',
            lastFailedAt: null,
        };
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore: new FakeBlobStore(),
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW),
        });

        const res = await service.rebuildScheduled();
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.status).to.equal(409);
    });

    it('preserves previous blob and releases lock when commitBuild throws', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const oldPath = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        await blobStore.write(oldPath, { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, models: [{ id: 'good', name: 'Good', endpoints: [] }] });
        metaStore.meta = { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, blobPath: oldPath, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };
        metaStore.commitShouldFail = true;

        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW, 'new'),
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.models[0].id).to.equal('good');
        expect(metaStore.meta?.buildInProgress).to.equal(false);
        expect(blobStore.blobs.has(oldPath)).to.equal(true);
    });

    it('reports blob corruption and discards mismatched builtAt payloads', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const path = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        await blobStore.write(path, { builtAt: NOW - 1_000, modelCount: 1, models: [{ id: 'wrong', name: 'Wrong', endpoints: [] }] });
        metaStore.meta = { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, blobPath: path, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };
        const corruptions: string[] = [];

        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW, 'healed'),
            onBlobCorruption: (info) => corruptions.push(info.reason),
        });

        const res = await service.getCatalog();
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.rebuilt).to.equal(true);
        expect(corruptions).to.include('built_at_mismatch');
    });

    it('deletes the orphaned new blob and returns lock_lost when a slow builder loses its lock', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        metaStore.meta = { builtAt: 0, modelCount: 0, blobPath: '', buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: null };
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW + CATALOG_BUILD_LOCK_STALE_MS + 1,
            buildCatalog: async () => {
                // Another worker reclaims the lock while this build is running.
                metaStore.meta = {
                    builtAt: 0,
                    modelCount: 0,
                    blobPath: '',
                    buildInProgress: true,
                    buildStartedAt: NOW + CATALOG_BUILD_LOCK_STALE_MS + 1,
                    buildToken: 'reclaimed-owner',
                    lastFailedAt: null,
                };
                return okBuild(NOW + CATALOG_BUILD_LOCK_STALE_MS + 1, 'stale');
            },
        });

        const res = await service.rebuildScheduled();
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.reason).to.equal('lock_lost');
        expect(metaStore.meta?.buildToken).to.equal('reclaimed-owner');
        expect(blobStore.deletedPaths).to.have.lengthOf(1);
    });

    it('records failure backoff and suppresses immediate retry on refresh', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const oldPath = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        await blobStore.write(oldPath, { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, models: [{ id: 'old', name: 'Old', endpoints: [] }] });
        metaStore.meta = { builtAt: NOW - 60 * 60 * 1000, modelCount: 1, blobPath: oldPath, buildInProgress: false, buildStartedAt: null, buildToken: null, lastFailedAt: NOW - 60_000 };
        let builds = 0;

        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => {
                builds += 1;
                return okBuild(NOW);
            },
        });

        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.models[0].id).to.equal('old');
        expect(builds).to.equal(0);
    });

    it('does not trigger a build when allowBuild is false and cache is missing', async () => {
        let builds = 0;
        const service = createOpenRouterCatalogService({
            metaStore: new FakeMetaStore(),
            blobStore: new FakeBlobStore(),
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => {
                builds += 1;
                return okBuild(NOW);
            },
        });

        const res = await service.getCatalog({ refresh: false, allowBuild: false });
        expect(res.kind).to.equal('error');
        if (res.kind !== 'error') return;
        expect(res.reason).to.equal('cache_unavailable');
        expect(builds).to.equal(0);
    });
});

describe('weekly OpenRouter trending integration', () => {
    it('attaches canonical-mapped trendingModelIds and records ok status', async () => {
        const result = await buildMergedOpenRouterCatalog({
            apiKey: 'or-key',
            nowMs: () => NOW,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                const urlStr = String(url);
                if (urlStr === OPENROUTER_RANKINGS_DAILY_URL) {
                    return new Response(
                        JSON.stringify({
                            data: [
                                { date: '2026-12-30', model_permaslug: 'anthropic/claude-sonnet-4.5-20250929', total_tokens: '500' },
                                { date: '2026-12-30', model_permaslug: 'other', total_tokens: '9999' },
                            ],
                        }),
                        { status: 200 },
                    );
                }
                if (urlStr.endsWith('/models')) {
                    return new Response(
                        JSON.stringify({
                            data: [
                                {
                                    ...modelsPayload().data[1],
                                    canonical_slug: 'anthropic/claude-sonnet-4.5-20250929',
                                },
                            ],
                        }),
                        { status: 200 },
                    );
                }
                return new Response(JSON.stringify(endpointsPayload(0, 'Anthropic', 'anthropic')), { status: 200 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.blob.trendingModelIds).to.deep.equal(['anthropic/claude-sonnet-4.5']);
        expect(result.stats.trendingStatus).to.equal('ok');
        expect(result.stats.trendingCount).to.equal(1);
    });

    it('preserves prior cached trendingModelIds when rebuild rankings are unavailable', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const oldPath = versionedCatalogBlobPath(NOW - 60 * 60 * 1000, 'old');
        await blobStore.write(oldPath, {
            builtAt: NOW - 60 * 60 * 1000,
            modelCount: 1,
            models: [{ id: 'a/b', name: 'A/B', endpoints: [] }],
            trendingModelIds: ['a/b'],
        });
        metaStore.meta = {
            builtAt: NOW - 60 * 60 * 1000,
            modelCount: 1,
            blobPath: oldPath,
            buildInProgress: false,
            buildStartedAt: null,
            buildToken: null,
            lastFailedAt: null,
        };
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => ({
                kind: 'ok',
                blob: { builtAt: NOW, modelCount: 1, models: [{ id: 'a/b', name: 'A/B', endpoints: [] }] },
                stats: {
                    totalModels: 1,
                    succeeded: 1,
                    notFound: 0,
                    failed: 0,
                    totalEndpoints: 0,
                    downModels: 0,
                    durationMs: 5,
                    builtAt: NOW,
                    trendingStatus: 'unavailable',
                    trendingCount: 0,
                    trendingReason: 'rankings_upstream_error',
                    trendingHttpStatus: 401,
                },
            }),
        });
        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.trendingModelIds).to.deep.equal(['a/b']);
    });

    it('serves cached trendingModelIds from blob store', async () => {
        const metaStore = new FakeMetaStore();
        const blobStore = new FakeBlobStore();
        const blobPath = versionedCatalogBlobPath(NOW, 'tok');
        await blobStore.write(blobPath, {
            builtAt: NOW,
            modelCount: 1,
            models: [{ id: 'a/b', name: 'A/B', endpoints: [] }],
            trendingModelIds: ['a/b'],
        });
        metaStore.meta = {
            builtAt: NOW,
            modelCount: 1,
            blobPath,
            buildInProgress: false,
            buildStartedAt: null,
            buildToken: null,
            lastFailedAt: null,
        };
        const service = createOpenRouterCatalogService({
            metaStore,
            blobStore,
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            buildCatalog: async () => okBuild(NOW),
        });
        const res = await service.getCatalog({ refresh: false });
        expect(res.kind).to.equal('ok');
        if (res.kind !== 'ok') return;
        expect(res.trendingModelIds).to.deep.equal(['a/b']);
    });

    it('preserves rankings cause on onBuildCommitted without leaking it into blob', async () => {
        const rootCause = new Error('rankings exploded');
        let reportedCause: unknown;
        const service = createOpenRouterCatalogService({
            metaStore: new FakeMetaStore(),
            blobStore: new FakeBlobStore(),
            readFreshnessFloorMs: async () => 30 * 60 * 1000,
            nowMs: () => NOW,
            onBuildCommitted: ({ trendingCause }) => {
                reportedCause = trendingCause;
            },
            buildCatalog: async () =>
                buildMergedOpenRouterCatalog({
                    apiKey: 'or-key',
                    nowMs: () => NOW,
                    sleep: async () => undefined,
                    upstreamFetch: (async (url: string | URL | Request) => {
                        const u = String(url);
                        if (u === OPENROUTER_RANKINGS_DAILY_URL) {
                            throw rootCause;
                        }
                        if (u.endsWith('/models')) {
                            return new Response(JSON.stringify({ data: [modelsPayload().data[1]] }), { status: 200 });
                        }
                        return new Response(JSON.stringify(endpointsPayload(0, 'Anthropic', 'anthropic')), { status: 200 });
                    }) as typeof fetch,
                }),
        });
        const res = await service.getCatalog({ refresh: true });
        expect(res.kind).to.equal('ok');
        expect(reportedCause).to.equal(rootCause);
    });
});
