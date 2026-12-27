import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { logger } from 'firebase-functions';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import { KmsEnvelopeClient } from './byokKms';
import {
    isByokProviderId,
    isByokProxyPathAllowed,
} from './byokProviderMatrix';
import {
    createFakeKmsEnvelopeClient,
    delegatingByokVaultStore,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    ByokVaultDeps,
    handleByokCredentialEnroll,
} from './byokVault';
import { handleInferenceProxyRequest, InferenceProxyDeps } from './inferenceProxy';
import {
    InferenceProxyRequestLike,
    InferenceProxyResponseLike,
    InferenceUsageEvent,
} from './inferenceProxyContract';
import {
    createInMemoryUsageLedgerRepository,
    UsageLedgerRepository,
} from './usageLedger';
import { createUsageMeter } from './usageMeter';

/**
 * ENC-1161: BYOK branch of the unified inferenceProxy, ported from the
 * deleted byokProxy.test.ts. Same expectations as the standalone
 * function, plus the unification guarantees: the branch never reserves,
 * settles, releases, fires onUsage, or resolves a Provided key — the
 * ledger repo stays untouched.
 */

const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const PROVIDED_KEY = '[REDACTED]';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const SSE_PAYLOAD =
    'data: {"choices":[{"delta":{"content":"hi"}}]}\n\ndata: [DONE]\n\n';
const PERIOD_KEY = 'm_2023-11';

class FakeRequest extends EventEmitter {
    method?: string = 'POST';
    headers: { authorization?: string } = { authorization: VALID_AUTH_HEADER };
    body: unknown;

    constructor(
        overrides: {
            method?: string;
            headers?: { authorization?: string };
            body?: unknown;
        } = {},
    ) {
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

    setHeader(name: string, value: string): void {
        this.headers[name] = value;
    }

    writeHead(status: number, headers: Record<string, string> = {}): void {
        this.writeHeadStatus = status;
        this.writeHeadHeaders = headers;
        this.headersSent = true;
    }

    write(chunk: Uint8Array | string): boolean {
        this.chunks.push(Buffer.from(chunk as Uint8Array));
        this.headersSent = true;
        return true;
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
}

interface FetchCall {
    url: string;
    init: RequestInit;
}

class FakeFetch {
    calls: FetchCall[] = [];
    responseFactory: () => Response = () =>
        new Response(SSE_PAYLOAD, {
            status: 200,
            headers: { 'Content-Type': 'text/event-stream' },
        });

    fetch: typeof fetch = async (url, init) => {
        this.calls.push({ url: String(url), init: init ?? {} });
        return this.responseFactory();
    };
}

function codedError(code: string): Error {
    return Object.assign(new Error(code), { code });
}

interface Harness {
    deps: InferenceProxyDeps;
    fetch: FakeFetch;
    ledger: UsageLedgerRepository;
    usageEvents: InferenceUsageEvent[];
    upstreamKeyCalls: () => number;
    kmsUnwraps: () => number;
    credentialId: string;
}

const verifyIdToken = async (idToken: string): Promise<{ uid: string }> => {
    if (idToken === VALID_TOKEN) {
        return { uid: 'alice' };
    }
    if (idToken === 'token-b') {
        return { uid: 'user-b' };
    }
    throw codedError('auth/invalid');
};

async function makeHarness(
    overrides: Partial<InferenceProxyDeps> = {},
): Promise<Harness> {
    const store = new InMemoryByokVaultStore();
    const baseKms = createFakeKmsEnvelopeClient(randomBytes(32));
    let unwrapCount = 0;
    const kms: KmsEnvelopeClient = {
        wrapDek: (dek) => baseKms.wrapDek(dek),
        unwrapDek: async (wrapped) => {
            unwrapCount += 1;
            return baseKms.unwrapDek(wrapped);
        },
    };
    const vaultDeps: ByokVaultDeps = {
        verifyIdToken,
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        store,
        kms,
        nowMs: () => 1_700_000_000_000,
        newId: () => 'cred-1',
    };
    await handleByokCredentialEnroll(
        new FakeRequest({
            body: { provider: 'openai', label: 'Main', apiKey: API_KEY },
        }),
        new FakeResponse(),
        vaultDeps,
    );

    const fakeFetch = new FakeFetch();
    const usageEvents: InferenceUsageEvent[] = [];
    const ledger = createInMemoryUsageLedgerRepository();
    let reservationCounter = 0;
    let upstreamKeyCalls = 0;
    const deps: InferenceProxyDeps = {
        verifyIdToken,
        assertEntitled: async () => undefined,
        rateLimiter: new InMemoryCallableRateLimiter(),
        upstreamKey: async () => {
            upstreamKeyCalls += 1;
            return { rawKey: PROVIDED_KEY, fromCache: false };
        },
        upstreamFetch: fakeFetch.fetch,
        onUsage: (event) => {
            usageEvents.push(event);
        },
        usageMeter: createUsageMeter({
            repo: ledger,
            getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
            nowMs: () => 1_700_000_000_000,
            newReservationId: () => `res-${++reservationCounter}`,
        }),
        nowMs: () => 1_700_000_000_000,
        byokStore: store,
        byokKms: kms,
        ...overrides,
    };
    return {
        deps,
        fetch: fakeFetch,
        ledger,
        usageEvents,
        upstreamKeyCalls: () => upstreamKeyCalls,
        kmsUnwraps: () => unwrapCount,
        credentialId: 'cred-1',
    };
}

function byokRequest(
    body: unknown,
    headers?: { authorization?: string },
): FakeRequest {
    return new FakeRequest({
        body,
        ...(headers ? { headers } : {}),
    });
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

async function expectLedgerUntouched(
    harness: Harness,
    uid: string = 'alice',
): Promise<void> {
    expect(await harness.ledger.getSummary(uid, PERIOD_KEY)).to.equal(undefined);
    expect(await harness.ledger.getEntry(uid, PERIOD_KEY, 'res-1')).to.equal(undefined);
    expect(await harness.ledger.getHold(uid, PERIOD_KEY, 'res-1')).to.equal(undefined);
    expect(harness.usageEvents).to.have.lengthOf(0);
}

describe('inferenceProxy BYOK branch allowlist', () => {
    it('prototype keys are not provider ids', () => {
        for (const name of ['constructor', '__proto__', 'toString', 'hasOwnProperty']) {
            expect(isByokProviderId(name), name).to.equal(false);
        }
        expect(isByokProviderId('openai')).to.equal(true);
    });

    it('allows only listed paths per provider', () => {
        expect(isByokProxyPathAllowed('openai', '/chat/completions')).to.equal(true);
        expect(isByokProxyPathAllowed('openai', '/models')).to.equal(false);
        expect(isByokProxyPathAllowed('anthropic', '/messages')).to.equal(true);
        expect(isByokProxyPathAllowed('anthropic', '/chat/completions')).to.equal(false);
        expect(
            isByokProxyPathAllowed('google', '/models/gemini-2.5-flash:generateContent'),
        ).to.equal(true);
        expect(
            isByokProxyPathAllowed('google', '/models/gemini-2.5-flash:streamGenerateContent'),
        ).to.equal(true);
        expect(isByokProxyPathAllowed('google', '/models/gemini-2.5-flash')).to.equal(false);
        expect(isByokProxyPathAllowed('openai', '/chat/completions?x=1')).to.equal(false);
        expect(isByokProxyPathAllowed('openai', '/../chat/completions')).to.equal(false);
        expect(isByokProxyPathAllowed('google', '/models/%2e%2e/x:generateContent')).to.equal(false);
        expect(isByokProxyPathAllowed('google', '/models/%2E%2E/x:generateContent')).to.equal(false);
        expect(isByokProxyPathAllowed('google', '/models/a%2fb:generateContent')).to.equal(false);
        expect(isByokProxyPathAllowed('google', '/models/a%5cb:generateContent')).to.equal(false);
        expect(isByokProxyPathAllowed('openai', 'chat/completions')).to.equal(false);
    });

    it('off-list path rejects 400 without calling upstream, decrypting, or metering', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'openai',
                path: '/models/gpt-5',
                body: { model: 'gpt-5' },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
    });
});

describe('inferenceProxy BYOK branch execution', () => {
    it('forwards with decrypted Bearer key, streams SSE unchanged, and never meters', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5', stream: true, messages: [] },
            }),
            harness.deps,
        );
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal('https://api.openai.com/v1/chat/completions');
        const headers = harness.fetch.calls[0].init.headers as Record<string, string>;
        expect(headers.Authorization).to.equal(`Bearer ${API_KEY}`);
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.bodyText()).to.equal(SSE_PAYLOAD);
        expect(res.bodyText()).to.not.include(API_KEY);
        expect(res.bodyText()).to.not.include(PROVIDED_KEY);
        expect(res.ended).to.equal(true);
        expect(harness.kmsUnwraps()).to.equal(1);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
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

    it('normalizes BYOK upstream 400 error to byok_upstream_error, logs bounded excerpt, and stays unmetered', async () => {
        await captureWarnLogs(async (logged) => {
            const harness = await makeHarness();
            const upstreamBody = JSON.stringify({
                error: { message: `bad model echoing ${API_KEY} ${'x'.repeat(700)}` },
            });
            harness.fetch.responseFactory = () =>
                new Response(upstreamBody, {
                    status: 400,
                    headers: { 'Content-Type': 'application/json' },
                });
            const res = await run(
                byokRequest({
                    credentialId: harness.credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'nope' },
                }),
                harness.deps,
            );
            expect(res.statusCode).to.equal(400);
            expect(res.errorBody().error.code).to.equal('byok_upstream_error');
            expect(res.errorBody().error.message).to.include('bad model');
            expect(res.errorBody().error.message).to.not.include(API_KEY);
            expect(res.errorBody().error.message).to.include('[redacted]');
            const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
            expect(upstreamLog).to.not.equal(undefined);
            expect(upstreamLog?.meta.branch).to.equal('byok');
            expect(upstreamLog?.meta.code).to.equal('byok_upstream_error');
            expect(upstreamLog?.meta.status).to.equal(400);
            const excerpt = String(upstreamLog?.meta.upstreamBody ?? '');
            expect(excerpt).to.not.include(API_KEY);
            expect(excerpt).to.include('[redacted]');
            expect(excerpt).to.include('…[truncated:');
            await expectLedgerUntouched(harness);
        });
    });

    it('maps BYOK upstream 429 with provider_error_code rate_limited to rate_limited, forwards Retry-After, and logs rate_limited (ENC-1190)', async () => {
        await captureWarnLogs(async (logged) => {
            const harness = await makeHarness();
            harness.fetch.responseFactory = () =>
                new Response(
                    JSON.stringify({
                        error: {
                            message: 'Provider returned error',
                            code: 429,
                            metadata: {
                                raw: 'gpt-5 is temporarily rate-limited upstream. Please retry shortly.',
                                provider_name: 'OpenAI',
                                is_byok: true,
                                provider_error_code: 'rate_limited',
                                limit_source: 'upstream_provider_shared_pool',
                            },
                        },
                    }),
                    {
                        status: 429,
                        headers: { 'Content-Type': 'application/json', 'Retry-After': '23' },
                    },
                );
            const res = await run(
                byokRequest({
                    credentialId: harness.credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                }),
                harness.deps,
            );
            expect(res.statusCode).to.equal(429);
            expect(res.errorBody().error.code).to.equal('rate_limited');
            expect(res.headers['Retry-After']).to.equal('23');
            const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
            expect(upstreamLog).to.not.equal(undefined);
            expect(upstreamLog?.meta.branch).to.equal('byok');
            expect(upstreamLog?.meta.code).to.equal('rate_limited');
            expect(upstreamLog?.meta.status).to.equal(429);
            await expectLedgerUntouched(harness);
        });
    });

    it('maps BYOK upstream 401/403 to byok_key_rejected and 404 to byok_model_not_found', async () => {
        for (const [status, expectedCode] of [
            [401, 'byok_key_rejected'],
            [403, 'byok_key_rejected'],
            [404, 'byok_model_not_found'],
        ] as const) {
            const harness = await makeHarness();
            harness.fetch.responseFactory = () =>
                new Response(JSON.stringify({ error: { message: `status ${status}` } }), {
                    status,
                    headers: { 'Content-Type': 'application/json' },
                });
            const res = await run(
                byokRequest({
                    credentialId: harness.credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                }),
                harness.deps,
            );
            expect(res.statusCode, String(status)).to.equal(status);
            expect(res.errorBody().error.code, String(status)).to.equal(expectedCode);
            await expectLedgerUntouched(harness);
        }
    });

    it('maps BYOK KMS decrypt failure to 500 byok_key_unreadable without calling upstream', async () => {
        const harness = await makeHarness();
        harness.deps.byokKms = {
            wrapDek: async () => {
                throw new Error('unused');
            },
            unwrapDek: async () => {
                throw new Error('kms decrypt boom');
            },
        };
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5' },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(500);
        expect(res.errorBody().error.code).to.equal('byok_key_unreadable');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        await expectLedgerUntouched(harness);
    });

    it('normalizes a 302 upstream to 502 byok_upstream_error without following the redirect', async () => {
        await captureWarnLogs(async (logged) => {
            const harness = await makeHarness();
            const upstreamBody = '{"redirect":true}';
            harness.fetch.responseFactory = () =>
                new Response(upstreamBody, {
                    status: 302,
                    headers: { 'Content-Type': 'application/json', Location: 'https://elsewhere.example/x' },
                });
            const res = await run(
                byokRequest({
                    credentialId: harness.credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                }),
                harness.deps,
            );
            expect(harness.fetch.calls).to.have.lengthOf(1);
            expect(harness.fetch.calls[0].init.redirect).to.equal('manual');
            expect(res.statusCode).to.equal(502);
            expect(res.errorBody().error.code).to.equal('byok_upstream_error');
            const upstreamLog = logged.find((entry) => entry.msg === 'inference proxy: upstream error');
            expect(upstreamLog?.meta.status).to.equal(502);
            expect(upstreamLog?.meta.upstreamStatus).to.equal(302);
            await expectLedgerUntouched(harness);
        });
    });
});

describe('inferenceProxy BYOK branch access and discrimination', () => {
    it('cross-tenant: user B gets 404 for user A credential and upstream is not called', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest(
                {
                    credentialId: harness.credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                },
                { authorization: 'Bearer token-' + 'b' },
            ),
            harness.deps,
        );
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness, 'user-b');
    });

    it('provider mismatch against the stored credential is 404', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'anthropic',
                path: '/messages',
                body: { model: 'claude-x', messages: [] },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('gate order: 401 before allowlist validation; upstream and KMS untouched', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest(
                { credentialId: harness.credentialId, provider: 'openai', path: '/off-list', body: {} },
                {},
            ),
            harness.deps,
        );
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('gate order: unentitled BYOK caller gets 403 before branch work', async () => {
        const harness = await makeHarness({
            assertEntitled: async () => {
                throw codedError('permission-denied');
            },
        });
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5' },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('gate order: rate-limited BYOK caller gets 429 before branch work', async () => {
        const harness = await makeHarness({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw codedError('resource-exhausted');
                },
            } as InferenceProxyDeps['rateLimiter'],
        });
        const res = await run(
            byokRequest({
                credentialId: harness.credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5' },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('non-string credentialId is a BYOK 400, not a fall-through to Provided (ENC-1021)', async () => {
        const harness = await makeHarness();
        const inner = harness.deps.byokStore!;
        let getCalls = 0;
        harness.deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        const res = await run(
            byokRequest({
                credentialId: 42,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5' },
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(res.errorBody().error.message).to.equal('Invalid BYOK proxy request.');
        expect(getCalls).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('string-but-malformed credentialId is 400 with zero store/KMS/upstream/meter calls (ENC-1020)', async () => {
        const harness = await makeHarness();
        const inner = harness.deps.byokStore!;
        let getCalls = 0;
        harness.deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        for (const credentialId of ['a/b', '..', '', '__x__']) {
            const res = await run(
                byokRequest({
                    credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                }),
                harness.deps,
            );
            expect(res.statusCode, credentialId).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(getCalls).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('non-string credentialId with a valid Provided body is a BYOK 400 and never meters (ENC-1021)', async () => {
        const harness = await makeHarness();
        const inner = harness.deps.byokStore!;
        let getCalls = 0;
        harness.deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        const innerMeter = harness.deps.usageMeter;
        let meterCalls = 0;
        harness.deps.usageMeter = {
            reserveTokens: async (input) => {
                meterCalls += 1;
                return innerMeter.reserveTokens(input);
            },
            reserveCompute: async (input) => {
                meterCalls += 1;
                return innerMeter.reserveCompute(input);
            },
            settleUsage: async (input) => {
                meterCalls += 1;
                return innerMeter.settleUsage(input);
            },
            releaseUsage: async (input) => {
                meterCalls += 1;
                return innerMeter.releaseUsage(input);
            },
        };
        const res = await run(
            byokRequest({
                credentialId: 42,
                model: 'openai/gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(res.errorBody().error.message).to.equal('Invalid BYOK proxy request.');
        expect(getCalls).to.equal(0);
        expect(meterCalls).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('malformed-present credentialId values are BYOK 400 with zero store/ledger/KMS/upstream calls (ENC-1021)', async () => {
        const harness = await makeHarness();
        const inner = harness.deps.byokStore!;
        let getCalls = 0;
        harness.deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        const innerMeter = harness.deps.usageMeter;
        let meterCalls = 0;
        harness.deps.usageMeter = {
            reserveTokens: async (input) => {
                meterCalls += 1;
                return innerMeter.reserveTokens(input);
            },
            reserveCompute: async (input) => {
                meterCalls += 1;
                return innerMeter.reserveCompute(input);
            },
            settleUsage: async (input) => {
                meterCalls += 1;
                return innerMeter.settleUsage(input);
            },
            releaseUsage: async (input) => {
                meterCalls += 1;
                return innerMeter.releaseUsage(input);
            },
        };
        const malformed: { label: string; credentialId: unknown }[] = [
            { label: 'null', credentialId: null },
            { label: '123', credentialId: 123 },
            { label: '{}', credentialId: {} },
            { label: '[]', credentialId: [] },
            { label: "''", credentialId: '' },
        ];
        for (const { label, credentialId } of malformed) {
            const res = await run(
                byokRequest({
                    credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                }),
                harness.deps,
            );
            expect(res.statusCode, label).to.equal(400);
            expect(res.errorBody().error.code, label).to.equal('invalid_request');
            expect(res.errorBody().error.message, label).to.equal(
                'Invalid BYOK proxy request.',
            );
        }
        expect(getCalls).to.equal(0);
        expect(meterCalls).to.equal(0);
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('malformed-present credentialId gets BYOK gate wording on 401 (ENC-1021)', async () => {
        const harness = await makeHarness();
        const res = await run(
            byokRequest(
                {
                    credentialId: null,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                },
                {},
            ),
            harness.deps,
        );
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
        expect(res.errorBody().error.message).to.equal(
            'User must be logged in to use BYOK proxy.',
        );
        expect(harness.fetch.calls).to.have.lengthOf(0);
        expect(harness.kmsUnwraps()).to.equal(0);
        await expectLedgerUntouched(harness);
    });

    it('absent credentialId executes the metered Provided branch with zero BYOK store calls (ENC-1021)', async () => {
        const harness = await makeHarness({
            providedLiveCatalog: {
                resolveLiveCatalogModel: async (_uid, modelId) =>
                    modelId === 'openai/gpt-5'
                        ? {
                              kind: 'found',
                              model: {
                                  modelId: 'openai/gpt-5',
                                  upstreamId: 'openai/gpt-5',
                                  displayName: 'OpenAI: GPT-5',
                                  enabled: true,
                                  contextLength: 400000,
                                  maxOutputTokens: 128000,
                                  capabilities: { vision: true, reasoning: true, tools: true },
                                  pricing: { promptUsdPerMillion: 1.25, completionUsdPerMillion: 10.0 },
                              },
                          }
                        : { kind: 'not_found' },
            },
        });
        const inner = harness.deps.byokStore!;
        let getCalls = 0;
        harness.deps.byokStore = delegatingByokVaultStore(inner, {
            get: async (uid, id) => {
                getCalls += 1;
                return inner.get(uid, id);
            },
        });
        const upstreamBody = {
            id: 'chatcmpl-1',
            choices: [{ message: { role: 'assistant', content: 'hello' } }],
            usage: { prompt_tokens: 11, completion_tokens: 7, total_tokens: 18, cost: 0.0012 },
        };
        harness.fetch.responseFactory = () =>
            new Response(JSON.stringify(upstreamBody), {
                status: 200,
                headers: { 'Content-Type': 'application/json' },
            });
        const res = await run(
            byokRequest({
                model: 'openai/gpt-5',
                messages: [{ role: 'user', content: 'hi' }],
            }),
            harness.deps,
        );
        expect(res.statusCode).to.equal(200);
        expect(res.jsonBody).to.deep.equal(upstreamBody);
        expect(harness.fetch.calls).to.have.lengthOf(1);
        expect(harness.fetch.calls[0].url).to.equal(
            'https://openrouter.ai/api/v1/chat/completions',
        );
        expect(getCalls).to.equal(0);
        expect(harness.upstreamKeyCalls()).to.equal(1);
        expect(harness.kmsUnwraps()).to.equal(0);
        const entry = await harness.ledger.getEntry('alice', PERIOD_KEY, 'res-1');
        expect(entry).to.not.equal(undefined);
        expect(entry?.kind).to.equal('tokens');
    });
});
