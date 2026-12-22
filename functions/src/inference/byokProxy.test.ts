import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    createFakeKmsEnvelopeClient,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    ByokVaultDeps,
    handleByokCredentialEnroll,
} from './byokVault';
import { ByokProxyDeps, handleByokProxyRequest } from './byokProxy';
import { isByokProviderId, isByokProxyPathAllowed } from './byokProviderMatrix';

const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;
const SSE_PAYLOAD =
    'data: {"choices":[{"delta":{"content":"hi"}}]}\n\ndata: [DONE]\n\n';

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
    writeHeadStatus = 0;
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

    writeHead(status: number): void {
        this.writeHeadStatus = status;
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

async function seededVault(): Promise<{
    vaultDeps: ByokVaultDeps;
    proxyDeps: (fetch: FakeFetch) => ByokProxyDeps;
    credentialId: string;
}> {
    const store = new InMemoryByokVaultStore();
    const kms = createFakeKmsEnvelopeClient(randomBytes(32));
    const vaultDeps: ByokVaultDeps = {
        verifyIdToken: async (idToken) => {
            if (idToken === VALID_TOKEN) {
                return { uid: 'user-a' };
            }
            if (idToken === 'token-b') {
                return { uid: 'user-b' };
            }
            throw Object.assign(new Error('bad token'), { code: 'auth/invalid' });
        },
        assertEntitled: async (uid) => {
            if (uid !== 'user-a' && uid !== 'user-b') {
                throw Object.assign(new Error('nope'), { code: 'permission-denied' });
            }
        },
        rateLimiter: new InMemoryCallableRateLimiter(),
        store,
        kms,
        nowMs: () => 1_700_000_000_000,
        newId: () => 'cred-1',
    };
    const enrollReq = new FakeRequest({
        body: { provider: 'openai', label: 'Main', apiKey: API_KEY },
    });
    // FakeRequest carries body as object; handler parses via JSON fallback.
    await handleByokCredentialEnroll(enrollReq, new FakeResponse(), vaultDeps);

    const proxyDeps = (fakeFetch: FakeFetch): ByokProxyDeps => ({
        verifyIdToken: vaultDeps.verifyIdToken,
        assertEntitled: vaultDeps.assertEntitled,
        rateLimiter: vaultDeps.rateLimiter,
        store,
        kms,
        upstreamFetch: fakeFetch.fetch,
        nowMs: vaultDeps.nowMs,
    });
    return { vaultDeps, proxyDeps, credentialId: 'cred-1' };
}

function proxyRequest(body: unknown, headers?: { authorization?: string }): FakeRequest {
    return new FakeRequest({
        body,
        ...(headers ? { headers } : {}),
    });
}

describe('byokProxy allowlist', () => {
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

    it('off-list path/provider rejects 400 without calling upstream or decrypting', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest({
                credentialId,
                provider: 'openai',
                path: '/models/gpt-5',
                body: { model: 'gpt-5' },
            }),
            res,
            proxyDeps(fakeFetch),
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(fakeFetch.calls).to.have.lengthOf(0);
    });
});

describe('byokProxy execution', () => {
    it('forwards with decrypted Bearer key and streams SSE bytes unchanged', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest({
                credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5', stream: true, messages: [] },
            }),
            res,
            proxyDeps(fakeFetch),
        );
        expect(fakeFetch.calls).to.have.lengthOf(1);
        expect(fakeFetch.calls[0].url).to.equal('https://api.openai.com/v1/chat/completions');
        const headers = fakeFetch.calls[0].init.headers as Record<string, string>;
        expect(headers.Authorization).to.equal(`Bearer ${API_KEY}`);
        expect(res.writeHeadStatus).to.equal(200);
        expect(res.bodyText()).to.equal(SSE_PAYLOAD);
        expect(res.bodyText()).to.not.include(API_KEY);
        expect(res.ended).to.equal(true);
    });

    it('passes upstream error status and body through untouched', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const upstreamBody = '{"error":{"message":"bad model"}}';
        fakeFetch.responseFactory = () =>
            new Response(upstreamBody, {
                status: 400,
                headers: { 'Content-Type': 'application/json' },
            });
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest({
                credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'nope' },
            }),
            res,
            proxyDeps(fakeFetch),
        );
        expect(res.writeHeadStatus).to.equal(400);
        expect(res.bodyText()).to.equal(upstreamBody);
    });

    it('cross-tenant: user B gets 404 for user A credential and upstream is not called', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest(
                {
                    credentialId,
                    provider: 'openai',
                    path: '/chat/completions',
                    body: { model: 'gpt-5' },
                },
                { authorization: 'Bearer token-b' },
            ),
            res,
            proxyDeps(fakeFetch),
        );
        expect(res.statusCode).to.equal(404);
        expect(res.errorBody().error.code).to.equal('credential_not_found');
        expect(fakeFetch.calls).to.have.lengthOf(0);
    });

    it('provider mismatch against the stored credential is 404', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest({
                credentialId,
                provider: 'anthropic',
                path: '/messages',
                body: { model: 'claude-x', messages: [] },
            }),
            res,
            proxyDeps(fakeFetch),
        );
        expect(res.statusCode).to.equal(404);
        expect(fakeFetch.calls).to.have.lengthOf(0);
    });

    it('gate order: 401 before allowlist validation; upstream untouched', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest(
                { credentialId, provider: 'openai', path: '/off-list', body: {} },
                {},
            ),
            res,
            proxyDeps(fakeFetch),
        );
        expect(res.statusCode).to.equal(401);
        expect(fakeFetch.calls).to.have.lengthOf(0);
    });

    it('passes a 302 upstream through without following the redirect', async () => {
        const { proxyDeps, credentialId } = await seededVault();
        const fakeFetch = new FakeFetch();
        const upstreamBody = '{"redirect":true}';
        fakeFetch.responseFactory = () =>
            new Response(upstreamBody, {
                status: 302,
                headers: { 'Content-Type': 'application/json', Location: 'https://elsewhere.example/x' },
            });
        const res = new FakeResponse();
        await handleByokProxyRequest(
            proxyRequest({
                credentialId,
                provider: 'openai',
                path: '/chat/completions',
                body: { model: 'gpt-5' },
            }),
            res,
            proxyDeps(fakeFetch),
        );
        expect(fakeFetch.calls).to.have.lengthOf(1);
        expect(fakeFetch.calls[0].init.redirect).to.equal('manual');
        expect(res.writeHeadStatus).to.equal(302);
        expect(res.bodyText()).to.equal(upstreamBody);
    });
});
