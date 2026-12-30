import { expect } from 'chai';
import { logger } from 'firebase-functions';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    handleEnsureInferenceKey,
    InMemoryKeyProvisioningRepository,
    KeyProvisioningDeps,
} from './keyProvisioning';
import {
    cachedTokensFromUsage,
    handleInferenceProxyRequest,
    InferenceProxyDeps,
    settleMicroUsd,
    validateCatalogRequest,
} from './inferenceProxy';
import {
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
} from './inferenceProxyContract';
import {
    createInMemoryUsageLedgerRepository,
    UsageLedgerRepository,
} from './usageLedger';
import { createUsageMeter, UsageMeter } from './usageMeter';
import { CatalogModel } from './providedRoster';
import type { OpenRouterCatalogReader } from './openRouterCatalogBuilder';
import {
    createProvidedLiveModelResolver,
    normalizeOpenRouterLiveModels,
    ProvidedLiveModelResolver,
} from './providedLiveCatalog';
import { createDefaultUpstreamKeyResolver, KeyNotProvisionedError } from './upstreamKeyResolver';
import { InMemoryUserKeySecretStore } from './userKeyStore';

const RAW_KEY = 'sk-test-raw-key-do-not-leak';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const VALID_MODEL = 'openai/gpt-5';
const PERIOD_KEY = 'm_2023-11';

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(overrides: Partial<FakeRequest> = {}) {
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
    writeHeadStatus = 0;
    writeHeadHeaders: Record<string, string> = {};
    chunks: Buffer[] = [];
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    set(name: string, value: string): void {
        this.headers[name] = value;
    }

    setHeader(name: string, value: string): void {
        this.headers[name] = value;
    }

    writeHead(status: number, headers: Record<string, string>): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    writeHook: ((chunk: Uint8Array | string) => boolean) | undefined;

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return this.writeHook ? this.writeHook(chunk) : true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    bodyText(): string {
        return Buffer.concat(this.chunks).toString('utf8');
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }

    expectNoRawKey(): void {
        expect(JSON.stringify(this.jsonBody ?? '')).to.not.include(RAW_KEY);
        expect(this.bodyText()).to.not.include(RAW_KEY);
    }
}

class CountingSecretStore extends InMemoryUserKeySecretStore {
    readonly gets: Array<{ uid: string; keyHash: string }> = [];

    override async get(uid: string, keyHash: string): Promise<string | undefined> {
        this.gets.push({ uid, keyHash });
        return super.get(uid, keyHash);
    }
}

interface FetchCall {
    url: string;
    init: { method?: string; headers?: Record<string, string>; body?: string; signal?: AbortSignal };
}

class FakeFetch {
    readonly calls: FetchCall[] = [];
    private readonly queue: Array<(init: FetchCall['init']) => Response>;

    constructor(responses: Response[] = []) {
        this.queue = responses.map((response) => () => response);
    }

    push(factory: (init: FetchCall['init']) => Response): void {
        this.queue.push(factory);
    }

    readonly fetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : (input as { url: string }).url;
        const callInit = (init ?? {}) as FetchCall['init'];
        this.calls.push({ url, init: callInit });
        const next = this.queue.shift();
        if (!next) {
            throw new Error('FakeFetch: no queued response');
        }
        return next(callInit);
    };
}

function jsonResponse(status: number, body: unknown): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': 'application/json' },
    });
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

interface Harness {
    deps: InferenceProxyDeps;
    usageEvents: InferenceUsageEvent[];
    fetch: FakeFetch;
    ledger: UsageLedgerRepository;
}

const GPT5_MODEL: CatalogModel = {
    modelId: VALID_MODEL,
    upstreamId: VALID_MODEL,
    displayName: 'OpenAI: GPT-5',
    enabled: true,
    contextLength: 400000,
    maxOutputTokens: 128000,
    capabilities: { vision: true, reasoning: true, tools: true },
    pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
};

/** Fake merged live catalog resolver (ENC-1082 / ENC-1144). */
function fakeLiveCatalog(models: CatalogModel[] = [GPT5_MODEL]): ProvidedLiveModelResolver {
    return {
        resolveLiveCatalogModel: async (_uid, modelId) => {
            const model = models.find((m) => m.modelId === modelId);
            return model ? { kind: 'found', model } : { kind: 'not_found' };
        },
    };
}

function makeDeps(
    overrides: Partial<InferenceProxyDeps> = {},
    fetchResponses: Response[] = [],
): Harness {
    const fakeFetch = new FakeFetch(fetchResponses);
    const usageEvents: InferenceUsageEvent[] = [];
    const ledger = createInMemoryUsageLedgerRepository();
    let reservationCounter = 0;
    const usageMeter: UsageMeter = createUsageMeter({
        repo: ledger,
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => 1_700_000_000_000,
        newReservationId: () => `res-${++reservationCounter}`,
    });
    const deps: InferenceProxyDeps = {
        verifyIdToken: async (token) => {
            if (token === VALID_TOKEN) {
                return { uid: 'alice' };
            }
            throw new Error('invalid token');
        },
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        upstreamKey: async () => ({ rawKey: RAW_KEY, fromCache: false }),
        upstreamFetch: fakeFetch.fetch,
        onUsage: (event) => {
            usageEvents.push(event);
        },
        usageMeter,
        providedLiveCatalog: fakeLiveCatalog(),
        nowMs: () => 1_700_000_000_000,
        ...overrides,
    };
    return { deps, usageEvents, fetch: fakeFetch, ledger };
}

function makeRequest(overrides: Partial<FakeRequest> = {}): FakeRequest {
    const req = new FakeRequest();
    req.body = { model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] };
    Object.assign(req, overrides);
    if (overrides.headers) {
        req.headers = overrides.headers;
    }
    if (overrides.body !== undefined) {
        req.body = overrides.body;
    }
    return req;
}

async function run(
    req: FakeRequest,
    deps: InferenceProxyDeps,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleInferenceProxyRequest(
        req as unknown as InferenceProxyRequestLike,
        res as unknown as InferenceProxyResponseLike,
        deps,
    );
    return res;
}

interface LedgerSettlementExpectation {
    status: string;
    inputTokens: number;
    outputTokens: number;
    reasoningTokens?: number;
    costMicroUsd: number;
    reservedMicroUsd: number;
    settledMicroUsd: number;
}

async function expectLedgerSettlement(
    ledger: UsageLedgerRepository,
    expected: LedgerSettlementExpectation,
): Promise<void> {
    expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
    const entry = await ledger.getEntry('alice', PERIOD_KEY, 'res-1');
    expect(entry).to.not.equal(undefined);
    expect(entry).to.deep.include({
        kind: 'tokens',
        model: VALID_MODEL,
        inputTokens: expected.inputTokens,
        outputTokens: expected.outputTokens,
        ...(expected.reasoningTokens !== undefined
            ? { reasoningTokens: expected.reasoningTokens }
            : {}),
        costMicroUsd: expected.costMicroUsd,
        reservedMicroUsd: expected.reservedMicroUsd,
        status: expected.status,
        reservationId: 'res-1',
    });
    const summary = await ledger.getSummary('alice', PERIOD_KEY);
    expect(summary?.settledTokensMicroUsd).to.equal(expected.settledMicroUsd);
    expect(summary?.reservedTokensMicroUsd).to.equal(0);
}

async function waitFor(condition: () => boolean): Promise<void> {
    for (let i = 0; i < 100; i++) {
        if (condition()) {
            return;
        }
        await new Promise((resolve) => setImmediate(resolve));
    }
    throw new Error('waitFor timed out');
}

describe('inferenceProxy (ENC-740)', () => {
    describe('gates', () => {
        it('rejects non-POST with 405 method_not_allowed before auth and never fetches', async () => {
            const { deps, fetch, usageEvents } = makeDeps();
            const res = await run(
                makeRequest({ method: 'GET', headers: {} }),
                deps,
            );
            expect(res.statusCode).to.equal(405);
            expect(res.errorBody().error.code).to.equal('method_not_allowed');
            expect(fetch.calls).to.have.lengthOf(0);
            expect(usageEvents).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects missing Bearer token with 401 unauthenticated', async () => {
            const { deps, fetch } = makeDeps();
            const res = await run(makeRequest({ headers: {} }), deps);
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects a bad ID token with 401 unauthenticated', async () => {
            const { deps, fetch } = makeDeps();
            const res = await run(
                makeRequest({ headers: { authorization: 'Bearer ' + 'bad-token' } }),
                deps,
            );
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects a revoked ID token with 401 unauthenticated (ENC-1041)', async () => {
            const { deps, fetch } = makeDeps({
                verifyIdToken: async () => {
                    throw codedError('auth/id-token-revoked');
                },
            });
            const res = await run(
                makeRequest({ headers: { authorization: 'Bearer ' + 'revoked-token' } }),
                deps,
            );
            expect(res.statusCode).to.equal(401);
            expect(res.errorBody().error.code).to.equal('unauthenticated');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('logs gate rejection reason and authErrorCode on 401 (ENC-1327)', async () => {
            const logged: Array<{ msg: unknown; meta: Record<string, unknown> }> = [];
            const origWarn = logger.warn;
            (logger as { warn: typeof logger.warn }).warn = ((
                msg: unknown,
                meta: Record<string, unknown>,
            ) => {
                logged.push({ msg, meta });
            }) as typeof logger.warn;
            try {
                const missing = makeDeps();
                const missingRes = await run(makeRequest({ headers: {} }), missing.deps);
                expect(missingRes.statusCode).to.equal(401);
                const revoked = makeDeps({
                    verifyIdToken: async () => {
                        throw codedError('auth/id-token-revoked');
                    },
                });
                const revokedRes = await run(
                    makeRequest({ headers: { authorization: 'Bearer ' + 'revoked-token' } }),
                    revoked.deps,
                );
                expect(revokedRes.statusCode).to.equal(401);
            } finally {
                (logger as { warn: typeof logger.warn }).warn = origWarn;
            }
            const gateLogs = logged.filter((entry) => entry.msg === 'inference proxy: gate rejected');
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
                authErrorCode: 'auth/id-token-revoked',
            });
            expect(JSON.stringify(gateLogs)).to.not.include('revoked-token');
        });

        it('rejects unentitled callers with 403 entitlement_required', async () => {
            const { deps, fetch } = makeDeps({
                assertEntitled: async () => {
                    throw codedError('permission-denied');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('entitlement_required');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects rate-limited callers with 429 rate_limited', async () => {
            const { deps, fetch } = makeDeps({
                rateLimiter: {
                    assertAndRecord: async () => {
                        throw codedError('resource-exhausted');
                    },
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(429);
            expect(res.errorBody().error.code).to.equal('rate_limited');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });
    });

    describe('request validation', () => {
        it('rejects invalid JSON with 400 invalid_request', async () => {
            const { deps, fetch } = makeDeps();
            const res = await run(makeRequest({ body: '{not json' }), deps);
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects a missing model with 400 invalid_request', async () => {
            const { deps, fetch } = makeDeps();
            const res = await run(
                makeRequest({ body: { messages: [{ role: 'user', content: 'hi' }] } }),
                deps,
            );
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('rejects a non-catalog model with 400 provided_model_not_found', async () => {
            const { deps, fetch } = makeDeps();
            const res = await run(
                makeRequest({
                    body: {
                        model: 'foo/bar-not-in-catalog',
                        messages: [{ role: 'user', content: 'hi' }],
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('unavailable live catalog is a 502 provided_upstream_error (ENC-1144)', async () => {
            const { deps, fetch } = makeDeps({
                providedLiveCatalog: {
                    resolveLiveCatalogModel: async () => ({ kind: 'unavailable' }),
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('provided_upstream_error');
            expect(fetch.calls).to.have.lengthOf(0);
        });

        it('absent live catalog resolver with a valid body is a 502 provided_upstream_error (ENC-1144)', async () => {
            const result = await validateCatalogRequest(
                { model: VALID_MODEL, messages: [{ role: 'user', content: 'hi' }] },
                undefined,
            );
            expect(result).to.deep.include({ ok: false, status: 502, code: 'provided_upstream_error' });
        });

        it('rewrites the upstream body model to the live catalog upstreamId', async () => {
            const upstreamBody = { id: 'x', choices: [], usage: { prompt_tokens: 1, completion_tokens: 1 } };
            const { deps, fetch } = makeDeps(
                {
                    providedLiveCatalog: fakeLiveCatalog([
                        { ...GPT5_MODEL, upstreamId: 'openai/gpt-5:routed' },
                    ]),
                },
                [jsonResponse(200, upstreamBody)],
            );
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<string, unknown>;
            expect(sentBody.model).to.equal('openai/gpt-5:routed');
        });

        it('rejects unprovisioned keys with 403 provided_key_not_provisioned when lazy provisioner is not wired', async () => {
            const { deps, fetch } = makeDeps({
                upstreamKey: async () => {
                    throw new KeyNotProvisionedError();
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('provided_key_not_provisioned');
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('lazily provisions a missing key via ensureInferenceKey and completes the request (ENC-1144)', async () => {
            const repo = new InMemoryKeyProvisioningRepository();
            const secretStore = new InMemoryUserKeySecretStore();
            const mintedNames: string[] = [];
            const provisioningDeps: KeyProvisioningDeps = {
                management: {
                    createKey: async ({ name, limitUsd }) => {
                        mintedNames.push(name);
                        return { hash: 'hash-new', rawKey: RAW_KEY, name, limitUsd, disabled: false };
                    },
                    getKeyInfo: async () => {
                        throw new Error('unused');
                    },
                    updateKey: async () => undefined,
                    deleteKey: async () => undefined,
                    listKeys: async () => [],
                },
                secretStore,
                repo,
                getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
                nowMs: () => 1_700_000_000_000,
                newClaimToken: () => 'claim-1',
            };
            const { deps, fetch } = makeDeps(
                {
                    upstreamKey: createDefaultUpstreamKeyResolver({ repo, secretStore }),
                    ensureInferenceKey: async (uid) => {
                        await handleEnsureInferenceKey(uid, provisioningDeps);
                    },
                },
                [jsonResponse(200, { id: 'ok', choices: [], usage: { prompt_tokens: 2, completion_tokens: 3 } })],
            );
            const res = await run(makeRequest(), deps);

            expect(res.statusCode).to.equal(200);
            expect(mintedNames).to.deep.equal(['enclave-alice']);
            expect(await repo.get('alice')).to.deep.include({ status: 'active', keyHash: 'hash-new' });
            expect(fetch.calls).to.have.lengthOf(1);
            expect(fetch.calls[0].init.headers?.Authorization).to.equal(`Bearer ${RAW_KEY}`);
            res.expectNoRawKey();
        });

        it('does not call ensureInferenceKey when a key is already provisioned (ENC-1144)', async () => {
            let provisionCalls = 0;
            const { deps } = makeDeps(
                {
                    ensureInferenceKey: async () => {
                        provisionCalls += 1;
                    },
                },
                [jsonResponse(200, { id: 'ok', choices: [], usage: { prompt_tokens: 1, completion_tokens: 1 } })],
            );
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            expect(provisionCalls).to.equal(0);
        });

        it('releases hold and returns 403 provided_key_not_provisioned when lazy provisioning contends (aborted)', async () => {
            const { deps, fetch, ledger } = makeDeps({
                upstreamKey: async () => {
                    throw new KeyNotProvisionedError();
                },
                ensureInferenceKey: async () => {
                    throw codedError('aborted');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('provided_key_not_provisioned');
            expect(fetch.calls).to.have.lengthOf(0);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('releases hold and returns 500 internal when lazy provisioning fails', async () => {
            const { deps, fetch, ledger } = makeDeps({
                upstreamKey: async () => {
                    throw new KeyNotProvisionedError();
                },
                ensureInferenceKey: async () => {
                    throw codedError('internal');
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(500);
            expect(res.errorBody().error.code).to.equal('internal');
            expect(fetch.calls).to.have.lengthOf(0);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });
    });

    describe('upstream forwarding', () => {
        it('passes through upstream 402 with provided_upstream_error and fires no usage event', async () => {
            const { deps, fetch, usageEvents } = makeDeps({}, [
                jsonResponse(402, {
                    error: { message: 'Insufficient credits', type: 'insufficient_credits' },
                }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(402);
            expect(res.jsonBody).to.deep.equal({
                error: { code: 'provided_upstream_error', message: 'Insufficient credits' },
            });
            expect(fetch.calls).to.have.lengthOf(1);
            expect(usageEvents).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        async function captureWarnLogs<T>(
            fn: (logged: Array<{ msg: unknown; meta: Record<string, unknown> }>) => Promise<T>,
        ): Promise<T> {
            const logged: Array<{ msg: unknown; meta: Record<string, unknown> }> = [];
            const origWarn = logger.warn;
            (logger as { warn: typeof logger.warn }).warn = ((
                msg: unknown,
                meta: Record<string, unknown>,
            ) => {
                logged.push({ msg, meta });
            }) as typeof logger.warn;
            try {
                return await fn(logged);
            } finally {
                (logger as { warn: typeof logger.warn }).warn = origWarn;
            }
        }

        it('maps upstream 404 to provided_model_not_found and logs bounded redacted body excerpt with providerRouting (ENC-1145)', async () => {
            await captureWarnLogs(async (logged) => {
                const longBody = JSON.stringify({
                    error: { message: `No endpoints found matching policy key=${RAW_KEY} ${'y'.repeat(700)}` },
                });
                const { deps, usageEvents } = makeDeps({}, [
                    new Response(longBody, {
                        status: 404,
                        headers: { 'Content-Type': 'application/json' },
                    }),
                ]);
                const res = await run(
                    makeRequest({
                        body: {
                            model: VALID_MODEL,
                            messages: [{ role: 'user', content: 'hi' }],
                            provider: { data_collection: 'deny' },
                        },
                    }),
                    deps,
                );
                expect(res.statusCode).to.equal(404);
                expect(res.errorBody().error.code).to.equal('provided_model_not_found');
                expect(usageEvents).to.have.lengthOf(0);
                const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
                expect(upstreamLog).to.not.equal(undefined);
                expect(upstreamLog?.meta.branch).to.equal('provided');
                expect(upstreamLog?.meta.code).to.equal('provided_model_not_found');
                expect(upstreamLog?.meta.status).to.equal(404);
                expect(upstreamLog?.meta.upstreamModel).to.equal(VALID_MODEL);
                expect(upstreamLog?.meta.providerRouting).to.deep.equal({ data_collection: 'deny' });
                const excerpt = String(upstreamLog?.meta.upstreamBody ?? '');
                expect(excerpt).to.not.include(RAW_KEY);
                expect(excerpt).to.include('[redacted]');
                expect(excerpt).to.include('…[truncated:');
                res.expectNoRawKey();
            });
        });

        it('maps upstream 429 with provider_error_code rate_limited to rate_limited, forwards Retry-After, and logs rate_limited (ENC-1190)', async () => {
            await captureWarnLogs(async (logged) => {
                const { deps, usageEvents, ledger } = makeDeps({}, [
                    new Response(
                        JSON.stringify({
                            error: {
                                message: 'Provider returned error',
                                code: 429,
                                metadata: {
                                    raw: `${VALID_MODEL} is temporarily rate-limited upstream. Please retry shortly.`,
                                    provider_name: 'PrimeIntellect',
                                    is_byok: false,
                                    provider_error_code: 'rate_limited',
                                    limit_source: 'upstream_provider_shared_pool',
                                },
                            },
                        }),
                        {
                            status: 429,
                            headers: { 'Content-Type': 'application/json', 'Retry-After': '17' },
                        },
                    ),
                ]);
                const res = await run(makeRequest(), deps);
                expect(res.statusCode).to.equal(429);
                expect(res.errorBody().error.code).to.equal('rate_limited');
                expect(res.headers['Retry-After']).to.equal('17');
                expect(usageEvents).to.have.lengthOf(0);
                expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
                const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
                expect(upstreamLog).to.not.equal(undefined);
                expect(upstreamLog?.meta.branch).to.equal('provided');
                expect(upstreamLog?.meta.code).to.equal('rate_limited');
                expect(upstreamLog?.meta.status).to.equal(429);
                res.expectNoRawKey();
            });
        });

        it('keeps generic provided_upstream_error for a 429 whose provider_error_code is not rate_limited (ENC-1190)', async () => {
            const { deps, usageEvents } = makeDeps({}, [
                new Response(
                    JSON.stringify({
                        error: {
                            message: 'Provider returned error',
                            code: 429,
                            metadata: { provider_error_code: 'overloaded' },
                        },
                    }),
                    { status: 429, headers: { 'Content-Type': 'application/json' } },
                ),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(429);
            expect(res.errorBody().error.code).to.equal('provided_upstream_error');
            expect(res.headers['Retry-After']).to.equal(undefined);
            expect(usageEvents).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('redacts both initial and refreshed keys plus masked token and email patterns on retry failure (ENC-1145)', async () => {
            const staleKey = 'stale-initial-key-value';
            const freshKey = 'fresh-rotated-key-value';
            const maskedKey = 'sk-proj-abcd****wxyz';
            const email = 'user@example.com';
            await captureWarnLogs(async (logged) => {
                const { deps } = makeDeps(
                    {
                        upstreamKey: async (_uid, options) => ({
                            rawKey: options?.forceRefresh ? freshKey : staleKey,
                            fromCache: !options?.forceRefresh,
                        }),
                    },
                    [
                        jsonResponse(401, { error: { message: 'stale' } }),
                        jsonResponse(400, {
                            error: {
                                message: `bad ${staleKey} ${freshKey} ${maskedKey} ${email}`,
                            },
                        }),
                    ],
                );
                const res = await run(makeRequest(), deps);
                expect(res.statusCode).to.equal(400);
                expect(res.errorBody().error.code).to.equal('provided_upstream_error');
                const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
                expect(upstreamLog).to.not.equal(undefined);
                // ENC-1306: routing is always set server-side, so the
                // log carries the catalog decision even with no caller provider.
                expect(upstreamLog?.meta.providerRouting).to.deep.equal({ data_collection: 'deny' });
                const combined = `${String(upstreamLog?.meta.upstreamBody ?? '')} ${res.errorBody().error.message}`;
                for (const sensitive of [staleKey, freshKey, maskedKey, email]) {
                    expect(combined).to.not.include(sensitive);
                }
            });
        });

        it('normalizes a non-JSON upstream error body to the generic message', async () => {
            const { deps, usageEvents } = makeDeps({}, [
                new Response('Bad Gateway', { status: 502 }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(502);
            expect(res.errorBody()).to.deep.equal({
                error: { code: 'provided_upstream_error', message: 'Upstream provider error.' },
            });
            expect(usageEvents).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('forwards a non-streaming success and fires onUsage once with parsed usage', async () => {
            const upstreamBody = {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'hello' } }],
                usage: { prompt_tokens: 11, completion_tokens: 7, total_tokens: 18, cost: 0.0012 },
            };
            const { deps, fetch, usageEvents } = makeDeps({}, [jsonResponse(200, upstreamBody)]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            expect(res.jsonBody).to.deep.equal(upstreamBody);
            expect(fetch.calls).to.have.lengthOf(1);
            expect(fetch.calls[0].url).to.equal(
                'https://openrouter.ai/api/v1/chat/completions',
            );
            expect(fetch.calls[0].init.method).to.equal('POST');
            expect(fetch.calls[0].init.headers?.Authorization).to.equal(`Bearer ${RAW_KEY}`);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<string, unknown>;
            expect(sentBody.model).to.equal(VALID_MODEL);
            expect(sentBody.stream).to.equal(false);
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].uid).to.equal('alice');
            expect(usageEvents[0].model).to.equal(VALID_MODEL);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.deep.equal(upstreamBody.usage);
            res.expectNoRawKey();
        });

        it('always strips caller-supplied models and unknown provider keys (ENC-1077)', async () => {
            const upstreamBody = {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'hello' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
            };
            const { deps, fetch } = makeDeps({}, [jsonResponse(200, upstreamBody)]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        models: ['some/non-catalog-model'],
                        provider: { unknown_key: 'dropped', max_price: { prompt: 1 } },
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<
                string,
                unknown
            >;
            expect(sentBody).to.not.have.property('models');
            // ENC-1306: the catalog decision always sets data_collection;
            // an unflagged model routes deny even with no caller provider.
            expect(sentBody.provider).to.deep.equal({ data_collection: 'deny' });
            expect(sentBody.model).to.equal(VALID_MODEL);
        });

        it('rejects malformed known provider routing or privacy fields with 400 (ENC-1077)', async () => {
            const badProviders: unknown[] = [
                'openai',
                { order: ['amazon/../evil'] },
                { only: ['a//b'] },
                { only: [] },
                { order: ['bad slug with spaces'] },
                { data_collection: 'DENY' },
                { zdr: 'true' },
                { allow_fallbacks: 'yes' },
                { sort: 'random' },
            ];
            for (const provider of badProviders) {
                const { deps, fetch } = makeDeps({}, []);
                const res = await run(
                    makeRequest({
                        body: {
                            model: VALID_MODEL,
                            messages: [{ role: 'user', content: 'hi' }],
                            provider,
                        },
                    }),
                    deps,
                );
                expect(res.statusCode, JSON.stringify(provider)).to.equal(400);
                expect(res.errorBody().error.code).to.equal('invalid_request');
                expect(fetch.calls).to.have.lengthOf(0);
            }
        });

        it('forwards allowlisted pinned provider routing with data_collection deny and drops models (ENC-1077)', async () => {
            const upstreamBody = {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'hello' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
            };
            const { deps, fetch } = makeDeps({}, [jsonResponse(200, upstreamBody)]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        models: ['evil/fallback'],
                        provider: {
                            order: ['amazon-bedrock/eu-west-1', 'Amazon-Bedrock/EU-West-1'],
                            only: ['amazon-bedrock/eu-west-1'],
                            allow_fallbacks: false,
                            data_collection: 'deny',
                            max_price: { prompt: 0.01 },
                        },
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<
                string,
                unknown
            >;
            expect(sentBody).to.not.have.property('models');
            expect(sentBody.provider).to.deep.equal({
                order: ['amazon-bedrock/eu-west-1'],
                only: ['amazon-bedrock/eu-west-1'],
                allow_fallbacks: false,
                data_collection: 'deny',
            });
        });

        it('forwards data_collection deny, zdr, require_parameters, and sort (ENC-1077)', async () => {
            const upstreamBody = {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'hello' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
            };
            const { deps, fetch } = makeDeps({}, [jsonResponse(200, upstreamBody)]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        provider: {
                            allow_fallbacks: true,
                            require_parameters: true,
                            data_collection: 'deny',
                            zdr: true,
                            sort: 'price',
                        },
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<
                string,
                unknown
            >;
            expect(sentBody.provider).to.deep.equal({
                allow_fallbacks: true,
                require_parameters: true,
                data_collection: 'deny',
                zdr: true,
                sort: 'price',
            });
        });

        // ENC-1306: synthetic fixture — the flag, not the model name,
        // drives allow routing; a caller-sent deny cannot override it.
        const FLAGGED_MODEL: CatalogModel = {
            ...GPT5_MODEL,
            modelId: 'synthetic/alpha:free',
            upstreamId: 'synthetic/alpha:free',
            requiresDataCollection: true,
            pricing: { promptUsdPerMillion: 0, completionUsdPerMillion: 0 },
        };

        const okUpstream = () =>
            jsonResponse(200, {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'hello' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
            });

        it('routes a flagged model with data_collection allow, overriding caller deny (ENC-1306)', async () => {
            const { deps, fetch } = makeDeps(
                { providedLiveCatalog: fakeLiveCatalog([FLAGGED_MODEL]) },
                [okUpstream()],
            );
            const res = await run(
                makeRequest({
                    body: {
                        model: FLAGGED_MODEL.modelId,
                        messages: [{ role: 'user', content: 'hi' }],
                        provider: { data_collection: 'deny', sort: 'price' },
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<string, unknown>;
            expect(sentBody.provider).to.deep.equal({ sort: 'price', data_collection: 'allow' });
        });

        it('routes an unflagged model with data_collection deny, overriding caller allow (ENC-1306)', async () => {
            const { deps, fetch } = makeDeps({}, [okUpstream()]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        provider: { data_collection: 'allow' },
                    },
                }),
                deps,
            );
            expect(res.statusCode).to.equal(200);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as Record<string, unknown>;
            expect(sentBody.provider).to.deep.equal({ data_collection: 'deny' });
        });

        it('fires onUsage once (completed, no usage) on a non-streaming 200 with invalid JSON', async () => {
            const { deps, usageEvents } = makeDeps({}, [
                new Response('not json', { status: 200 }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(500);
            expect(res.errorBody().error.code).to.equal('internal');
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.equal(undefined);
        });

        it('fires onUsage once (aborted, no usage) when a non-streaming 200 body read fails after disconnect', async () => {
            const encoder = new TextEncoder();
            let streamController: ReadableStreamDefaultController<Uint8Array> | undefined;
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    streamController = controller;
                    controller.enqueue(encoder.encode('{"id":"partial"'));
                },
            });
            const { deps, fetch, usageEvents } = makeDeps({}, []);
            fetch.push((init) => {
                init.signal?.addEventListener('abort', () => {
                    streamController?.error(new Error('aborted'));
                });
                return new Response(stream, { status: 200 });
            });
            const res = new FakeResponse();
            const pending = handleInferenceProxyRequest(
                makeRequest() as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            await waitFor(() => fetch.calls.length === 1);
            res.emit('close');
            await pending;
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('aborted');
            expect(usageEvents[0].usage).to.equal(undefined);
            expect(res.jsonBody).to.equal(undefined);
        });

        it('fires onUsage once (aborted, no usage) and returns 500 when a non-streaming 200 body read fails while connected', async () => {
            const stream = new ReadableStream<Uint8Array>({
                pull(controller) {
                    controller.error(new Error('upstream read broke'));
                },
            });
            const { deps, usageEvents } = makeDeps({}, [new Response(stream, { status: 200 })]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(500);
            expect(res.errorBody().error.code).to.equal('internal');
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('aborted');
            expect(usageEvents[0].usage).to.equal(undefined);
        });
    });

    describe('streaming', () => {
        function toolChunk(delta: Record<string, unknown>, finishReason: string | null) {
            return {
                choices: [{ index: 0, delta, finish_reason: finishReason }],
                usage: null,
            };
        }

        function sseStream(parts: string[]): ReadableStream<Uint8Array> {
            const encoder = new TextEncoder();
            return new ReadableStream<Uint8Array>({
                start(controller) {
                    for (const part of parts) {
                        controller.enqueue(encoder.encode(part));
                    }
                    controller.close();
                },
            });
        }

        it('forwards every chunk byte-identically, captures terminal usage, fires onUsage once (completed)', async () => {
            const usage = { prompt_tokens: 5, completion_tokens: 3, total_tokens: 8, cost: 0.0004 };
            const sseText =
                'data: {"choices":[{"delta":{"content":"he"}}]}\n\n' +
                'data: {"choices":[{"delta":{"content":"llo"}}],"usage":null}\n\n' +
                `data: {"choices":[],"usage":${JSON.stringify(usage)}}\n\n` +
                'data: [DONE]\n\n';
            // Split mid-line across chunks to exercise the rolling buffer.
            const parts = [sseText.slice(0, 23), sseText.slice(23, 71), sseText.slice(71)];
            const response = new Response(sseStream(parts), { status: 200 });
            const { deps, fetch, usageEvents } = makeDeps({}, [response]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        stream: true,
                        stream_options: { trace_id: 'caller-kept' },
                    },
                }),
                deps,
            );
            expect(res.writeHeadStatus).to.equal(200);
            expect(res.writeHeadHeaders['Content-Type']).to.equal('text/event-stream');
            expect(res.writeHeadHeaders['Cache-Control']).to.equal('no-cache');
            expect(res.bodyText()).to.equal(sseText);
            expect(res.ended).to.equal(true);
            const sentBody = JSON.parse(fetch.calls[0].init.body ?? '{}') as {
                stream?: unknown;
                stream_options?: Record<string, unknown>;
            };
            expect(sentBody.stream).to.equal(true);
            expect(sentBody.stream_options).to.deep.equal({
                trace_id: 'caller-kept',
                include_usage: true,
            });
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.deep.equal(usage);
        });

        it('forwards tool_call deltas byte-identically and settles from terminal usage (ENC-1150)', async () => {
            const usage = {
                prompt_tokens: 9,
                completion_tokens: 4,
                total_tokens: 13,
                cost: 0.0006,
                completion_tokens_details: { reasoning_tokens: 2 },
            };
            const toolCallId = 'call_abc123';
            const upstreamChunks = [
                toolChunk(
                    {
                        role: 'assistant',
                        content: null,
                        tool_calls: [
                            {
                                index: 0,
                                id: toolCallId,
                                type: 'function',
                                function: { name: 'get_weather', arguments: '' },
                            },
                        ],
                    },
                    null,
                ),
                toolChunk(
                    { tool_calls: [{ index: 0, function: { arguments: '{"city":' } }] },
                    null,
                ),
                toolChunk(
                    {
                        tool_calls: [
                            { index: 0, function: { arguments: '"San Francisco"}' } },
                        ],
                    },
                    null,
                ),
                toolChunk({}, 'tool_calls'),
                { choices: [], usage },
            ];
            const sseText =
                upstreamChunks.map((chunk) => `data: ${JSON.stringify(chunk)}\n\n`).join('') +
                'data: [DONE]\n\n';
            // Split mid-line across chunks to exercise the rolling buffer,
            // as in the content-delta byte-identical test above.
            const parts = [sseText.slice(0, 41), sseText.slice(41, 173), sseText.slice(173)];
            const response = new Response(sseStream(parts), { status: 200 });
            const { deps, ledger, usageEvents } = makeDeps({}, [response]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'weather in San Francisco?' }],
                        stream: true,
                        tools: [
                            {
                                type: 'function',
                                function: {
                                    name: 'get_weather',
                                    description: 'Get the current weather for a city.',
                                    parameters: {
                                        type: 'object',
                                        properties: { city: { type: 'string' } },
                                        required: ['city'],
                                    },
                                },
                            },
                        ],
                    },
                }),
                deps,
            );
            // (a) Client receives byte-identical tool_call chunks.
            expect(res.bodyText()).to.equal(sseText);
            expect(res.ended).to.equal(true);
            type ToolCallDelta = {
                index: number;
                id?: string;
                type?: string;
                function?: { name?: string; arguments?: string };
            };
            const receivedLines = res
                .bodyText()
                .split('\n')
                .filter((line) => line.startsWith('data: '));
            expect(receivedLines[receivedLines.length - 1]).to.equal('data: [DONE]');
            const parsed = receivedLines
                .slice(0, -1)
                .map((line) => JSON.parse(line.slice('data: '.length))) as Array<{
                choices?: Array<{ delta?: { tool_calls?: ToolCallDelta[] }; finish_reason?: string | null }>;
            }>;
            const toolDeltas = parsed.flatMap(
                (chunk) => chunk.choices?.flatMap((choice) => choice.delta?.tool_calls ?? []) ?? [],
            );
            expect(toolDeltas).to.deep.equal([
                {
                    index: 0,
                    id: toolCallId,
                    type: 'function',
                    function: { name: 'get_weather', arguments: '' },
                },
                { index: 0, function: { arguments: '{"city":' } },
                { index: 0, function: { arguments: '"San Francisco"}' } },
            ]);
            const assembledArguments = toolDeltas
                .map((delta) => delta.function?.arguments ?? '')
                .join('');
            expect(assembledArguments).to.equal('{"city":"San Francisco"}');
            expect(JSON.parse(assembledArguments)).to.deep.equal({ city: 'San Francisco' });
            expect(parsed[3].choices?.[0].finish_reason).to.equal('tool_calls');
            // (b) Settlement uses the terminal usage cost/tokens exactly
            // like the happy-path streaming settle test.
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.deep.equal(usage);
            // Reserved estimate: prompt est. 64 tokens (message + tools JSON)
            // -> ceil(1.25 * (64*1.25 + 16384*10)) = 204900.
            await expectLedgerSettlement(ledger, {
                status: 'completed',
                inputTokens: 9,
                outputTokens: 4,
                reasoningTokens: 2,
                costMicroUsd: 600,
                reservedMicroUsd: 204900,
                settledMicroUsd: 600,
            });
            res.expectNoRawKey();
        });

        it('aborts upstream on client disconnect mid-stream and fires onUsage once (aborted, no usage)', async () => {
            const encoder = new TextEncoder();
            let streamController: ReadableStreamDefaultController<Uint8Array> | undefined;
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    streamController = controller;
                    controller.enqueue(
                        encoder.encode('data: {"choices":[{"delta":{"content":"he"}}],"usage":null}\n\n'),
                    );
                    // Stream stays open: the next read hangs until aborted.
                },
            });
            const { deps, fetch, usageEvents } = makeDeps({}, []);
            fetch.push((init) => {
                init.signal?.addEventListener('abort', () => {
                    streamController?.error(new Error('aborted'));
                });
                return new Response(stream, { status: 200 });
            });

            const req = makeRequest({
                body: {
                    model: VALID_MODEL,
                    messages: [{ role: 'user', content: 'hi' }],
                    stream: true,
                },
            });
            const res = new FakeResponse();
            const pending = handleInferenceProxyRequest(
                req as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            await waitFor(() => res.chunks.length === 1);
            res.emit('close');
            await pending;
            expect(fetch.calls).to.have.lengthOf(1);
            expect(fetch.calls[0].init.signal?.aborted).to.equal(true);
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('aborted');
            expect(usageEvents[0].usage).to.equal(undefined);
            expect(res.ended).to.equal(true);
        });

        it('ignores request close mid-stream: upstream completes and fires onUsage once (completed)', async () => {
            // Regression: on Gen2/Express req "close" fires when the
            // pre-parsed JSON body is consumed, so it must not abort.
            const encoder = new TextEncoder();
            const usage = { prompt_tokens: 5, completion_tokens: 3, total_tokens: 8 };
            let streamController: ReadableStreamDefaultController<Uint8Array> | undefined;
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    streamController = controller;
                    controller.enqueue(
                        encoder.encode('data: {"choices":[{"delta":{"content":"he"}}],"usage":null}\n\n'),
                    );
                },
            });
            const { deps, fetch, usageEvents } = makeDeps({}, []);
            fetch.push(() => new Response(stream, { status: 200 }));

            const req = makeRequest({
                body: {
                    model: VALID_MODEL,
                    messages: [{ role: 'user', content: 'hi' }],
                    stream: true,
                },
            });
            const res = new FakeResponse();
            const pending = handleInferenceProxyRequest(
                req as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            await waitFor(() => res.chunks.length === 1);
            req.emit('close');
            expect(fetch.calls).to.have.lengthOf(1);
            expect(fetch.calls[0].init.signal?.aborted).to.equal(false);
            streamController?.enqueue(
                encoder.encode(`data: {"choices":[],"usage":${JSON.stringify(usage)}}\n\n`),
            );
            streamController?.enqueue(encoder.encode('data: [DONE]\n\n'));
            streamController?.close();
            await pending;
            expect(fetch.calls[0].init.signal?.aborted).to.equal(false);
            expect(res.bodyText()).to.include('"content":"he"');
            expect(res.ended).to.equal(true);
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.deep.equal(usage);
        });

        it('waits for drain before reading the next chunk when write applies backpressure', async () => {
            const encoder = new TextEncoder();
            const usage = { prompt_tokens: 5, completion_tokens: 3, total_tokens: 8 };
            const firstPart = 'data: {"choices":[{"delta":{"content":"he"}}]}\n\n';
            const secondPart =
                `data: {"choices":[],"usage":${JSON.stringify(usage)}}\n\n` + 'data: [DONE]\n\n';
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    controller.enqueue(encoder.encode(firstPart));
                    controller.enqueue(encoder.encode(secondPart));
                    controller.close();
                },
            });
            const { deps, fetch, usageEvents } = makeDeps({}, []);
            fetch.push(() => new Response(stream, { status: 200 }));
            const req = makeRequest({
                body: {
                    model: VALID_MODEL,
                    messages: [{ role: 'user', content: 'hi' }],
                    stream: true,
                },
            });
            const res = new FakeResponse();
            let writeCount = 0;
            res.writeHook = () => {
                writeCount += 1;
                return writeCount > 1;
            };
            const pending = handleInferenceProxyRequest(
                req as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            await waitFor(() => res.chunks.length === 1);
            for (let i = 0; i < 5; i++) {
                await new Promise((resolve) => setImmediate(resolve));
            }
            expect(res.chunks).to.have.lengthOf(1);
            res.emit('drain');
            await pending;
            expect(res.chunks).to.have.lengthOf(2);
            expect(res.bodyText()).to.equal(firstPart + secondPart);
            expect(res.ended).to.equal(true);
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(usageEvents[0].usage).to.deep.equal(usage);
        });

        it('treats a mid-flight upstream stream error as aborted with usage captured so far', async () => {
            const encoder = new TextEncoder();
            const usage = { prompt_tokens: 2, completion_tokens: 1, total_tokens: 3 };
            const firstChunk = `data: {"choices":[],"usage":${JSON.stringify(usage)}}\n\n`;
            let pulls = 0;
            const stream = new ReadableStream<Uint8Array>({
                pull(controller) {
                    pulls += 1;
                    if (pulls === 1) {
                        controller.enqueue(encoder.encode(firstChunk));
                    } else {
                        controller.error(new Error('upstream stream broke'));
                    }
                },
            });
            const { deps, ledger, usageEvents } = makeDeps({}, [
                new Response(stream, { status: 200 }),
            ]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        stream: true,
                    },
                }),
                deps,
            );
            // Intended OpenRouter-shaped passthrough contract: on a
            // mid-stream upstream failure the proxy ends the response
            // (clean EOF) without synthesizing an SSE error event or a
            // [DONE] frame; clients treat EOF-before-finish as
            // stream-ended.
            expect(res.ended).to.equal(true);
            expect(res.bodyText()).to.equal(firstChunk);
            expect(res.bodyText()).to.not.include('[DONE]');
            expect(res.bodyText()).to.not.include('"error"');
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('aborted');
            expect(usageEvents[0].usage).to.deep.equal(usage);
            // No numeric cost in the captured usage, so live catalog
            // resolution token-prices it: floor(2*1.25 + 1*10 + 0.5) = 13.
            await expectLedgerSettlement(ledger, {
                status: 'aborted',
                inputTokens: 2,
                outputTokens: 1,
                costMicroUsd: 13,
                reservedMicroUsd: 204802,
                settledMicroUsd: 13,
            });
        });
    });

    describe('cached-key retry', () => {
        it('evicts a cached key rejected with 401, re-resolves fresh, and retries exactly once', async () => {
            const repo = new InMemoryKeyProvisioningRepository();
            await repo.claim('alice', 'claim-token', 1_000);
            await repo.finalize('alice', 'claim-token', {
                keyHash: 'hash-1',
                limitUsd: 10,
                nowMs: 2_000,
            });
            const secretStore = new CountingSecretStore();
            await secretStore.put('alice', 'hash-1', 'sk-old-value');
            const resolver = createDefaultUpstreamKeyResolver({ repo, secretStore });
            // Prime the instance cache with the old value.
            const primed = await resolver('alice');
            expect(primed.fromCache).to.equal(false);
            expect(secretStore.gets).to.have.lengthOf(1);
            // The secret behind the same hash is replaced upstream.
            await secretStore.put('alice', 'hash-1', 'sk-fresh-value');

            const upstreamBody = {
                id: 'chatcmpl-retry',
                choices: [{ message: { role: 'assistant', content: 'ok' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
            };
            const { deps, fetch, usageEvents } = makeDeps(
                { upstreamKey: resolver },
                [
                    jsonResponse(401, { error: { message: 'Invalid API key' } }),
                    jsonResponse(200, upstreamBody),
                ],
            );
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            expect(res.jsonBody).to.deep.equal(upstreamBody);
            expect(fetch.calls).to.have.lengthOf(2);
            expect(fetch.calls[0].init.headers?.Authorization).to.equal('Bearer sk-old-value');
            expect(fetch.calls[1].init.headers?.Authorization).to.equal('Bearer sk-fresh-value');
            // The retry forced a fresh Secret Manager fetch despite the same hash.
            expect(secretStore.gets).to.have.lengthOf(2);
            expect(usageEvents).to.have.lengthOf(1);
            expect(usageEvents[0].outcome).to.equal('completed');
            expect(JSON.stringify(res.jsonBody)).to.not.include('sk-old-value');
            expect(JSON.stringify(res.jsonBody)).to.not.include('sk-fresh-value');
        });
    });

    describe('metering (ENC-741)', () => {

        it('maps allowance_exhausted to 402 with the frozen body and never fetches', async () => {
            const usageMeter: UsageMeter = {
                reserveTokens: async () => ({
                    ok: false,
                    code: 'allowance_exhausted',
                    periodKey: PERIOD_KEY,
                    period: {
                        periodKey: PERIOD_KEY,
                        allowanceMicroUsd: 0,
                        periodEndMillis: 0,
                    },
                }),
                reserveCompute: async () => {
                    throw new Error('reserveCompute must not be called');
                },
                settleUsage: async () => {
                    throw new Error('settle must not be called');
                },
                releaseUsage: async () => {
                    throw new Error('release must not be called');
                },
            };
            const { deps, fetch } = makeDeps({ usageMeter });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(402);
            expect(res.jsonBody).to.deep.equal({
                error: { code: 'allowance_exceeded', message: 'Monthly inference allowance exhausted.' },
            });
            expect(fetch.calls).to.have.lengthOf(0);
            res.expectNoRawKey();
        });

        it('reserve infra failure is 500 internal and upstream is never called', async () => {
            const usageMeter: UsageMeter = {
                reserveTokens: async () => {
                    throw new Error('firestore unavailable');
                },
                reserveCompute: async () => {
                    throw new Error('reserveCompute must not be called');
                },
                settleUsage: async () => {
                    throw new Error('settle must not be called');
                },
                releaseUsage: async () => {
                    throw new Error('release must not be called');
                },
            };
            const { deps, fetch, usageEvents } = makeDeps({ usageMeter });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(500);
            expect(res.errorBody().error.code).to.equal('internal');
            expect(fetch.calls).to.have.lengthOf(0);
            expect(usageEvents).to.have.lengthOf(0);
        });

        it('unresolved allowance fails closed at 500 before upstream', async () => {
            const ledger = createInMemoryUsageLedgerRepository();
            const usageMeter = createUsageMeter({
                repo: ledger,
                getEntitlementDocs: async () => ({ stripe: { active: true } }),
                nowMs: () => 1_700_000_000_000,
                newReservationId: () => 'res-1',
            });
            const { deps, fetch } = makeDeps({ usageMeter });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(500);
            expect(fetch.calls).to.have.lengthOf(0);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('happy streaming request settles once with terminal-chunk cost and tokens', async () => {
            const encoder = new TextEncoder();
            const usage = {
                prompt_tokens: 5,
                completion_tokens: 3,
                total_tokens: 8,
                cost: 0.0004,
                completion_tokens_details: { reasoning_tokens: 2 },
            };
            const sseText =
                'data: {"choices":[{"delta":{"content":"hi"}}]}\n\n' +
                `data: {"choices":[],"usage":${JSON.stringify(usage)}}\n\n` +
                'data: [DONE]\n\n';
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    controller.enqueue(encoder.encode(sseText));
                    controller.close();
                },
            });
            const { deps, ledger, usageEvents } = makeDeps({}, [
                new Response(stream, { status: 200 }),
            ]);
            const res = await run(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        stream: true,
                    },
                }),
                deps,
            );
            expect(res.writeHeadStatus).to.equal(200);
            expect(usageEvents).to.have.lengthOf(1);
            // Estimate for gpt-5, 'hi' (1 prompt token), reasoning cap 16384:
            // ceil(1.25 * (1*1.25 + 16384*10)) = 204802.
            await expectLedgerSettlement(ledger, {
                status: 'completed',
                inputTokens: 5,
                outputTokens: 3,
                reasoningTokens: 2,
                costMicroUsd: 400,
                reservedMicroUsd: 204802,
                settledMicroUsd: 400,
            });
        });

        it('disconnect mid-stream settles aborted at the estimate', async () => {
            const encoder = new TextEncoder();
            let streamController: ReadableStreamDefaultController<Uint8Array> | undefined;
            const stream = new ReadableStream<Uint8Array>({
                start(controller) {
                    streamController = controller;
                    controller.enqueue(
                        encoder.encode('data: {"choices":[{"delta":{"content":"he"}}]}\n\n'),
                    );
                },
            });
            const { deps, fetch, ledger } = makeDeps({}, []);
            fetch.push((init) => {
                init.signal?.addEventListener('abort', () => {
                    streamController?.error(new Error('aborted'));
                });
                return new Response(stream, { status: 200 });
            });
            const res = new FakeResponse();
            const pending = handleInferenceProxyRequest(
                makeRequest({
                    body: {
                        model: VALID_MODEL,
                        messages: [{ role: 'user', content: 'hi' }],
                        stream: true,
                    },
                }) as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            await waitFor(() => res.chunks.length === 1);
            res.emit('close');
            await pending;
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            const entry = await ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.status).to.equal('aborted');
            expect(entry?.costMicroUsd).to.equal(entry?.reservedMicroUsd);
            expect(entry?.costMicroUsd).to.be.greaterThan(0);
        });

        it('upstream 402 releases the hold with no settle', async () => {
            const { deps, ledger } = makeDeps({}, [
                jsonResponse(402, { error: { message: 'Insufficient credits' } }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(402);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            const summary = await ledger.getSummary('alice', PERIOD_KEY);
            expect(summary?.reservedTokensMicroUsd).to.equal(0);
            expect(summary?.settledTokensMicroUsd).to.equal(0);
        });

        it('KeyNotProvisionedError maps to provided_key_not_provisioned and releases the hold with no settle', async () => {
            const { deps, ledger } = makeDeps({
                upstreamKey: async () => {
                    throw new KeyNotProvisionedError();
                },
            });
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(403);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('disconnect before upstream 2xx releases the hold', async () => {
            const { deps, fetch, ledger } = makeDeps({}, []);
            const res = new FakeResponse();
            fetch.push(() => {
                res.emit('close');
                throw new Error('aborted');
            });
            await handleInferenceProxyRequest(
                makeRequest() as unknown as InferenceProxyRequestLike,
                res as unknown as InferenceProxyResponseLike,
                deps,
            );
            expect(fetch.calls).to.have.lengthOf(1);
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('completed 200 without numeric cost token-prices from the live catalog, never zero', async () => {
            const { deps, ledger } = makeDeps({}, [
                jsonResponse(200, {
                    id: 'chatcmpl-1',
                    choices: [],
                    usage: { prompt_tokens: 4, completion_tokens: 2, total_tokens: 6 },
                }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            const entry = await ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.status).to.equal('completed');
            // Live catalog pricing: 4 * 1.25 + 2 * 10 = 25 micro-USD.
            expect(entry?.costMicroUsd).to.equal(25);
            expect(entry?.costMicroUsd).to.be.greaterThan(0);
        });

        it('completed 200 without usage settles at the estimate, never zero', async () => {
            const { deps, ledger } = makeDeps({}, [
                jsonResponse(200, { id: 'chatcmpl-1', choices: [] }),
            ]);
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            const entry = await ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.status).to.equal('completed');
            expect(entry?.costMicroUsd).to.equal(entry?.reservedMicroUsd);
            expect(entry?.costMicroUsd).to.be.greaterThan(0);
        });

        it('a settle failure after bytes flowed does not fail the client response', async () => {
            const upstreamBody = {
                id: 'chatcmpl-1',
                choices: [{ message: { role: 'assistant', content: 'ok' } }],
                usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2, cost: 0.0001 },
            };
            const { deps, ledger } = makeDeps({}, [jsonResponse(200, upstreamBody)]);
            const failingMeter: UsageMeter = {
                ...deps.usageMeter,
                settleUsage: async () => {
                    throw new Error('firestore unavailable');
                },
            };
            deps.usageMeter = failingMeter;
            const res = await run(makeRequest(), deps);
            expect(res.statusCode).to.equal(200);
            expect(res.jsonBody).to.deep.equal(upstreamBody);
            // Hold remains for the reaper to convert.
            expect(await ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.not.equal(undefined);
            expect(await ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });
    });

    describe('default upstream key resolver', () => {
        async function activeRepo(): Promise<InMemoryKeyProvisioningRepository> {
            const repo = new InMemoryKeyProvisioningRepository();
            await repo.claim('alice', 'claim-token', 1_000);
            await repo.finalize('alice', 'claim-token', {
                keyHash: 'hash-1',
                limitUsd: 10,
                nowMs: 2_000,
            });
            return repo;
        }

        it('throws KeyNotProvisionedError for revoked metadata', async () => {
            const repo = await activeRepo();
            await repo.markRevoked('alice', 3_000);
            const secretStore = new CountingSecretStore();
            const resolver = createDefaultUpstreamKeyResolver({ repo, secretStore });
            let caught: unknown;
            try {
                await resolver('alice');
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(KeyNotProvisionedError);
            expect(secretStore.gets).to.have.lengthOf(0);
        });

        it('throws KeyNotProvisionedError when no metadata exists', async () => {
            const repo = new InMemoryKeyProvisioningRepository();
            const resolver = createDefaultUpstreamKeyResolver({
                repo,
                secretStore: new CountingSecretStore(),
            });
            let caught: unknown;
            try {
                await resolver('alice');
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(KeyNotProvisionedError);
        });

        it('fetches the secret by (uid, keyHash), caches by hash, and refetches on hash change', async () => {
            const repo = await activeRepo();
            const secretStore = new CountingSecretStore();
            await secretStore.put('alice', 'hash-1', 'sk-hash-1');
            await secretStore.put('alice', 'hash-2', 'sk-hash-2');
            const resolver = createDefaultUpstreamKeyResolver({ repo, secretStore });

            const first = await resolver('alice');
            expect(first).to.deep.equal({ rawKey: 'sk-hash-1', fromCache: false });
            expect(secretStore.gets).to.deep.equal([{ uid: 'alice', keyHash: 'hash-1' }]);

            const second = await resolver('alice');
            expect(second).to.deep.equal({ rawKey: 'sk-hash-1', fromCache: true });
            expect(secretStore.gets).to.have.lengthOf(1);

            await repo.updateHash('alice', 'hash-1', 'hash-2', 10, 4_000);
            const third = await resolver('alice');
            expect(third).to.deep.equal({ rawKey: 'sk-hash-2', fromCache: false });
            expect(secretStore.gets).to.deep.equal([
                { uid: 'alice', keyHash: 'hash-1' },
                { uid: 'alice', keyHash: 'hash-2' },
            ]);
        });
    });

    describe('non-curated live metering (ENC-1044)', () => {
        const LIVE_MODEL_ID = 'acme/live-model';
        const NO_CACHE_MODEL_ID = 'acme/no-cache-rate';
        const UNPRICED_MODEL_ID = 'acme/unpriced';
        const NO_PROMPT_PRICING_MODEL_ID = 'acme/no-prompt-pricing';
        const NO_COMPLETION_PRICING_MODEL_ID = 'acme/no-completion-pricing';
        const ZERO_PRICED_MODEL_ID = 'acme/zero-priced';
        const IMAGE_ONLY_MODEL_ID = 'acme/image-only';

        function livePayload(): unknown {
            return {
                data: [
                    {
                        id: LIVE_MODEL_ID,
                        name: 'Acme Live',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: {
                            prompt: '0.000003',
                            completion: '0.000015',
                            input_cache_read: '0.0000003',
                        },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: NO_CACHE_MODEL_ID,
                        name: 'Acme No Cache Rate',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: { prompt: '0.000003', completion: '0.000015' },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: UNPRICED_MODEL_ID,
                        name: 'Acme Unpriced',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: { prompt: '-1', completion: '0.000015' },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: NO_PROMPT_PRICING_MODEL_ID,
                        name: 'Acme No Prompt Pricing',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: { completion: '0.000015' },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: NO_COMPLETION_PRICING_MODEL_ID,
                        name: 'Acme No Completion Pricing',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: { prompt: '0.000003' },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: ZERO_PRICED_MODEL_ID,
                        name: 'Acme Zero Priced',
                        context_length: 128000,
                        architecture: { modality: 'text->text' },
                        pricing: {
                            prompt: '0',
                            completion: '0',
                            input_cache_read: '0',
                        },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                    {
                        id: IMAGE_ONLY_MODEL_ID,
                        name: 'Acme Image Only',
                        context_length: 128000,
                        architecture: { modality: 'image->image' },
                        pricing: {
                            prompt: '0.000003',
                            completion: '0.000015',
                            input_cache_read: '0.0000003',
                        },
                        top_provider: { max_completion_tokens: 4096 },
                    },
                ],
            };
        }

        function makeLiveResolver(
            mode: 'ok' | 'throw' = 'ok',
        ): {
            resolver: ProvidedLiveModelResolver;
            calls: () => number;
        } {
            let calls = 0;
            const reader: OpenRouterCatalogReader = {
                async getCatalog() {
                    calls += 1;
                    if (mode === 'throw') {
                        throw new Error('live catalog network down');
                    }
                    return {
                        kind: 'ok',
                        builtAt: 1_700_000_000_000,
                        rebuilt: false,
                        fromMemory: true,
                        models: normalizeOpenRouterLiveModels(livePayload()).map((m) => ({
                            ...m,
                            endpoints: [],
                        })),
                    };
                },
            };
            const resolver = createProvidedLiveModelResolver(reader, (async () => {
                throw new Error('live catalog network down');
            }) as typeof fetch);
            return { resolver, calls: () => calls };
        }

        async function runLiveModel(
            modelId: string,
            chatResponse: Response,
            resolver: ProvidedLiveModelResolver,
        ): Promise<{ res: FakeResponse; harness: Harness }> {
            const harness = makeDeps({ providedLiveCatalog: resolver }, [chatResponse]);
            const res = await run(
                makeRequest({
                    body: {
                        model: modelId,
                        messages: [{ role: 'user', content: 'hi' }],
                    },
                }),
                harness.deps,
            );
            return { res, harness };
        }

        it('live normalization carries the cache-read rate in USD per million', () => {
            const models = normalizeOpenRouterLiveModels(livePayload());
            const live = models.find((m) => m.id === LIVE_MODEL_ID);
            expect(live?.promptUsdPerMillion).to.equal(3);
            expect(live?.completionUsdPerMillion).to.equal(15);
            expect(live?.cacheReadUsdPerMillion).to.equal(0.3);
            const noCache = models.find((m) => m.id === NO_CACHE_MODEL_ID);
            expect(noCache?.cacheReadUsdPerMillion).to.equal(undefined);
            const unpriced = models.find((m) => m.id === UNPRICED_MODEL_ID);
            expect(unpriced?.promptUsdPerMillion).to.equal(undefined);
        });

        it('accepts a non-curated live model and meters reserve and settle at live prices', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                LIVE_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: { prompt_tokens: 1000, completion_tokens: 500, total_tokens: 1500 },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            expect(harness.fetch.calls).to.have.lengthOf(1);
            const sentBody = JSON.parse(harness.fetch.calls[0].init.body ?? '{}') as Record<
                string,
                unknown
            >;
            expect(sentBody.model).to.equal(LIVE_MODEL_ID);
            expect(calls()).to.equal(1);
            // Reserve: ceil(1.25 * (1 prompt token * $3/M + 4096 cap * $15/M))
            // = ceil(76803.75) = 76804 micro-USD.
            // Settle (no upstream cost): 1000*3 + 500*15 = 10500 micro-USD.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry).to.deep.include({
                kind: 'tokens',
                model: LIVE_MODEL_ID,
                inputTokens: 1000,
                outputTokens: 500,
                reservedMicroUsd: 76804,
                costMicroUsd: 10500,
                status: 'completed',
                reservationId: 'res-1',
            });
            const summary = await harness.ledger.getSummary('alice', PERIOD_KEY);
            expect(summary?.settledTokensMicroUsd).to.equal(10500);
            expect(summary?.reservedTokensMicroUsd).to.equal(0);
        });

        it('settles cached tokens at the cache-read rate when published', async () => {
            const { resolver } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                LIVE_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        prompt_tokens: 1000,
                        completion_tokens: 500,
                        total_tokens: 1500,
                        // Deliberately wrong upstream cost: the server-side
                        // token-priced settle must override it.
                        cost: 0.999999,
                        prompt_tokens_details: { cached_tokens: 400 },
                    },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            // (1000-400)*3 + 400*0.3 + 500*15 = 1800 + 120 + 7500 = 9420.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(9420);
            expect(entry?.reservedMicroUsd).to.equal(76804);
            const summary = await harness.ledger.getSummary('alice', PERIOD_KEY);
            expect(summary?.settledTokensMicroUsd).to.equal(9420);
        });

        it('settles cached tokens at the prompt rate when no cache rate is published', async () => {
            const { resolver } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                NO_CACHE_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        prompt_tokens: 1000,
                        completion_tokens: 500,
                        total_tokens: 1500,
                        cost: 0.999999,
                        prompt_tokens_details: { cached_tokens: 400 },
                    },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            // (1000-400)*3 + 400*3 (prompt-rate fallback) + 500*15 = 10500.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(10500);
            expect(entry?.reservedMicroUsd).to.equal(76804);
        });

        it('rejects a model in neither roster nor live catalog with no chat call or reservation', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                'acme/unknown',
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('rejects a live model with invalid negative prompt pricing (-1) fail-closed, with no chat call or reservation', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                UNPRICED_MODEL_ID,
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('live fetch failure for a non-roster model fails closed at 502 with no chat call', async () => {
            const { resolver, calls } = makeLiveResolver('throw');
            const { res, harness } = await runLiveModel(
                LIVE_MODEL_ID,
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('provided_upstream_error');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('live fetch failure fails closed at 502 with no chat call (ENC-1144)', async () => {
            const { resolver, calls } = makeLiveResolver('throw');
            const harness = makeDeps({ providedLiveCatalog: resolver }, [
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
            ]);
            const res = await run(makeRequest(), harness.deps);

            expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('provided_upstream_error');
            expect(calls()).to.equal(1);
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('live catalog model without cache rate falls back to prompt rate on cached tokens (ENC-1144)', async () => {
            const { resolver, calls } = makeLiveResolver();
            const harness = makeDeps({ providedLiveCatalog: resolver }, [
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        prompt_tokens: 1000,
                        completion_tokens: 500,
                        total_tokens: 1500,
                        cost: 0.0012,
                        prompt_tokens_details: { cached_tokens: 400 },
                    },
                }),
            ]);
            const res = await run(
                makeRequest({
                    body: { model: NO_CACHE_MODEL_ID, messages: [{ role: 'user', content: 'hi' }] },
                }),
                harness.deps,
            );

            expect(res.statusCode).to.equal(200);
            expect(calls()).to.equal(1);
            // (1000-400)*3 + 400*3 + 500*15 = 10500.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(10500);
        });

        it('roster plays no role in admission: disabled/missing roster never blocks a live catalog model (ENC-1144)', async () => {
            const { resolver, calls } = makeLiveResolver();
            const body = {
                model: LIVE_MODEL_ID,
                messages: [{ role: 'user', content: 'hi' }],
            };
            const validated = await validateCatalogRequest(body, {
                resolver,
                uid: 'alice',
            });
            expect(validated.ok).to.equal(true);
            if (validated.ok) {
                expect(validated.catalogSource).to.equal('live');
                expect(validated.catalogModel.modelId).to.equal(LIVE_MODEL_ID);
            }
            expect(calls()).to.equal(1);
        });

        it('supplied-but-incomplete live catalog composition is 502, never a silent 400 (ENC-1044 R1 #6)', async () => {
            const { resolver } = makeLiveResolver();
            const body = {
                model: LIVE_MODEL_ID,
                messages: [{ role: 'user', content: 'hi' }],
            };
            const missingUid = await validateCatalogRequest(body, {
                resolver,
                uid: undefined as unknown as string,
            });
            expect(missingUid).to.deep.include({ ok: false, status: 502, code: 'provided_upstream_error' });
            const missingResolver = await validateCatalogRequest(body, {
                resolver: undefined as unknown as ProvidedLiveModelResolver,
                uid: 'alice',
            });
            expect(missingResolver).to.deep.include({
                ok: false,
                status: 502,
                code: 'provided_upstream_error',
            });
        });

        it('settles Responses-shaped usage at token-priced rates incl. cache discount (ENC-1044 R1 #1)', async () => {
            const { resolver } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                LIVE_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        input_tokens: 1000,
                        output_tokens: 500,
                        input_tokens_details: { cached_tokens: 400 },
                    },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            // (1000-400)*3 + 400*0.3 + 500*15 = 9420, no upstream cost.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(9420);
        });

        it('zero-priced live model keeps a positive upstream cost over a 0 token price (ENC-1044 R1 #2)', async () => {
            const { resolver } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                ZERO_PRICED_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        prompt_tokens: 1000,
                        completion_tokens: 500,
                        cost: 0.0012,
                        prompt_tokens_details: { cached_tokens: 400 },
                    },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(1200);
        });

        it('zero-priced live model with no upstream cost settles 0 (ENC-1044 R1 #2)', async () => {
            const { resolver } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                ZERO_PRICED_MODEL_ID,
                jsonResponse(200, {
                    id: 'x',
                    choices: [],
                    usage: {
                        prompt_tokens: 1000,
                        completion_tokens: 500,
                        prompt_tokens_details: { cached_tokens: 400 },
                    },
                }),
                resolver,
            );

            expect(res.statusCode).to.equal(200);
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(0);
            expect(entry?.status).to.equal('completed');
        });

        it('rejects an image-only live model before reservation (ENC-1044 R1 #3)', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                IMAGE_ONLY_MODEL_ID,
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('rejects a live model omitting prompt pricing entirely, with no chat call or reservation', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                NO_PROMPT_PRICING_MODEL_ID,
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('rejects a live model omitting completion pricing entirely, with no chat call or reservation', async () => {
            const { resolver, calls } = makeLiveResolver();
            const { res, harness } = await runLiveModel(
                NO_COMPLETION_PRICING_MODEL_ID,
                jsonResponse(200, { id: 'x', choices: [], usage: {} }),
                resolver,
            );

            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('provided_model_not_found');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(calls()).to.equal(1);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });

        it('live catalog model publishing a cache rate token-prices cached tokens (ENC-1044 R1 #9)', async () => {
            const liveWithCache: CatalogModel = {
                ...GPT5_MODEL,
                pricing: {
                    promptUsdPerMillion: 1.25,
                    completionUsdPerMillion: 10.0,
                    cacheReadUsdPerMillion: 0.125,
                },
            };
            const harness = makeDeps(
                { providedLiveCatalog: fakeLiveCatalog([liveWithCache]) },
                [
                    jsonResponse(200, {
                        id: 'x',
                        choices: [],
                        usage: {
                            prompt_tokens: 1000,
                            completion_tokens: 500,
                            cost: 0.999999,
                            prompt_tokens_details: { cached_tokens: 400 },
                        },
                    }),
                ],
            );
            const res = await run(makeRequest(), harness.deps);

            expect(res.statusCode).to.equal(200);
            // (1000-400)*1.25 + 400*0.125 + 500*10 = 750 + 50 + 5000 = 5800.
            const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
            expect(entry?.costMicroUsd).to.equal(5800);
        });

        it('keyless user on a live model still gets 403 provided_key_not_provisioned from the inference proxy (ENC-1072)', async () => {
            const { resolver } = makeLiveResolver();
            const harness = makeDeps(
                {
                    providedLiveCatalog: resolver,
                    upstreamKey: async () => {
                        throw new KeyNotProvisionedError();
                    },
                },
                [jsonResponse(200, { id: 'x', choices: [], usage: {} })],
            );
            const res = await run(
                makeRequest({
                    body: {
                        model: LIVE_MODEL_ID,
                        messages: [{ role: 'user', content: 'hi' }],
                    },
                }),
                harness.deps,
            );

            expect(res.statusCode).to.equal(403);
            expect(res.errorBody().error.code).to.equal('provided_key_not_provisioned');
            expect(harness.fetch.calls).to.have.lengthOf(0);
            expect(await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
            expect(await harness.ledger.getHold('alice', PERIOD_KEY, 'res-1')).to.equal(undefined);
        });
    });

    describe('settleMicroUsd truth table (ENC-1044 R1 #5)', () => {
        const baseModel = (cacheRead?: number): CatalogModel => ({
            modelId: 'acme/truth',
            upstreamId: 'acme/truth',
            displayName: 'Acme Truth',
            enabled: true,
            contextLength: 128000,
            maxOutputTokens: 4096,
            capabilities: { vision: false, reasoning: false, tools: false },
            pricing: {
                promptUsdPerMillion: 3,
                completionUsdPerMillion: 15,
                ...(cacheRead !== undefined ? { cacheReadUsdPerMillion: cacheRead } : {}),
            },
        });
        const cachedUsage = {
            prompt_tokens: 1000,
            completion_tokens: 500,
            prompt_tokens_details: { cached_tokens: 400 },
        };
        const plainUsage = { prompt_tokens: 1000, completion_tokens: 500 };
        // Token-priced plain: 1000*3 + 500*15 = 10500.
        // Token-priced cached at cache rate 0.3: 600*3 + 400*0.3 + 500*15 = 9420.
        // Token-priced cached at prompt fallback: 10500.

        it('roster + no cache rate + cached -> upstream cost', () => {
            expect(settleMicroUsd(baseModel(), 'roster', cachedUsage, 1200)).to.equal(1200);
        });

        it('roster + cache rate + cached -> token-priced', () => {
            expect(settleMicroUsd(baseModel(0.3), 'roster', cachedUsage, 999999)).to.equal(9420);
        });

        it('live + cached with cache rate -> token-priced', () => {
            expect(settleMicroUsd(baseModel(0.3), 'live', cachedUsage, 999999)).to.equal(9420);
        });

        it('live + cached without cache rate -> token-priced at prompt fallback', () => {
            expect(settleMicroUsd(baseModel(), 'live', cachedUsage, 999999)).to.equal(10500);
        });

        it('live + no upstream cost -> token-priced', () => {
            expect(settleMicroUsd(baseModel(0.3), 'live', plainUsage, undefined)).to.equal(10500);
            expect(settleMicroUsd(baseModel(), 'live', plainUsage, undefined)).to.equal(10500);
        });

        it('roster + no upstream cost -> undefined (estimate path)', () => {
            expect(settleMicroUsd(baseModel(0.3), 'roster', plainUsage, undefined)).to.equal(undefined);
            expect(settleMicroUsd(baseModel(), 'roster', cachedUsage, undefined)).to.equal(undefined);
        });

        it('live with upstream cost and no cached tokens -> upstream cost', () => {
            expect(settleMicroUsd(baseModel(0.3), 'live', plainUsage, 1200)).to.equal(1200);
        });

        it('zero token price does not discard a positive upstream cost (ENC-1044 R1 #2)', () => {
            const zero = baseModel(0);
            zero.pricing.promptUsdPerMillion = 0;
            zero.pricing.completionUsdPerMillion = 0;
            expect(settleMicroUsd(zero, 'live', cachedUsage, 1200)).to.equal(1200);
            expect(settleMicroUsd(zero, 'roster', cachedUsage, 1200)).to.equal(1200);
        });

        it('zero token price with no upstream cost settles 0 (ENC-1044 R1 #2)', () => {
            const zero = baseModel(0);
            zero.pricing.promptUsdPerMillion = 0;
            zero.pricing.completionUsdPerMillion = 0;
            expect(settleMicroUsd(zero, 'live', cachedUsage, undefined)).to.equal(0);
            expect(settleMicroUsd(zero, 'live', plainUsage, undefined)).to.equal(0);
        });

        it('accepts Responses-shaped totals as aliases (ENC-1044 R1 #1)', () => {
            const responsesUsage = {
                input_tokens: 1000,
                output_tokens: 500,
                input_tokens_details: { cached_tokens: 400 },
            };
            expect(settleMicroUsd(baseModel(0.3), 'live', responsesUsage, undefined)).to.equal(9420);
            expect(settleMicroUsd(baseModel(0.3), 'roster', responsesUsage, 999999)).to.equal(9420);
        });

        it('missing usage totals fall back to the upstream cost', () => {
            expect(settleMicroUsd(baseModel(0.3), 'live', {}, 1200)).to.equal(1200);
            expect(settleMicroUsd(baseModel(0.3), 'live', undefined, 1200)).to.equal(1200);
            expect(settleMicroUsd(undefined, 'live', cachedUsage, 1200)).to.equal(1200);
        });
    });

    describe('cachedTokensFromUsage fallbacks (ENC-1044 R1 #10)', () => {
        it('reads prompt_tokens_details.cached_tokens', () => {
            expect(
                cachedTokensFromUsage({
                    prompt_tokens: 1000,
                    prompt_tokens_details: { cached_tokens: 400 },
                }),
            ).to.equal(400);
        });

        it('falls back to input_tokens_details.cached_tokens', () => {
            expect(
                cachedTokensFromUsage({
                    input_tokens: 1000,
                    input_tokens_details: { cached_tokens: 250 },
                }),
            ).to.equal(250);
        });

        it('falls back to top-level cache_read_input_tokens', () => {
            expect(
                cachedTokensFromUsage({ prompt_tokens: 1000, cache_read_input_tokens: 300 }),
            ).to.equal(300);
        });

        it('clamps cached tokens to the prompt_tokens total', () => {
            expect(
                cachedTokensFromUsage({
                    prompt_tokens: 100,
                    prompt_tokens_details: { cached_tokens: 400 },
                }),
            ).to.equal(100);
        });

        it('clamps cached tokens to the input_tokens total', () => {
            expect(
                cachedTokensFromUsage({
                    input_tokens: 100,
                    input_tokens_details: { cached_tokens: 400 },
                }),
            ).to.equal(100);
        });

        it('returns undefined when no cached count is reported', () => {
            expect(cachedTokensFromUsage({ prompt_tokens: 100 })).to.equal(undefined);
            expect(cachedTokensFromUsage(undefined)).to.equal(undefined);
        });
    });
});
