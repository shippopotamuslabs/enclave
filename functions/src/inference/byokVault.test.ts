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
    handleByokCredentialDelete,
    handleByokCredentialEnroll,
    openByokApiKey,
    sealByokApiKey,
} from './byokVault';

const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const VALID_TOKEN = 'valid-' + 'token';
const VALID_AUTH_HEADER = 'Bearer ' + VALID_TOKEN;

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
    ended = false;

    status(code: number): this {
        this.statusCode = code;
        return this;
    }

    json(body: unknown): void {
        this.jsonBody = body;
        this.headersSent = true;
    }

    writeHead(): void {
        this.headersSent = true;
    }

    write(): boolean {
        this.headersSent = true;
        return true;
    }

    end(): void {
        this.ended = true;
        this.headersSent = true;
    }

    errorBody(): { error: { code: string; message: string } } {
        return this.jsonBody as { error: { code: string; message: string } };
    }

    expectNoApiKey(): void {
        expect(JSON.stringify(this.jsonBody ?? '')).to.not.include(API_KEY);
    }
}

function makeDeps(overrides: Partial<ByokVaultDeps> = {}): {
    deps: ByokVaultDeps;
    store: InMemoryByokVaultStore;
} {
    const store = new InMemoryByokVaultStore();
    let sequence = 0;
    const deps: ByokVaultDeps = {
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
                throw Object.assign(new Error('no entitlement'), {
                    code: 'permission-denied',
                });
            }
        },
        rateLimiter: new InMemoryCallableRateLimiter(),
        store,
        kms: createFakeKmsEnvelopeClient(randomBytes(32)),
        nowMs: () => 1_700_000_000_000,
        newId: () => `cred-${++sequence}`,
        ...overrides,
    };
    return { deps, store };
}

function enrollRequest(body: unknown, headers?: { authorization?: string }): FakeRequest {
    return new FakeRequest({
        body,
        ...(headers ? { headers } : {}),
    });
}

describe('byokVault envelope', () => {
    it('seals with real AES-GCM + fake KMS wrap: ciphertext differs, roundtrip restores', async () => {
        const kms = createFakeKmsEnvelopeClient(randomBytes(32));
        const sealed = await sealByokApiKey(kms, API_KEY);
        expect(Buffer.from(sealed.ciphertextB64, 'base64').toString('utf8')).to.not.equal(API_KEY);
        expect(sealed.wrappedDekB64).to.not.include(API_KEY);
        const opened = await openByokApiKey(kms, sealed);
        expect(opened).to.equal(API_KEY);
    });

    it('rejects opening under a different KMS master key', async () => {
        const sealed = await sealByokApiKey(
            createFakeKmsEnvelopeClient(randomBytes(32)),
            API_KEY,
        );
        let failed = false;
        try {
            await openByokApiKey(createFakeKmsEnvelopeClient(randomBytes(32)), sealed);
        } catch {
            failed = true;
        }
        expect(failed).to.equal(true);
    });
});

describe('byokCredentialEnroll', () => {
    it('enrolls and returns metadata only; stored record holds no plaintext', async () => {
        const { deps, store } = makeDeps();
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', label: 'Main', apiKey: API_KEY }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        res.expectNoApiKey();
        const body = res.jsonBody as { id: string; provider: string; label: string };
        expect(body.provider).to.equal('openai');
        expect(body.label).to.equal('Main');

        const stored = await store.get('user-a', body.id);
        expect(stored).to.not.equal(undefined);
        expect(JSON.stringify(stored)).to.not.include(API_KEY);
        expect(await openByokApiKey(deps.kms, stored!)).to.equal(API_KEY);
    });

    it('seals the trimmed key: padded key roundtrips to trimmed value', async () => {
        const { deps, store } = makeDeps();
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: `  ${API_KEY}  ` }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        const id = (res.jsonBody as { id: string }).id;
        const stored = await store.get('user-a', id);
        expect(await openByokApiKey(deps.kms, stored!)).to.equal(API_KEY);
    });

    it('rejects keys with ASCII control chars or internal spaces with 400', async () => {
        const { deps } = makeDeps();
        for (const apiKey of ['sk-test\u0001key', 'sk-test key', 'sk-test\tkey']) {
            const res = new FakeResponse();
            await handleByokCredentialEnroll(
                enrollRequest({ provider: 'openai', apiKey }),
                res,
                deps,
            );
            expect(res.statusCode, JSON.stringify(apiKey)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
    });

    it('enrolls a fal media credential (ENC-1164 media row)', async () => {
        const { deps, store } = makeDeps();
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'fal', apiKey: API_KEY }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        const body = res.jsonBody as { id: string; provider: string };
        expect(body.provider).to.equal('fal');
        const stored = await store.get('user-a', body.id);
        expect(stored?.provider).to.equal('fal');
        expect(await openByokApiKey(deps.kms, stored!)).to.equal(API_KEY);
    });

    it('rejects unknown provider, blank key, and over-cap key with 400', async () => {
        const { deps } = makeDeps();
        for (const body of [
            { provider: 'higgsfield', apiKey: API_KEY },
            { provider: 'constructor', apiKey: API_KEY },
            { provider: '__proto__', apiKey: API_KEY },
            { provider: 'toString', apiKey: API_KEY },
            { provider: 'openai', apiKey: '   ' },
            { provider: 'openai', apiKey: 'x'.repeat(1025) },
            { provider: 'openai' },
        ]) {
            const res = new FakeResponse();
            await handleByokCredentialEnroll(enrollRequest(body), res, deps);
            expect(res.statusCode, JSON.stringify(body)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            res.expectNoApiKey();
        }
    });

    it('gate order: 401 unauthenticated before entitlement/validation', async () => {
        const { deps } = makeDeps();
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'nope' }, {}),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
    });

    it('gate order: 403 entitlement_required for unentitled user', async () => {
        const { deps } = makeDeps();
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest(
                { provider: 'openai', apiKey: API_KEY },
                { authorization: 'Bearer token-b' },
            ),
            res,
            {
                ...deps,
                assertEntitled: async () => {
                    throw Object.assign(new Error('nope'), { code: 'permission-denied' });
                },
            },
        );
        expect(res.statusCode).to.equal(403);
        expect(res.errorBody().error.code).to.equal('entitlement_required');
    });

    it('gate order: 429 rate_limited when the shared bucket is exhausted', async () => {
        const { deps } = makeDeps({
            rateLimiter: {
                assertAndRecord: async () => {
                    throw Object.assign(new Error('slow down'), {
                        code: 'resource-exhausted',
                    });
                },
            },
        });
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(429);
        expect(res.errorBody().error.code).to.equal('rate_limited');
    });
});

describe('byokCredentialDelete tenant isolation', () => {
    it('user B cannot delete or see user A credential', async () => {
        const { deps, store } = makeDeps();
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        const id = (enrollRes.jsonBody as { id: string }).id;
        const asB = { authorization: 'Bearer token-b' };

        expect(await store.get('user-b', id)).to.equal(undefined);

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({ credentialId: id }, asB),
            deleteRes,
            deps,
        );
        expect(deleteRes.statusCode).to.equal(404);
        expect(deleteRes.errorBody().error.code).to.equal('credential_not_found');
        expect(await store.get('user-a', id)).to.not.equal(undefined);
    });

    it('owner delete removes the credential; second delete is 404', async () => {
        const { deps, store } = makeDeps();
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        const id = (enrollRes.jsonBody as { id: string }).id;

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(enrollRequest({ credentialId: id }), deleteRes, deps);
        expect(deleteRes.statusCode).to.equal(200);
        expect(await store.get('user-a', id)).to.equal(undefined);

        const againRes = new FakeResponse();
        await handleByokCredentialDelete(enrollRequest({ credentialId: id }), againRes, deps);
        expect(againRes.statusCode).to.equal(404);
    });
});
