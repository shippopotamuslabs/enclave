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
    isByokProviderId,
    isByokSearchProviderId,
    isByokVaultProviderId,
} from './byokProviderMatrix';
import {
    createFakeKmsEnvelopeClient,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    handleProvidedSearchRequest,
    ProvidedSearchDeps,
    ProvidedSearchOperationId,
} from './providedSearch';
import { createInMemoryUsageLedgerRepository, UsageLedgerRepository } from './usageLedger';

const NOW = Date.UTC(2026, 11, 15);
const PERIOD_KEY = 'm_2026-12';
const VAULT_KEY = 'vault-search-key-do-not-log';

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
    bodyText(): string {
        return this.chunks.join('');
    }
}

interface RecordedUpstreamCall {
    url: string;
    init: RequestInit | undefined;
}

interface TestDeps extends ProvidedSearchDeps {
    repo: UsageLedgerRepository;
    upstreamCalls: RecordedUpstreamCall[];
    store: InMemoryByokVaultStore;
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
    overrides: Partial<ProvidedSearchDeps> = {},
    vaultProvider = 'tavily',
): Promise<TestDeps> {
    const repo = createInMemoryUsageLedgerRepository();
    const upstreamCalls: RecordedUpstreamCall[] = [];
    const store = new InMemoryByokVaultStore();
    const kms = createFakeKmsEnvelopeClient(randomBytes(32));
    await enroll(store, kms, vaultProvider);
    let reservationCounter = 0;
    const upstreamFetch: typeof fetch = async (url, init) => {
        upstreamCalls.push({ url: String(url), init });
        return new Response(JSON.stringify({ results: [], marker: 'upstream' }), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
        });
    };
    return {
        verifyIdToken: async () => ({ uid: 'alice' }),
        assertEntitled: async () => {},
        rateLimiter: { assertAndRecord: async () => {} },
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        upstreamFetch,
        secrets: {
            tavily: () => 'server-tavily-key',
            exa: () => 'server-exa-key',
            x: () => 'server-x-key',
        },
        nowMs: () => NOW,
        newReservationId: () => `res-${++reservationCounter}`,
        byokStore: store,
        byokKms: kms,
        ...overrides,
        repo: (overrides.repo ?? repo) as UsageLedgerRepository,
        upstreamCalls,
        store,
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
    deps: ProvidedSearchDeps,
    operation: ProvidedSearchOperationId,
    req: HttpProxyRequestLike,
): Promise<FakeResponse> {
    const res = new FakeResponse();
    await handleProvidedSearchRequest(req, res, deps, operation);
    return res;
}

async function expectNoLedger(deps: TestDeps): Promise<void> {
    expect(await deps.repo.getSummary('alice', PERIOD_KEY)).to.equal(undefined);
}

describe('providedSearch BYOK branch matrix', () => {
    it('search providers enroll but stay out of the chat allowlist', () => {
        expect(isByokSearchProviderId('tavily')).to.equal(true);
        expect(isByokSearchProviderId('exa')).to.equal(true);
        expect(isByokSearchProviderId('xai-x')).to.equal(true);
        expect(isByokVaultProviderId('tavily')).to.equal(true);
        expect(isByokVaultProviderId('openai')).to.equal(true);
        // Chat semantics unchanged: search ids are not chat providers.
        expect(isByokProviderId('tavily')).to.equal(false);
        expect(isByokProviderId('exa')).to.equal(false);
        expect(isByokProviderId('xai-x')).to.equal(false);
    });
});

describe('providedSearch BYOK branch forwarding', () => {
    it('tavily_search forwards with the vault Bearer key, stripped envelope, no ledger', async () => {
        const deps = await makeDeps();
        const res = await run(deps, 'tavily_search', request({ query: 'cats', credentialId: 'cred-1' }));
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.bodyText()).to.contain('upstream');
        expect(deps.upstreamCalls).to.have.length(1);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.tavily.com/search');
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers.Authorization).to.equal(`Bearer ${VAULT_KEY}`);
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            query: 'cats',
        });
        await expectNoLedger(deps);
    });

    it('tavily_extract forwards the client body to /extract with the vault key', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'tavily_extract',
            request({ urls: ['https://example.com/a'], credentialId: 'cred-1' }),
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.tavily.com/extract');
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            urls: ['https://example.com/a'],
        });
        await expectNoLedger(deps);
    });

    it('exa_search forwards with the vault x-api-key header and no ledger', async () => {
        const deps = await makeDeps({}, 'exa');
        const res = await run(deps, 'exa_search', request({ query: 'dogs', credentialId: 'cred-1' }));
        expect(res.writeHeadStatus).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.exa.ai/search');
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers['x-api-key']).to.equal(VAULT_KEY);
        expect(JSON.parse(String(deps.upstreamCalls[0].init?.body))).to.deep.equal({
            query: 'dogs',
        });
        await expectNoLedger(deps);
    });

    it('exa_contents forwards with the vault x-api-key header', async () => {
        const deps = await makeDeps({}, 'exa');
        const res = await run(
            deps,
            'exa_contents',
            request({ urls: ['https://example.com/a'], credentialId: 'cred-1' }),
        );
        expect(res.writeHeadStatus).to.equal(200);
        expect(deps.upstreamCalls[0].url).to.equal('https://api.exa.ai/contents');
        await expectNoLedger(deps);
    });

    it('x_search builds the recent-search URL with the vault Bearer key', async () => {
        const deps = await makeDeps({}, 'xai-x');
        const res = await run(
            deps,
            'x_search',
            request({ query: 'launch', sortOrder: 'recency', credentialId: 'cred-1' }),
        );
        expect(res.writeHeadStatus).to.equal(200);
        const called = new URL(deps.upstreamCalls[0].url);
        expect(called.origin + called.pathname).to.equal('https://api.x.com/2/tweets/search/recent');
        expect(called.searchParams.get('query')).to.equal('launch -is:retweet -is:nullcast');
        const headers = deps.upstreamCalls[0].init?.headers as Record<string, string>;
        expect(headers.Authorization).to.equal(`Bearer ${VAULT_KEY}`);
        await expectNoLedger(deps);
    });

    it('upstream error status and body pass through untouched', async () => {
        const upstreamFetch: typeof fetch = async () =>
            new Response('{"error":"provider says no"}', { status: 429 });
        const deps = await makeDeps({ upstreamFetch });
        const res = await run(deps, 'tavily_search', request({ query: 'cats', credentialId: 'cred-1' }));
        expect(res.writeHeadStatus).to.equal(429);
        expect(res.bodyText()).to.equal('{"error":"provider says no"}');
        await expectNoLedger(deps);
    });
});

describe('providedSearch BYOK branch failures', () => {
    it('missing credential is 404 credential_not_found before upstream', async () => {
        const deps = await makeDeps();
        const res = await run(deps, 'tavily_search', request({ query: 'cats', credentialId: 'nope' }));
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('provider mismatch is 404 (tavily credential on the exa handler)', async () => {
        const deps = await makeDeps(); // vaulted as tavily
        const res = await run(deps, 'exa_search', request({ query: 'dogs', credentialId: 'cred-1' }));
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('non-string credentialId is 400 invalid_request', async () => {
        const deps = await makeDeps();
        const res = await run(deps, 'tavily_search', request({ query: 'cats', credentialId: 42 }));
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(deps.upstreamCalls).to.have.length(0);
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
                'tavily_search',
                request({ query: 'cats', credentialId }),
            );
            expect(res.statusCode, credentialId).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(getCalls).to.equal(0);
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });

    it('gate order: 401 before credential lookup', async () => {
        const deps = await makeDeps();
        const res = await run(
            deps,
            'tavily_search',
            request({ query: 'cats', credentialId: 'nope' }, { headers: {} }),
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
        const res = await run(deps, 'tavily_search', request({ query: 'cats', credentialId: 'nope' }));
        expect(res.statusCode).to.equal(403);
        expect(deps.upstreamCalls).to.have.length(0);
    });

    it('bad params on the BYOK branch are 400 before credential load or upstream', async () => {
        const deps = await makeDeps();
        const res = await run(deps, 'tavily_search', request({ query: '  ', credentialId: 'nope' }));
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(deps.upstreamCalls).to.have.length(0);
        await expectNoLedger(deps);
    });
});
