import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import { logger } from 'firebase-functions';
import 'mocha';
import {
    FAL_MODEL_CATALOG_RATE_LIMIT,
    INFERENCE_PROXY_RATE_LIMIT,
    InMemoryCallableRateLimiter,
} from '../security/callableGuard';
import { createFakeKmsEnvelopeClient, InMemoryByokVaultStore } from './byokTestFakes';
import { handleByokCredentialEnroll } from './byokVault';
import {
    deriveFalModelDescriptor,
    FAL_MODELS_API_URL,
    FalCatalogUpstreamCause,
    FalModelCatalogDeps,
    fetchAllFalModelDescriptors,
    handleFalModelCatalogRequest,
} from './falModelCatalog';

const FAL_BYOK_KEY = 'fal-' + 'byok-test-key';
const FAL_SERVER_KEY = 'fal-' + 'server-test-key';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(overrides: { method?: string; headers?: { authorization?: string }; body?: unknown } = {}) {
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

    setHeader(name: string, value: string): void {
        this.headers[name.toLowerCase()] = value;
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

    catalogBody(): {
        models: Array<Record<string, unknown>>;
        nextCursor?: string;
        hasMore?: boolean;
    } {
        return this.jsonBody as {
            models: Array<Record<string, unknown>>;
            nextCursor?: string;
            hasMore?: boolean;
        };
    }
}

interface FetchCall {
    url: string;
    init: RequestInit;
}

class FakeFetch {
    calls: FetchCall[] = [];
    responseFactory: () => Response = () =>
        new Response(JSON.stringify({ models: [] }), { status: 200 });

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

async function makeHarness(serverKey: string | undefined = FAL_SERVER_KEY): Promise<{
    deps: FalModelCatalogDeps;
    fetch: FakeFetch;
}> {
    const store = new InMemoryByokVaultStore();
    const kms = createFakeKmsEnvelopeClient(randomBytes(32));
    const enroll = async (provider: string, apiKey: string, id: string) => {
        await handleByokCredentialEnroll(
            new FakeRequest({ body: { provider, label: provider, apiKey } }),
            new FakeResponse(),
            {
                verifyIdToken,
                assertEntitled: async () => undefined,
                rateLimiter: new InMemoryCallableRateLimiter(),
                store,
                kms,
                nowMs: () => 1_700_000_000_000,
                newId: () => id,
            },
        );
    };
    await enroll('fal', FAL_BYOK_KEY, 'fal-cred-1');
    await enroll('openai', 'sk-openai-test-key', 'openai-cred-1');

    const fakeFetch = new FakeFetch();
    return {
        fetch: fakeFetch,
        deps: {
            verifyIdToken,
            assertEntitled: async () => undefined,
            rateLimiter: new InMemoryCallableRateLimiter(),
            getProviderApiKey: () => serverKey,
            byokStore: store,
            byokKms: kms,
            upstreamFetch: fakeFetch.fetch,
            nowMs: () => 1_700_000_000_000,
        },
    };
}

function kontextFixture(): Record<string, unknown> {
    return {
        endpoint_id: 'fal-ai/flux-pro/kontext',
        metadata: {
            display_name: 'FLUX.1 Kontext [pro]',
            category: 'image-to-image',
        },
        openapi: {
            openapi: '3.1.0',
            components: {
                schemas: {
                    QueueStatus: {
                        type: 'object',
                        properties: { status: { type: 'string' } },
                    },
                    FluxProKontextInput: {
                        type: 'object',
                        required: ['prompt', 'image_url'],
                        properties: {
                            prompt: { type: 'string' },
                            image_url: { type: 'string' },
                            aspect_ratio: {
                                anyOf: [
                                    { type: 'string', enum: ['16:9', '1:1', '9:16'] },
                                    { type: 'null' },
                                ],
                            },
                            num_images: { type: 'integer', minimum: 1, maximum: 4 },
                        },
                    },
                    FluxProKontextOutput: {
                        type: 'object',
                        properties: {
                            images: {
                                type: 'array',
                                items: {
                                    type: 'object',
                                    properties: { url: { type: 'string' } },
                                },
                            },
                        },
                    },
                },
            },
        },
    };
}

function nanoBananaEditFixture(): Record<string, unknown> {
    return {
        endpoint_id: 'fal-ai/nano-banana/edit',
        metadata: {
            display_name: 'Nano Banana Edit',
            category: 'image-to-image',
        },
        openapi: {
            openapi: '3.1.0',
            components: {
                schemas: {
                    NanoBananaEditInput: {
                        type: 'object',
                        required: ['prompt', 'image_urls'],
                        properties: {
                            prompt: { type: 'string' },
                            image_urls: {
                                type: 'array',
                                items: { type: 'string' },
                            },
                            aspect_ratio: {
                                anyOf: [
                                    { type: 'string', enum: ['auto', '1:1', '16:9'] },
                                    { type: 'null' },
                                ],
                            },
                            num_images: { type: 'integer', minimum: 1, maximum: 4 },
                        },
                    },
                    NanoBananaEditOutput: {
                        type: 'object',
                        properties: {
                            images: {
                                type: 'array',
                                items: { $ref: '#/components/schemas/ImageFile' },
                            },
                        },
                    },
                    ImageFile: {
                        type: 'object',
                        properties: { url: { type: 'string' } },
                    },
                },
            },
        },
    };
}

function nestedRefImageFixture(): Record<string, unknown> {
    return {
        endpoint_id: 'vendor/nested-ref',
        metadata: {
            display_name: 'Nested Ref Image',
            category: 'image-to-image',
        },
        openapi: {
            openapi: '3.0.3',
            paths: {
                '/': {
                    post: {
                        requestBody: {
                            content: {
                                'application/json': {
                                    schema: { $ref: '#/components/schemas/CustomBody' },
                                },
                            },
                        },
                    },
                    get: {
                        responses: {
                            '200': {
                                content: {
                                    'application/json': {
                                        schema: { $ref: '#/components/schemas/CustomResult' },
                                    },
                                },
                            },
                        },
                    },
                },
            },
            components: {
                schemas: {
                    ImageInputObject: {
                        type: 'object',
                        properties: { url: { type: 'string' } },
                    },
                    CustomBody: {
                        type: 'object',
                        required: ['prompt'],
                        properties: {
                            prompt: { type: 'string' },
                            image: { $ref: '#/components/schemas/ImageInputObject' },
                            resolution: { type: 'string', enum: ['1K', '2K'] },
                        },
                    },
                    CustomResult: {
                        type: 'object',
                        properties: {
                            image_url: { type: 'string' },
                        },
                    },
                },
            },
        },
    };
}

function klingVideoFixture(): Record<string, unknown> {
    return {
        endpoint_id: 'fal-ai/kling-video/v2.1/master/image-to-video',
        metadata: {
            display_name: 'Kling 2.1 Master',
            category: 'image-to-video',
        },
        openapi: {
            openapi: '3.1.0',
            components: {
                schemas: {
                    KlingInput: {
                        type: 'object',
                        required: ['prompt', 'image_url'],
                        properties: {
                            prompt: { type: 'string' },
                            image_url: { type: 'string' },
                            duration: { type: 'string', enum: ['5', '10'] },
                            resolution: { type: 'string', enum: ['720p', '1080p'] },
                        },
                    },
                    KlingOutput: {
                        type: 'object',
                        properties: {
                            video: {
                                type: 'object',
                                properties: { url: { type: 'string' } },
                            },
                        },
                    },
                },
            },
        },
    };
}

function textToImageFixture(): Record<string, unknown> {
    return {
        endpoint_id: 'fal-ai/nano-banana-pro',
        metadata: {
            display_name: 'Nano Banana Pro',
            category: 'text-to-image',
        },
        openapi: {
            openapi: '3.1.0',
            components: {
                schemas: {
                    NanoBananaProInput: {
                        type: 'object',
                        required: ['prompt'],
                        properties: {
                            prompt: { type: 'string' },
                            resolution: { type: 'string', enum: ['1K', '2K', '4K'] },
                            aspect_ratio: { type: 'string', enum: ['1:1', '16:9'] },
                            num_images: { type: 'integer', minimum: 1, maximum: 4 },
                        },
                    },
                    NanoBananaProOutput: {
                        type: 'object',
                        properties: {
                            images: {
                                type: 'array',
                                items: {
                                    type: 'object',
                                    properties: { url: { type: 'string' } },
                                },
                            },
                        },
                    },
                },
            },
        },
    };
}

describe('falModelCatalog descriptor derivation (ENC-1027)', () => {
    it('emits descriptors covering flat, array, nested-object, text-only, and video schemas', () => {
        const fixtures = [
            kontextFixture(),
            nanoBananaEditFixture(),
            nestedRefImageFixture(),
            klingVideoFixture(),
            textToImageFixture(),
        ];

        const descriptors = fixtures.map((f) => deriveFalModelDescriptor(f));
        expect(descriptors.every((d) => d !== undefined)).to.equal(true);

        const [kontext, nanoEdit, nested, kling, nanoPro] = descriptors as NonNullable<
            (typeof descriptors)[number]
        >[];

        expect(kontext.id).to.equal('fal-ai/flux-pro/kontext');
        expect(kontext.inputSchema.referenceImageField).to.deep.equal({
            name: 'image_url',
            nestedUrlObject: false,
            isArray: false,
        });
        expect(kontext.inputSchema.imageInput).to.equal('REQUIRED');
        expect(kontext.inputSchema.aspectRatioOptions).to.deep.equal(['16:9', '1:1', '9:16']);
        expect(kontext.inputSchema.numImagesRange).to.deep.equal({ min: 1, max: 4 });
        expect(kontext.tasks).to.deep.equal(['EDIT_IMAGE']);
        expect(kontext.outputSchema.mediaUrlPaths).to.deep.equal([
            { segments: ['images', '*', 'url'], kind: 'IMAGE', priority: 0 },
        ]);

        expect(nanoEdit.inputSchema.referenceImageField).to.deep.equal({
            name: 'image_urls',
            nestedUrlObject: false,
            isArray: true,
        });
        expect(nanoEdit.inputSchema.imageInput).to.equal('REQUIRED');
        expect(nanoEdit.outputSchema.mediaUrlPaths).to.deep.equal([
            { segments: ['images', '*', 'url'], kind: 'IMAGE', priority: 0 },
        ]);

        expect(nested.inputSchema.referenceImageField).to.deep.equal({
            name: 'image',
            nestedUrlObject: true,
            isArray: false,
        });
        expect(nested.inputSchema.imageInput).to.equal('OPTIONAL');
        expect(nested.inputSchema.resolutionOptions).to.deep.equal(['1K', '2K']);
        expect(nested.tasks).to.deep.equal(['TEXT_TO_IMAGE', 'EDIT_IMAGE']);
        expect(nested.outputSchema.mediaUrlPaths).to.deep.equal([
            { segments: ['image_url'], kind: 'IMAGE', priority: 0 },
        ]);

        expect(kling.isVideoGenerationCapable).to.equal(true);
        expect(kling.isImageGenerationCapable).to.equal(false);
        expect(kling.inputSchema.referenceImageField).to.deep.equal({
            name: 'image_url',
            nestedUrlObject: false,
            isArray: false,
        });
        expect(kling.inputSchema.videoDurationTokens).to.deep.equal(['5', '10']);
        expect(kling.inputSchema.videoDurationSeconds).to.deep.equal([5, 10]);
        expect(kling.inputSchema.resolutionOptions).to.deep.equal(['720p', '1080p']);
        expect(kling.tasks).to.deep.equal(['IMAGE_TO_VIDEO']);

        expect(nanoPro.inputSchema.referenceImageField).to.equal(undefined);
        expect(nanoPro.inputSchema.imageInput).to.equal('NONE');
        expect(nanoPro.inputSchema.resolutionOptions).to.deep.equal(['1K', '2K', '4K']);
        expect(nanoPro.tasks).to.deep.equal(['TEXT_TO_IMAGE']);
    });

    it('supports array of nested URL objects for reference images', () => {
        const descriptor = deriveFalModelDescriptor({
            endpoint_id: 'vendor/array-nested',
            metadata: { display_name: 'Array Nested', category: 'image-to-image' },
            openapi: {
                components: {
                    schemas: {
                        Input: {
                            type: 'object',
                            required: ['prompt', 'reference_image_urls'],
                            properties: {
                                prompt: { type: 'string' },
                                reference_image_urls: {
                                    type: 'array',
                                    items: {
                                        type: 'object',
                                        properties: { url: { type: 'string' } },
                                    },
                                },
                            },
                        },
                    },
                },
            },
        });
        expect(descriptor?.inputSchema.referenceImageField).to.deep.equal({
            name: 'reference_image_urls',
            nestedUrlObject: true,
            isArray: true,
        });
        expect(descriptor?.inputSchema.imageInput).to.equal('REQUIRED');
    });

    it('excludes TTS/speech models from audio generation capability (ENC-1168)', () => {
        const descriptor = deriveFalModelDescriptor({
            endpoint_id: 'fal-ai/elevenlabs/tts/eleven-v3',
            metadata: { display_name: 'ElevenLabs TTS', category: 'text-to-speech' },
            openapi: {
                components: {
                    schemas: {
                        Input: {
                            type: 'object',
                            required: ['text'],
                            properties: { text: { type: 'string' } },
                        },
                        Output: {
                            type: 'object',
                            properties: {
                                audio: { type: 'object', properties: { url: { type: 'string' } } },
                            },
                        },
                    },
                },
            },
        });
        expect(descriptor?.isAudioGenerationCapable).to.equal(false);
    });

    it('returns undefined when openapi schema or input schema is missing (fail closed)', () => {
        expect(deriveFalModelDescriptor({ endpoint_id: 'fal-ai/no-schema' })).to.equal(undefined);
        expect(
            deriveFalModelDescriptor({
                endpoint_id: 'fal-ai/empty-openapi',
                openapi: { components: { schemas: { QueueStatus: { type: 'object' } } } },
            }),
        ).to.equal(undefined);
    });
});

describe('providedFalModelCatalog HTTP handler (ENC-1027)', () => {
    it('fetches single model with vaulted BYOK fal key when credentialId is supplied', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [kontextFixture()] }), { status: 200 });

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({
                body: { credentialId: 'fal-cred-1', modelId: 'fal-ai/flux-pro/kontext' },
            }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models).to.have.lengthOf(1);
        expect(res.catalogBody().models[0].id).to.equal('fal-ai/flux-pro/kontext');
        expect(fetch.calls).to.have.lengthOf(1);
        expect(fetch.calls[0].url).to.equal(
            `${FAL_MODELS_API_URL}?expand=openapi-3.0&endpoint_id=fal-ai%2Fflux-pro%2Fkontext`,
        );
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            `Key ${FAL_BYOK_KEY}`,
        );
    });

    it('fetches with typed apiKey when BYOK key is not yet enrolled', async () => {
        const { deps, fetch } = await makeHarness();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [nanoBananaEditFixture()] }), { status: 200 });

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({
                body: { apiKey: '  fal-typed-key  ', modelId: 'fal-ai/nano-banana/edit' },
            }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            'Key fal-typed-key',
        );
    });

    it('fetches trending metadata page with sort=relevant, no expand, and no cursor when browsing (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    models: [
                        {
                            endpoint_id: 'fal-ai/flux-2-pro',
                            metadata: { display_name: 'FLUX.2 Pro', category: 'text-to-image', status: 'active' },
                        },
                        {
                            endpoint_id: 'fal-ai/nano-banana-pro',
                            metadata: { display_name: 'Nano Banana Pro', category: 'image-to-image', status: 'active' },
                        },
                    ],
                    next_cursor: 'cursor-ignored',
                    has_more: true,
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: { category: 'text-to-image' } }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models).to.have.lengthOf(2);
        expect(res.catalogBody().models[0]).to.deep.include({
            id: 'fal-ai/flux-2-pro',
            name: 'FLUX.2 Pro',
            category: 'text-to-image',
            status: 'active',
            isImageGenerationCapable: true,
            tasks: ['TEXT_TO_IMAGE'],
        });
        expect(res.catalogBody().models[0]).to.not.have.property('inputSchema');
        expect(res.catalogBody().models[1]).to.deep.include({
            id: 'fal-ai/nano-banana-pro',
            tasks: ['EDIT_IMAGE'],
        });
        expect(res.catalogBody().nextCursor).to.equal(undefined);
        expect(res.catalogBody().hasMore).to.equal(false);
        expect((fetch.calls[0].init.headers as Record<string, string>).Authorization).to.equal(
            `Key ${FAL_SERVER_KEY}`,
        );
        expect(fetch.calls[0].url).to.not.include('expand=');
        expect(fetch.calls[0].url).to.not.include('cursor=');
        expect(fetch.calls[0].url).to.include('sort=relevant');
        expect(fetch.calls[0].url).to.include('status=active');
        expect(fetch.calls[0].url).to.include('category=text-to-image');
        expect(fetch.calls[0].url).to.include('limit=20');
    });

    it('requests limit=20 upstream by default and rejects limit=51 with 400 (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [kontextFixture()], has_more: false }), { status: 200 });

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: {} }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(1);
        expect(fetch.calls[0].url).to.not.include('expand=');
        expect(fetch.calls[0].url).to.include('sort=relevant');
        expect(fetch.calls[0].url).to.include('status=active');
        expect(fetch.calls[0].url).to.include('limit=20');

        const overLimit = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: { limit: 51 } }), overLimit, deps);
        expect(overLimit.statusCode).to.equal(400);
        expect(overLimit.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(1);
    });

    it('forwards explicit limit=50 and status=deprecated, and rejects invalid status (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [kontextFixture()], has_more: false }), { status: 200 });

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ body: { limit: 50, status: 'deprecated', query: 'flux' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(1);
        expect(fetch.calls[0].url).to.include('limit=50');
        expect(fetch.calls[0].url).to.include('status=deprecated');
        expect(fetch.calls[0].url).to.include('q=flux');
        expect(fetch.calls[0].url).to.not.include('expand=');

        const badStatus = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: { status: 'deleted' } }), badStatus, deps);
        expect(badStatus.statusCode).to.equal(400);
        expect(badStatus.errorBody().error.code).to.equal('invalid_request');
    });

    it('does not cache across requests (each call fetches live from fal)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [kontextFixture()] }), { status: 200 });

        const reqBody = { modelId: 'fal-ai/flux-pro/kontext' };
        const res1 = new FakeResponse();
        const res2 = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: reqBody }), res1, deps);
        await handleFalModelCatalogRequest(new FakeRequest({ body: reqBody }), res2, deps);

        expect(res1.statusCode).to.equal(200);
        expect(res2.statusCode).to.equal(200);
        expect(fetch.calls).to.have.lengthOf(2);
    });

    it('returns 503 when BYOK is not enabled and server FAL_API_KEY is unset', async () => {
        const { deps, fetch } = await makeHarness('');

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: {} }), res, deps);

        expect(res.statusCode).to.equal(503);
        expect(res.errorBody().error.code).to.equal('catalog_not_configured');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('fails closed with 502 when fal omits the OpenAPI schema', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    models: [
                        {
                            endpoint_id: 'fal-ai/flux-pro/kontext',
                            metadata: { display_name: 'Kontext', category: 'image-to-image' },
                        },
                    ],
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ body: { modelId: 'fal-ai/flux-pro/kontext' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(502);
        expect(res.errorBody().error.code).to.equal('upstream_error');
        expect(fetch.calls).to.have.lengthOf(1);
    });

    it('skips entries without an OpenAPI schema in metadata-only list responses (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response(
                JSON.stringify({
                    models: [
                        { endpoint_id: 'fal-ai/valid-summary', metadata: { display_name: 'Valid', category: 'text-to-image' } },
                        { metadata: { category: 'text-to-image' } },
                    ],
                }),
                { status: 200 },
            );

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: {} }), res, deps);

        expect(res.statusCode).to.equal(200);
        expect(res.catalogBody().models.map((m) => m.id)).to.deep.equal(['fal-ai/valid-summary']);
        expect(res.catalogBody().hasMore).to.equal(false);
    });

    it('uses its own rate-limit bucket isolated from inferenceProxy and marks own_bucket 429 (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        const now = deps.nowMs();
        fetch.responseFactory = () =>
            new Response(JSON.stringify({ models: [], has_more: false }), { status: 200 });

        // Exhaust inferenceProxy bucket completely; catalog must still succeed.
        for (let i = 0; i < INFERENCE_PROXY_RATE_LIMIT.maxRequests; i++) {
            await deps.rateLimiter.assertAndRecord('alice', INFERENCE_PROXY_RATE_LIMIT, now);
        }
        const allowed = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: {} }), allowed, deps);
        expect(allowed.statusCode).to.equal(200);

        // Exhaust catalog bucket (1 already recorded above).
        for (let i = 1; i < FAL_MODEL_CATALOG_RATE_LIMIT.maxRequests; i++) {
            await deps.rateLimiter.assertAndRecord('alice', FAL_MODEL_CATALOG_RATE_LIMIT, now);
        }
        const blocked = new FakeResponse();
        const warnLogs = await captureWarnLogs(() =>
            handleFalModelCatalogRequest(new FakeRequest({ body: {} }), blocked, deps),
        );
        expect(blocked.statusCode).to.equal(429);
        expect(blocked.errorBody().error.code).to.equal('rate_limited');
        expect(blocked.headers['x-enclave-rate-limit-source']).to.equal('own_bucket');
        expect(blocked.headers['retry-after']).to.equal('60');
        const logEntry = warnLogs.find((l) => l.msg === 'fal model catalog: rate limited');
        expect(logEntry?.meta.limiter).to.equal('own_bucket');
        expect(logEntry?.meta.bucket).to.equal(FAL_MODEL_CATALOG_RATE_LIMIT.bucket);
    });

    it('marks upstream 429 with limiter=upstream header, log, Retry-After, and rate_limited code (ENC-1328)', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () =>
            new Response('too many requests', {
                status: 429,
                headers: { 'Retry-After': '15' },
            });

        const res = new FakeResponse();
        const warnLogs = await captureWarnLogs(() =>
            handleFalModelCatalogRequest(new FakeRequest({ body: {} }), res, deps),
        );
        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(res.headers['x-enclave-rate-limit-source']).to.equal('upstream');
        expect(res.headers['retry-after']).to.equal('15');
        const logEntry = warnLogs.find((l) => l.msg === 'fal model catalog: upstream error');
        expect(logEntry?.meta.limiter).to.equal('upstream');
        expect(logEntry?.meta.status).to.equal(429);
        expect(logEntry?.meta.keyBranch).to.equal('server_secret');
    });

    it('rejects malformed credentialId with 400 and never falls back to apiKey or server key', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ body: { credentialId: 'bad/id', apiKey: 'fal-typed-key' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects non-fal vaulted credentials with 404 credential_not_found', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ body: { credentialId: 'openai-cred-1' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects both credentialId and apiKey with 400', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        const res = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ body: { credentialId: 'fal-cred-1', apiKey: 'fal-typed-key' } }),
            res,
            deps,
        );

        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects empty or invalid typed apiKey with 400 and never falls back to server key', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        for (const apiKey of ['', '   ', 'fal-bad\nkey', 'k'.repeat(1025)]) {
            const res = new FakeResponse();
            await handleFalModelCatalogRequest(new FakeRequest({ body: { apiKey } }), res, deps);
            expect(res.statusCode, JSON.stringify(apiKey)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects invalid modelId shapes with 400', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        for (const modelId of ['../secret', 'https://evil.test/model', 'foo?bar=1', '']) {
            const res = new FakeResponse();
            await handleFalModelCatalogRequest(new FakeRequest({ body: { modelId } }), res, deps);
            expect(res.statusCode, modelId).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(fetch.calls).to.have.lengthOf(0);
    });

    it('rejects non-POST requests with 405 and unauthenticated requests with 401', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);

        const getRes = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ method: 'GET', body: {} }), getRes, deps);
        expect(getRes.statusCode).to.equal(405);

        const unauthRes = new FakeResponse();
        await handleFalModelCatalogRequest(
            new FakeRequest({ headers: { authorization: 'Bearer bad' }, body: {} }),
            unauthRes,
            deps,
        );
        expect(unauthRes.statusCode).to.equal(401);
        expect(fetch.calls).to.have.lengthOf(0);
    });

    async function captureWarnLogs(
        fn: () => Promise<void>,
    ): Promise<Array<{ msg: string; meta: Record<string, unknown> }>> {
        const warnLogs: Array<{ msg: string; meta: Record<string, unknown> }> = [];
        const origWarn = logger.warn;
        (logger as { warn: typeof logger.warn }).warn = ((
            msg: string,
            meta: Record<string, unknown>,
        ) => {
            warnLogs.push({ msg, meta });
        }) as typeof logger.warn;
        try {
            await fn();
        } finally {
            (logger as { warn: typeof logger.warn }).warn = origWarn;
        }
        return warnLogs;
    }

    it('logs gate rejection reason and authErrorCode on 401 (ENC-1327)', async () => {
        const { deps } = await makeHarness(FAL_SERVER_KEY);
        const warnLogs = await captureWarnLogs(async () => {
            const missingBearerRes = new FakeResponse();
            await handleFalModelCatalogRequest(new FakeRequest({ headers: {}, body: {} }), missingBearerRes, deps);
            expect(missingBearerRes.statusCode).to.equal(401);
            const badTokenRes = new FakeResponse();
            await handleFalModelCatalogRequest(
                new FakeRequest({ headers: { authorization: 'Bearer [REDACTED]' }, body: {} }),
                badTokenRes,
                deps,
            );
            expect(badTokenRes.statusCode).to.equal(401);
        });
        const gateLogs = warnLogs.filter((entry) => entry.msg === 'byok gate: rejected');
        expect(gateLogs).to.have.lengthOf(2);
        expect(gateLogs[0]!.meta).to.deep.equal({
            status: 401,
            gateCode: 'unauthenticated',
            reason: 'missing_bearer',
        });
        expect(gateLogs[1]!.meta).to.deep.equal({
            status: 401,
            gateCode: 'unauthenticated',
            reason: 'verify_failed',
            authErrorCode: 'auth/invalid',
        });
        expect(JSON.stringify(gateLogs)).to.not.include('bad-token');
    });

    const typedKey = 'fal-' + 'typed-secret-value';
    const branchErrorCases = [
        { body: { credentialId: 'fal-cred-1' }, expectedBranch: 'credential_id', secret: FAL_BYOK_KEY, status: 401, expectedCode: 'byok_key_rejected' },
        { body: { credentialId: 'fal-cred-1' }, expectedBranch: 'credential_id', secret: FAL_BYOK_KEY, status: 403, expectedCode: 'byok_key_rejected' },
        { body: { apiKey: typedKey }, expectedBranch: 'api_key', secret: typedKey, status: 401, expectedCode: 'byok_key_rejected' },
        { body: { apiKey: typedKey }, expectedBranch: 'api_key', secret: typedKey, status: 403, expectedCode: 'byok_key_rejected' },
        { body: {}, expectedBranch: 'server_secret', secret: FAL_SERVER_KEY, status: 401, expectedCode: 'upstream_error' },
        { body: {}, expectedBranch: 'server_secret', secret: FAL_SERVER_KEY, status: 403, expectedCode: 'upstream_error' },
        { body: { apiKey: typedKey }, expectedBranch: 'api_key', secret: typedKey, status: 500, expectedCode: 'upstream_error' },
    ] as const;

    for (const tc of branchErrorCases) {
        it(`maps ${tc.expectedBranch} HTTP ${tc.status} to ${tc.expectedCode} and logs keyBranch without secret`, async () => {
            const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
            fetch.responseFactory = () => new Response('unauthorized', { status: tc.status });
            const res = new FakeResponse();
            const warnLogs = await captureWarnLogs(() =>
                handleFalModelCatalogRequest(new FakeRequest({ body: tc.body }), res, deps),
            );
            expect(res.statusCode).to.equal(tc.status);
            expect(res.errorBody().error.code).to.equal(tc.expectedCode);
            const logEntry = warnLogs.find((l) => l.msg === 'fal model catalog: upstream error');
            expect(logEntry?.meta.keyBranch).to.equal(tc.expectedBranch);
            expect(logEntry?.meta.status).to.equal(tc.status);
            expect(JSON.stringify(logEntry)).to.not.include(tc.secret);
        });
    }

    it('returns user-facing rejection message for byok_key_rejected', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () => new Response('unauthorized', { status: 401 });
        const res = new FakeResponse();
        await handleFalModelCatalogRequest(new FakeRequest({ body: { credentialId: 'fal-cred-1' } }), res, deps);
        expect(res.errorBody().error.message).to.equal('Your Fal API key was rejected.');
    });

    it('logs keyBranch on malformed upstream payloads', async () => {
        const { deps, fetch } = await makeHarness(FAL_SERVER_KEY);
        fetch.responseFactory = () => new Response(JSON.stringify({ nope: true }), { status: 200 });
        const res = new FakeResponse();
        const warnLogs = await captureWarnLogs(() =>
            handleFalModelCatalogRequest(new FakeRequest({ body: { credentialId: 'fal-cred-1' } }), res, deps),
        );
        expect(res.statusCode).to.equal(502);
        const logEntry = warnLogs.find((l) => l.msg === 'fal model catalog: malformed upstream payload');
        expect(logEntry?.meta.keyBranch).to.equal('credential_id');
    });
});

describe('fetchAllFalModelDescriptors (ENC-1101)', () => {
    it('paginates the active catalog with cursors and derives every descriptor', async () => {
        const urls: string[] = [];
        let call = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                urls.push(String(url));
                call += 1;
                if (call === 1) {
                    return new Response(
                        JSON.stringify({
                            models: [kontextFixture()],
                            next_cursor: 'cursor-2',
                            has_more: true,
                        }),
                        { status: 200 },
                    );
                }
                return new Response(
                    JSON.stringify({ models: [klingVideoFixture()], has_more: false }),
                    { status: 200 },
                );
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.descriptors.map((d) => d.id)).to.deep.equal([
            'fal-ai/flux-pro/kontext',
            'fal-ai/kling-video/v2.1/master/image-to-video',
        ]);
        expect(urls).to.have.lengthOf(2);
        expect(urls[0]).to.include('expand=openapi-3.0');
        expect(urls[0]).to.include('status=active');
        expect(urls[0]).to.include('limit=10');
        expect(urls[1]).to.include('limit=10');
        expect(urls[1]).to.include('cursor=cursor-2');
    });

    it('skips entries without a derivable schema and continues pagination', async () => {
        const urls: string[] = [];
        let call = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async (url: string | URL | Request) => {
                urls.push(String(url));
                call += 1;
                if (call === 1) {
                    return new Response(
                        JSON.stringify({
                            models: [
                                kontextFixture(),
                                { endpoint_id: 'fal-ai/broken-model', metadata: { category: 'text-to-image' } },
                            ],
                            next_cursor: 'cursor-2',
                            has_more: true,
                        }),
                        { status: 200 },
                    );
                }
                return new Response(
                    JSON.stringify({ models: [klingVideoFixture()], has_more: false }),
                    { status: 200 },
                );
            }) as typeof fetch,
        });

        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.descriptors.map((d) => d.id)).to.deep.equal([
            'fal-ai/flux-pro/kontext',
            'fal-ai/kling-video/v2.1/master/image-to-video',
        ]);
        expect(urls).to.have.lengthOf(2);
        expect(urls[1]).to.include('cursor=cursor-2');
    });

    it('fails with catalog_missing_schema when no entry is derivable', async () => {
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                new Response(
                    JSON.stringify({
                        models: [
                            { endpoint_id: 'fal-ai/broken-one', metadata: { category: 'text-to-image' } },
                            { endpoint_id: 'fal-ai/broken-two', metadata: { category: 'text-to-image' } },
                        ],
                        has_more: false,
                    }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(502);
        expect(result.reason).to.equal('catalog_missing_schema');
    });

    it('returns the skipped count for entries without a derivable schema', async () => {
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                new Response(
                    JSON.stringify({
                        models: [
                            kontextFixture(),
                            { endpoint_id: 'fal-ai/broken-model', metadata: { category: 'text-to-image' } },
                            klingVideoFixture(),
                        ],
                        has_more: false,
                    }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.skippedCount).to.equal(1);
        expect(result.descriptors).to.have.lengthOf(2);
        expect(result.descriptors.map((d) => d.id)).to.deep.equal([
            'fal-ai/flux-pro/kontext',
            'fal-ai/kling-video/v2.1/master/image-to-video',
        ]);
    });

    it('returns a skipped count of zero for a clean crawl', async () => {
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                new Response(
                    JSON.stringify({ models: [kontextFixture()], has_more: false }),
                    { status: 200 },
                )) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.skippedCount).to.equal(0);
        expect(result.descriptors).to.have.lengthOf(1);
    });

    it('fails closed on an empty first catalog page', async () => {
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                new Response(JSON.stringify({ models: [] }), { status: 200 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('catalog_malformed_payload');
    });

    it('fails closed without fetching when the api key is unset', async () => {
        let calls = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: undefined,
            upstreamFetch: (async () => {
                calls += 1;
                return new Response(JSON.stringify({ models: [] }), { status: 200 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('catalog_not_configured');
        expect(calls).to.equal(0);
    });

    it('sanitizes NaN and Infinity maxRetries to the finite default so the retry loop terminates', async () => {
        for (const maxRetries of [NaN, Infinity]) {
            let calls = 0;
            const result = await fetchAllFalModelDescriptors({
                apiKey: FAL_SERVER_KEY,
                maxRetries,
                sleep: async () => undefined,
                upstreamFetch: (async () => {
                    calls += 1;
                    return new Response('boom', { status: 503 });
                }) as typeof fetch,
            });
            expect(result.kind, String(maxRetries)).to.equal('error');
            if (result.kind !== 'error') return;
            expect(result.reason, String(maxRetries)).to.equal('catalog_upstream_error');
            // Default is 2 retries: 1 initial attempt + 2 retries.
            expect(calls, String(maxRetries)).to.equal(3);
        }
    });

    it('caps large maxRetries at a small finite maximum', async () => {
        let calls = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            maxRetries: 999,
            sleep: async () => undefined,
            upstreamFetch: (async () => {
                calls += 1;
                return new Response('boom', { status: 503 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        // Capped at 5 retries: 1 initial attempt + 5 retries.
        expect(calls).to.equal(6);
    });

    it('retries any upstream.json() rejection, not only SyntaxError', async () => {
        let calls = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            maxRetries: 2,
            sleep: async () => undefined,
            upstreamFetch: (async () => {
                calls += 1;
                if (calls === 1) {
                    return {
                        status: 200,
                        headers: new Headers(),
                        body: null,
                        json: async () => {
                            throw new TypeError('stream exploded');
                        },
                    } as unknown as Response;
                }
                return new Response(
                    JSON.stringify({ models: [kontextFixture()], has_more: false }),
                    { status: 200 },
                );
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('ok');
        if (result.kind !== 'ok') return;
        expect(result.descriptors.map((d) => d.id)).to.deep.equal(['fal-ai/flux-pro/kontext']);
        expect(calls).to.equal(2);
    });

    it('maps persistent json() rejections to catalog_invalid_json after retries', async () => {
        let calls = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            maxRetries: 1,
            sleep: async () => undefined,
            upstreamFetch: (async () => {
                calls += 1;
                return {
                    status: 200,
                    headers: new Headers(),
                    body: null,
                    json: async () => {
                        throw new TypeError('stream exploded');
                    },
                } as unknown as Response;
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.reason).to.equal('catalog_invalid_json');
        expect(calls).to.equal(2);
    });

    it('attaches a bounded upstream body snippet to the cause on an immediate 400', async () => {
        const detail = 'cursor=cursor-2 is not valid for this listing';
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                new Response(JSON.stringify({ detail }), { status: 400 })) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(400);
        expect(result.reason).to.equal('catalog_upstream_error');
        const cause = result.cause as FalCatalogUpstreamCause;
        expect(cause.status).to.equal(400);
        expect(cause.body).to.be.a('string').and.include(detail);
    });

    it('attaches the final attempt body snippet after retries are exhausted', async () => {
        let calls = 0;
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            maxRetries: 1,
            sleep: async () => undefined,
            upstreamFetch: (async () => {
                calls += 1;
                return new Response(`transient-${calls}`, { status: 503 });
            }) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(503);
        expect(result.reason).to.equal('catalog_upstream_error');
        expect(calls).to.equal(2);
        const cause = result.cause as FalCatalogUpstreamCause;
        expect(cause.status).to.equal(503);
        expect(cause.body).to.equal('transient-2');
    });

    it('still returns a clean upstream error when the error body cannot be read', async () => {
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                ({
                    status: 400,
                    headers: new Headers(),
                    body: {
                        getReader: () => ({
                            read: async () => {
                                throw new TypeError('stream exploded');
                            },
                            cancel: async () => undefined,
                            releaseLock: () => undefined,
                        }),
                    },
                }) as unknown as Response) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(400);
        expect(result.reason).to.equal('catalog_upstream_error');
        const cause = result.cause as FalCatalogUpstreamCause;
        expect(cause.status).to.equal(400);
        expect(cause.body).to.equal(undefined);
    });

    it('bounds the snippet read itself and stops before draining a large error body', async () => {
        const totalChunks = 100;
        const chunkChars = 100;
        let pulls = 0;
        let cancelled = false;
        const encoder = new TextEncoder();
        const body = new ReadableStream<Uint8Array>({
            pull(controller) {
                pulls += 1;
                if (pulls <= totalChunks) {
                    controller.enqueue(encoder.encode('a'.repeat(chunkChars)));
                } else {
                    controller.close();
                }
            },
            cancel() {
                cancelled = true;
            },
        });
        const result = await fetchAllFalModelDescriptors({
            apiKey: FAL_SERVER_KEY,
            sleep: async () => undefined,
            upstreamFetch: (async () =>
                ({ status: 400, headers: new Headers(), body }) as unknown as Response) as typeof fetch,
        });
        expect(result.kind).to.equal('error');
        if (result.kind !== 'error') return;
        expect(result.status).to.equal(400);
        expect(result.reason).to.equal('catalog_upstream_error');
        const cause = result.cause as FalCatalogUpstreamCause;
        expect(cause.status).to.equal(400);
        expect(cause.body).to.be.a('string');
        expect((cause.body as string).length).to.equal(1_000);
        expect(cause.body).to.match(/^a{1000}$/);
        // The cap is 1000 chars at 100 chars per chunk, so at most a
        // few chunks past 10 may be pulled; the stream must not be
        // drained (100 chunks available).
        expect(pulls).to.be.lessThan(totalChunks);
        expect(pulls).to.be.lessThanOrEqual(12);
        expect(cancelled).to.equal(true);
    });
});
