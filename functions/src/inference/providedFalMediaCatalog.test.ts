import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    FalModelDescriptor,
    FalModelCatalogDeps,
    fetchAllFalModelDescriptors,
    handleFalModelCatalogRequest,
} from './falModelCatalog';
import {
    FalMediaCatalogBlob,
    MediaCatalogBlobStore,
    MediaCatalogMeta,
    MediaCatalogMetaStore,
    versionedMediaCatalogBlobPath,
} from './falMediaCatalogStore';
import { createFalMediaCatalogService } from './providedFalMediaCatalog';

/**
 * ENC-1315: published Provided Fal media catalog — daily rebuild to
 * versioned blob + meta, Provided-branch blob serve with
 * category/query/cursor slicing, live fallback on missing/corrupt
 * blob, BYOK branch stays live, zero-model crawl fails closed.
 */

const FAL_BYOK_KEY = 'fal-' + 'byok-test-key';
const FAL_SERVER_KEY = 'fal-' + 'server-test-key';
const VALID_TOKEN = 'valid-' + 'token';
const NOW = 1_700_000_000_000;

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: 'Bearer ' + VALID_TOKEN };
    body: unknown;

    constructor(body?: unknown) {
        super();
        this.body = body;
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

    catalogBody(): { models: Array<Record<string, unknown>>; nextCursor?: string; hasMore?: boolean } {
        return this.jsonBody as {
            models: Array<Record<string, unknown>>;
            nextCursor?: string;
            hasMore?: boolean;
        };
    }
}

interface FetchCall {
    url: string;
}

class FakeFetch {
    calls: FetchCall[] = [];
    pages: unknown[] = [];

    fetch: typeof fetch = async (url) => {
        this.calls.push({ url: String(url) });
        const payload = this.pages.shift() ?? { models: [], has_more: false };
        return new Response(JSON.stringify(payload), { status: 200 });
    };
}

function rawFalModel(id: string, category: string, displayName: string): Record<string, unknown> {
    return {
        endpoint_id: id,
        metadata: { display_name: displayName, category },
        openapi: {
            components: {
                schemas: {
                    QueueStatus: { type: 'object', properties: { status: { type: 'string' } } },
                    TInput: {
                        type: 'object',
                        required: ['prompt'],
                        properties: { prompt: { type: 'string' } },
                    },
                    TOutput: {
                        type: 'object',
                        properties: { image_url: { type: 'string' } },
                    },
                },
            },
            paths: {},
        },
    };
}

function descriptor(id: string, category?: string, name = id): FalModelDescriptor {
    return {
        id,
        name,
        ...(category ? { category } : {}),
        isImageGenerationCapable: true,
        isVideoGenerationCapable: false,
        isAudioGenerationCapable: false,
        tasks: ['TEXT_TO_IMAGE'],
        inputSchema: {
            aspectRatioOptions: [],
            resolutionOptions: [],
            videoDurationSeconds: [],
            videoDurationTokens: [],
            imageInput: 'NONE',
        },
        outputSchema: { mediaUrlPaths: [{ segments: ['image_url'], kind: 'IMAGE', priority: 0 }] },
    };
}

class InMemoryMetaStore implements MediaCatalogMetaStore {
    meta: MediaCatalogMeta | undefined;

    async read(): Promise<MediaCatalogMeta | undefined> {
        return this.meta;
    }

    async tryAcquireBuildLock(params: {
        nowMs: number;
        staleAfterMs: number;
        token?: string;
    }): Promise<{ kind: 'acquired'; token: string } | { kind: 'locked'; meta: MediaCatalogMeta }> {
        if (
            this.meta?.buildInProgress &&
            this.meta.buildStartedAt !== null &&
            params.nowMs - this.meta.buildStartedAt < params.staleAfterMs
        ) {
            return { kind: 'locked', meta: this.meta };
        }
        const token = params.token ?? 'test-token';
        this.meta = {
            ...(this.meta ?? { builtAt: 0, modelCount: 0, blobPath: '' }),
            buildInProgress: true,
            buildStartedAt: params.nowMs,
            buildToken: token,
        } as MediaCatalogMeta;
        return { kind: 'acquired', token };
    }

    async commitBuild(params: {
        token: string;
        builtAt: number;
        modelCount: number;
        blobPath: string;
    }): Promise<{ committed: true; previousBlobPath: string | null } | { committed: false }> {
        if (!this.meta?.buildInProgress || this.meta.buildToken !== params.token) {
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
        if (!this.meta?.buildInProgress || this.meta.buildToken !== token) {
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

class InMemoryBlobStore implements MediaCatalogBlobStore {
    blobs = new Map<string, FalMediaCatalogBlob>();
    corruptPaths = new Set<string>();
    deleted: string[] = [];

    async read(path: string) {
        if (this.corruptPaths.has(path)) {
            return { kind: 'corrupt' as const, reason: 'invalid_json' };
        }
        const blob = this.blobs.get(path);
        return blob ? { kind: 'ok' as const, blob } : { kind: 'missing' as const };
    }

    async write(path: string, blob: FalMediaCatalogBlob): Promise<number> {
        this.blobs.set(path, blob);
        return JSON.stringify(blob).length;
    }

    async delete(path: string): Promise<void> {
        this.deleted.push(path);
        this.blobs.delete(path);
    }
}

function makeService(fetch: FakeFetch, metaStore = new InMemoryMetaStore(), blobStore = new InMemoryBlobStore()) {
    const service = createFalMediaCatalogService({
        metaStore,
        blobStore,
        buildDescriptors: () =>
            fetchAllFalModelDescriptors({ upstreamFetch: fetch.fetch, apiKey: FAL_SERVER_KEY }),
        nowMs: () => NOW,
    });
    return { service, metaStore, blobStore };
}

async function runCatalogRequest(
    body: unknown,
    deps: FalModelCatalogDeps,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleFalModelCatalogRequest(new FakeRequest(body), res, deps);
    return res;
}

function handlerDeps(fetch: FakeFetch, published?: FalModelDescriptor[]): FalModelCatalogDeps {
    return {
        verifyIdToken: async (idToken: string) => {
            if (idToken === VALID_TOKEN) {
                return { uid: 'alice' };
            }
            throw Object.assign(new Error('auth/invalid'), { code: 'auth/invalid' });
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        getProviderApiKey: () => FAL_SERVER_KEY,
        upstreamFetch: fetch.fetch,
        nowMs: () => NOW,
        ...(published !== undefined ? { readPublishedCatalog: async () => published } : {}),
    };
}

const LIVE_PAGE = {
    models: [rawFalModel('fal-ai/live-model', 'text-to-image', 'Live Model')],
    has_more: false,
};

describe('providedFalMediaCatalog (ENC-1315)', () => {
    it('rebuild writes versioned blob and meta from a fake Fal crawl', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [
            {
                models: [
                    rawFalModel('fal-ai/img-a', 'text-to-image', 'Image A'),
                    rawFalModel('fal-ai/img-b', 'text-to-image', 'Image B'),
                ],
                has_more: true,
                next_cursor: 'page-2',
            },
            {
                models: [
                    rawFalModel('fal-ai/vid-a', 'text-to-video', 'Video A'),
                    { endpoint_id: 'fal-ai/no-schema' },
                ],
                has_more: false,
            },
        ];
        const { service, metaStore, blobStore } = makeService(fetch);

        const result = await service.rebuildScheduled();

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.modelCount).to.equal(3);
        expect(result.skippedCount).to.equal(1);
        expect(result.builtAt).to.equal(NOW);
        expect(metaStore.meta).to.deep.include({
            builtAt: NOW,
            modelCount: 3,
            blobPath: versionedMediaCatalogBlobPath(NOW, 'test-token'),
            buildInProgress: false,
        });
        const blob = blobStore.blobs.get(versionedMediaCatalogBlobPath(NOW, 'test-token'));
        expect(blob?.models.map((m) => m.id)).to.deep.equal(['fal-ai/img-a', 'fal-ai/img-b', 'fal-ai/vid-a']);
        expect(blob?.models[2].tasks).to.deep.include('TEXT_TO_VIDEO');
    });

    it('rebuild fails closed on a zero-model crawl and writes no blob', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [{ models: [], has_more: false }];
        const { service, metaStore, blobStore } = makeService(fetch);

        const result = await service.rebuildScheduled();

        expect(result.kind).to.equal('error');
        expect(blobStore.blobs.size).to.equal(0);
        expect(metaStore.meta?.blobPath ?? '').to.equal('');
        expect(metaStore.meta?.lastFailedAt).to.equal(NOW);
    });

    it('Provided search slices the published blob in one bounded metadata-only page with no live fetch (ENC-1328)', async () => {
        const fetch = new FakeFetch();
        const published = Array.from({ length: 25 }, (_, i) => descriptor(`fal-ai/model-${i}`, 'text-to-image', `Model ${i}`));
        const deps = handlerDeps(fetch, published);

        const search = await runCatalogRequest({ query: 'model-' }, deps);
        expect(search.statusCode).to.equal(200);
        const body = search.catalogBody();
        expect(body.models).to.have.length(20);
        expect(body.models[0]).to.not.have.property('inputSchema');
        expect(body.hasMore).to.equal(false);
        expect(body.nextCursor).to.equal(undefined);
        expect(fetch.calls).to.have.length(0);
    });

    it('Provided browse hits Fal live with sort=relevant for trending order (ENC-1328)', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [LIVE_PAGE];
        const deps = handlerDeps(fetch, [descriptor('fal-ai/published-model')]);

        const browse = await runCatalogRequest({ category: 'text-to-image' }, deps);
        expect(browse.statusCode).to.equal(200);
        expect(browse.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/live-model']);
        expect(browse.catalogBody().hasMore).to.equal(false);
        expect(fetch.calls).to.have.length(1);
        expect(fetch.calls[0].url).to.include('sort=relevant');
        expect(fetch.calls[0].url).to.not.include('expand=');
    });

    it('Provided search honors category and query filters over the blob', async () => {
        const fetch = new FakeFetch();
        const published = [
            descriptor('fal-ai/flux-img', 'text-to-image', 'FLUX Image'),
            descriptor('fal-ai/kontext-edit', 'image-to-image', 'Kontext Edit'),
            descriptor('fal-ai/grok-video', 'text-to-video', 'Grok Video'),
        ];
        const deps = handlerDeps(fetch, published);

        const byCategoryAndQuery = await runCatalogRequest({ category: 'image-to-image', query: 'kontext' }, deps);
        expect(byCategoryAndQuery.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/kontext-edit']);
        expect(byCategoryAndQuery.catalogBody().hasMore).to.equal(false);

        const byQuery = await runCatalogRequest({ query: 'GROK' }, deps);
        expect(byQuery.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/grok-video']);

        expect(fetch.calls).to.have.length(0);
    });

    it('missing blob falls back to the live fetch on search', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [LIVE_PAGE];
        const deps = handlerDeps(fetch, undefined);
        deps.readPublishedCatalog = async () => undefined;

        const res = await runCatalogRequest({ query: 'live' }, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/live-model']);
        expect(fetch.calls).to.have.length(1);
        expect(fetch.calls[0].url).to.include('q=live');
        expect(fetch.calls[0].url).to.not.include('expand=');
    });

    it('corrupt blob falls back live, and a stale blob still serves', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [LIVE_PAGE];
        const metaStore = new InMemoryMetaStore();
        const blobStore = new InMemoryBlobStore();
        const blobPath = versionedMediaCatalogBlobPath(NOW, 'test-token');
        blobStore.blobs.set(blobPath, { builtAt: NOW, modelCount: 1, models: [descriptor('fal-ai/stale-model')] });
        metaStore.meta = {
            builtAt: NOW,
            modelCount: 1,
            blobPath,
            buildInProgress: false,
            buildStartedAt: null,
            buildToken: null,
            lastFailedAt: NOW + 60_000,
        };
        const { service } = makeService(fetch, metaStore, blobStore);

        // Stale (failed rebuild after build) still serves the blob.
        expect((await service.readPublishedModels())?.map((m) => m.id)).to.deep.equal(['fal-ai/stale-model']);

        // Corrupt blob: a cold service (empty memory cache) reports a
        // miss, and a Provided search falls back live after reading it.
        blobStore.corruptPaths.add(blobPath);
        blobStore.blobs.delete(blobPath);
        const coldService = makeService(fetch, metaStore, blobStore).service;
        let readCalls = 0;
        const deps = handlerDeps(fetch, undefined);
        deps.readPublishedCatalog = async () => {
            readCalls += 1;
            return coldService.readPublishedModels();
        };
        const res = await runCatalogRequest({ query: 'live' }, deps);
        expect(res.statusCode).to.equal(200);
        expect(readCalls).to.equal(1);
        expect(res.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/live-model']);
        expect(fetch.calls).to.have.length(1);
    });

    it('BYOK typed-key search stays live and ignores the published blob', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [LIVE_PAGE];
        const deps = handlerDeps(fetch, [descriptor('fal-ai/published-model')]);

        const res = await runCatalogRequest({ apiKey: FAL_BYOK_KEY, query: 'live' }, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/live-model']);
        expect(fetch.calls).to.have.length(1);
        expect(fetch.calls[0].url).to.include('q=live');
        expect(fetch.calls[0].url).to.not.include('expand=');
    });

    it('Provided search ignores any legacy cursor field and never forwards it upstream (ENC-1328)', async () => {
        const fetch = new FakeFetch();
        fetch.pages = [LIVE_PAGE];
        const deps = handlerDeps(fetch, [descriptor('fal-ai/published-model', 'text-to-image', 'Published')]);

        const res = await runCatalogRequest({ query: 'published', cursor: 'fal-upstream-cursor' }, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/published-model']);
        expect(res.catalogBody().hasMore).to.equal(false);
        expect(fetch.calls).to.have.length(0);
    });
});
