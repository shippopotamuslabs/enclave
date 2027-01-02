import { randomBytes } from 'node:crypto';
import { expect } from 'chai';
import { EventEmitter } from 'node:events';
import 'mocha';
import { InMemoryCallableRateLimiter } from '../security/callableGuard';
import {
    createFakeKmsEnvelopeClient,
    delegatingByokVaultStore,
    InMemoryByokVaultStore,
} from './byokTestFakes';
import {
    ByokVaultDeps,
    createFirestoreByokVaultStore,
    handleByokCacCredentialRestore,
    handleByokCredentialDelete,
    handleByokCredentialEnroll,
    handleByokCredentialUpdate,
    openByokApiKey,
    sealByokApiKey,
} from './byokVault';
import {
    BYOK_CAC_BACKUP_PROVIDER_ID,
    isByokProviderId,
    isByokVaultProviderId,
} from './byokProviderMatrix';
import {
    ByokVaultCredentialRecord,
    ByokVaultStore,
} from './byokVaultStore';

const API_KEY = 'sk-' + 'test-byok-key-do-not-log';
const CAC_PASSWORD = 'cac-mcp-test-password-do-not-log';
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

function countingStore(inner: InMemoryByokVaultStore): {
    store: ByokVaultStore;
    calls: { put: number; get: number; delete: number };
} {
    const calls = { put: 0, get: 0, delete: 0 };
    const store = delegatingByokVaultStore(inner, {
        put: async (uid, record) => {
            calls.put += 1;
            return inner.put(uid, record);
        },
        get: async (uid, id) => {
            calls.get += 1;
            return inner.get(uid, id);
        },
        delete: async (uid, id) => {
            calls.delete += 1;
            return inner.delete(uid, id);
        },
    });
    return { store, calls };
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

    async function enrollOpenai(
        deps: ByokVaultDeps,
        body: Record<string, unknown>,
    ): Promise<FakeResponse> {
        const res = new FakeResponse();
        await handleByokCredentialEnroll(enrollRequest(body), res, deps);
        return res;
    }

    it('same key enrolled twice returns the same id and stores one record', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, { provider: 'openai', apiKey: API_KEY });
        const second = await enrollOpenai(deps, { provider: 'openai', apiKey: API_KEY });
        expect(first.statusCode).to.equal(200);
        expect(second.statusCode).to.equal(200);
        const firstId = (first.jsonBody as { id: string }).id;
        const secondId = (second.jsonBody as { id: string }).id;
        expect(secondId).to.equal(firstId);
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(1);
    });

    it('same key with a different label returns the existing credential', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, {
            provider: 'openai',
            label: 'First',
            apiKey: API_KEY,
        });
        const second = await enrollOpenai(deps, {
            provider: 'openai',
            label: 'Second',
            apiKey: API_KEY,
        });
        const firstId = (first.jsonBody as { id: string }).id;
        expect((second.jsonBody as { id: string }).id).to.equal(firstId);
        expect((second.jsonBody as { id: string; label: string }).label).to.equal('Second');
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(1);
        expect((await store.get('user-a', firstId))?.label).to.equal('Second');
    });

    it('different key for the same provider without supersedes coexists', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, { provider: 'openai', apiKey: API_KEY });
        const second = await enrollOpenai(deps, {
            provider: 'openai',
            apiKey: 'sk-other-key-do-not-log',
        });
        expect(first.statusCode).to.equal(200);
        expect(second.statusCode).to.equal(200);
        expect((second.jsonBody as { id: string }).id).to.not.equal(
            (first.jsonBody as { id: string }).id,
        );
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(2);
    });

    it('rotation with supersedes deletes the old credential', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, { provider: 'openai', apiKey: API_KEY });
        const firstId = (first.jsonBody as { id: string }).id;
        const second = await enrollOpenai(deps, {
            provider: 'openai',
            apiKey: 'sk-rotated-key-do-not-log',
            supersedesCredentialId: firstId,
        });
        expect(second.statusCode).to.equal(200);
        expect(await store.get('user-a', firstId)).to.equal(undefined);
        const records = await store.listByProvider('user-a', 'openai');
        expect(records.length).to.equal(1);
        expect(records[0].id).to.equal((second.jsonBody as { id: string }).id);
    });

    it('supersedes naming a different provider leaves that record untouched', async () => {
        const { deps, store } = makeDeps();
        const falRes = await enrollOpenai(deps, { provider: 'fal', apiKey: API_KEY });
        const falId = (falRes.jsonBody as { id: string }).id;
        const res = await enrollOpenai(deps, {
            provider: 'openai',
            apiKey: 'sk-other-key-do-not-log',
            supersedesCredentialId: falId,
        });
        expect(res.statusCode).to.equal(200);
        expect(await store.get('user-a', falId)).to.not.equal(undefined);
    });

    it('supersedes equal to the dedupe hit does not delete the survivor', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, { provider: 'openai', apiKey: API_KEY });
        const firstId = (first.jsonBody as { id: string }).id;
        const second = await enrollOpenai(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            supersedesCredentialId: firstId,
        });
        expect(second.statusCode).to.equal(200);
        expect((second.jsonBody as { id: string }).id).to.equal(firstId);
        expect(await store.get('user-a', firstId)).to.not.equal(undefined);
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(1);
    });

    it('malformed supersedesCredentialId returns 400 with zero store writes', async () => {
        const { deps, store } = makeDeps();
        const counting = countingStore(store);
        const res = await enrollOpenai(
            { ...deps, store: counting.store },
            {
                provider: 'openai',
                apiKey: API_KEY,
                supersedesCredentialId: 'bad/id',
            },
        );
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        expect(counting.calls.put).to.equal(0);
        expect(counting.calls.delete).to.equal(0);
    });

    it('cac same password enrolled twice returns the existing record', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollOpenai(deps, {
            provider: BYOK_CAC_BACKUP_PROVIDER_ID,
            apiKey: CAC_PASSWORD,
        });
        const second = await enrollOpenai(deps, {
            provider: BYOK_CAC_BACKUP_PROVIDER_ID,
            apiKey: CAC_PASSWORD,
        });
        expect(first.statusCode).to.equal(200);
        expect(second.statusCode).to.equal(200);
        expect((second.jsonBody as { id: string }).id).to.equal(
            (first.jsonBody as { id: string }).id,
        );
        expect(
            (await store.listByProvider('user-a', BYOK_CAC_BACKUP_PROVIDER_ID)).length,
        ).to.equal(1);
    });
});

describe('byokCacCredentialRestore / cac backup kind (ENC-1100)', () => {
    async function enrollCac(
        deps: ByokVaultDeps,
        password: string = CAC_PASSWORD,
    ): Promise<FakeResponse> {
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: BYOK_CAC_BACKUP_PROVIDER_ID, label: 'CAC', apiKey: password }),
            res,
            deps,
        );
        return res;
    }

    it('cac is a vault kind but never a chat provider', () => {
        expect(BYOK_CAC_BACKUP_PROVIDER_ID).to.equal('cac');
        expect(isByokVaultProviderId('cac')).to.equal(true);
        expect(isByokProviderId('cac')).to.equal(false);
    });

    it('enrolls a cac backup with no plaintext at rest and restores it to its owner', async () => {
        const { deps, store } = makeDeps();
        const enrollRes = await enrollCac(deps);
        expect(enrollRes.statusCode).to.equal(200);
        const body = enrollRes.jsonBody as { id: string; provider: string };
        expect(body.provider).to.equal('cac');
        expect(JSON.stringify(enrollRes.jsonBody)).to.not.include(CAC_PASSWORD);

        const stored = await store.get('user-a', body.id);
        expect(stored?.provider).to.equal('cac');
        expect(JSON.stringify(stored)).to.not.include(CAC_PASSWORD);
        expect(await openByokApiKey(deps.kms, stored!)).to.equal(CAC_PASSWORD);

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(enrollRequest({}), restoreRes, deps);
        expect(restoreRes.statusCode).to.equal(200);
        const restored = restoreRes.jsonBody as {
            id: string;
            provider: string;
            password: string;
        };
        expect(restored.id).to.equal(body.id);
        expect(restored.provider).to.equal('cac');
        expect(restored.password).to.equal(CAC_PASSWORD);
    });

    it('restores the newest cac backup when several exist', async () => {
        // Distinct per-enrollment timestamps: this asserts newest
        // (maximum createdAtMs) selection, not a tie accident.
        let nowMs = 1_700_000_000_000;
        const { deps } = makeDeps({ nowMs: () => nowMs });
        await enrollCac(deps, 'cac-old-password');
        nowMs += 1_000;
        await enrollCac(deps, 'cac-new-password');

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(enrollRequest({}), restoreRes, deps);

        expect(restoreRes.statusCode).to.equal(200);
        expect((restoreRes.jsonBody as { password: string }).password).to.equal(
            'cac-new-password',
        );
    });

    it('wrong kind: an openai-only vault answers 404 and never returns the provider key', async () => {
        const { deps } = makeDeps();
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        expect(enrollRes.statusCode).to.equal(200);

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(enrollRequest({}), restoreRes, deps);

        expect(restoreRes.statusCode).to.equal(404);
        expect(restoreRes.errorBody().error.code).to.equal('credential_not_found');
        expect(JSON.stringify(restoreRes.jsonBody)).to.not.include(API_KEY);
    });

    it('deleted cac backup restores as 404', async () => {
        const { deps, store } = makeDeps();
        const enrollRes = await enrollCac(deps);
        const id = (enrollRes.jsonBody as { id: string }).id;
        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(enrollRequest({ credentialId: id }), deleteRes, deps);
        expect(deleteRes.statusCode).to.equal(200);
        expect(await store.get('user-a', id)).to.equal(undefined);

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(enrollRequest({}), restoreRes, deps);
        expect(restoreRes.statusCode).to.equal(404);
        expect(restoreRes.errorBody().error.code).to.equal('credential_not_found');
    });

    it('gate order: unauthenticated restore is 401 before any lookup', async () => {
        const { deps } = makeDeps();
        await enrollCac(deps);

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(enrollRequest({}, {}), restoreRes, deps);

        expect(restoreRes.statusCode).to.equal(401);
        expect(restoreRes.errorBody().error.code).to.equal('unauthenticated');
        expect(JSON.stringify(restoreRes.jsonBody)).to.not.include(CAC_PASSWORD);
    });

    it('another user gets 404 for the cac backup (tenant isolation by path)', async () => {
        const { deps } = makeDeps();
        await enrollCac(deps);

        const restoreRes = new FakeResponse();
        await handleByokCacCredentialRestore(
            enrollRequest({}, { authorization: 'Bearer ' + 'token' + '-b' }),
            restoreRes,
            deps,
        );

        expect(restoreRes.statusCode).to.equal(404);
        expect(JSON.stringify(restoreRes.jsonBody)).to.not.include(CAC_PASSWORD);
    });

    it('delete by cac kind removes every caller cac row and keeps other kinds', async () => {
        const { deps, store } = makeDeps();
        const first = await enrollCac(deps, 'cac-one-password');
        const second = await enrollCac(deps, 'cac-two-password');
        const openaiRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            openaiRes,
            deps,
        );
        const openaiId = (openaiRes.jsonBody as { id: string }).id;
        const asB = { authorization: 'Bearer ' + 'token' + '-b' };
        const bEnrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest(
                { provider: BYOK_CAC_BACKUP_PROVIDER_ID, apiKey: 'cac-b-password' },
                asB,
            ),
            bEnrollRes,
            deps,
        );
        const bId = (bEnrollRes.jsonBody as { id: string }).id;

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({ provider: BYOK_CAC_BACKUP_PROVIDER_ID }),
            deleteRes,
            deps,
        );

        expect(deleteRes.statusCode).to.equal(200);
        expect(deleteRes.jsonBody).to.deep.equal({
            deleted: true,
            provider: 'cac',
            deletedCount: 2,
        });
        expect(await store.get('user-a', (first.jsonBody as { id: string }).id)).to.equal(undefined);
        expect(await store.get('user-a', (second.jsonBody as { id: string }).id)).to.equal(undefined);
        expect(await store.get('user-a', openaiId)).to.not.equal(undefined);
        expect(await store.get('user-b', bId)).to.not.equal(undefined);
    });

    it('delete by cac kind with exceptCredentialId keeps only the named row', async () => {
        const { deps, store } = makeDeps();
        const oldRes = await enrollCac(deps, 'cac-old-password');
        const newRes = await enrollCac(deps, 'cac-new-password');
        const newId = (newRes.jsonBody as { id: string }).id;

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({
                provider: BYOK_CAC_BACKUP_PROVIDER_ID,
                exceptCredentialId: newId,
            }),
            deleteRes,
            deps,
        );

        expect(deleteRes.statusCode).to.equal(200);
        expect((deleteRes.jsonBody as { deletedCount: number }).deletedCount).to.equal(1);
        expect(
            await store.get('user-a', (oldRes.jsonBody as { id: string }).id),
        ).to.equal(undefined);
        expect(await store.get('user-a', newId)).to.not.equal(undefined);
    });

    it('delete by cac kind with no caller cac rows is 404', async () => {
        const { deps } = makeDeps();
        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({ provider: BYOK_CAC_BACKUP_PROVIDER_ID }),
            deleteRes,
            deps,
        );
        expect(deleteRes.statusCode).to.equal(404);
        expect(deleteRes.errorBody().error.code).to.equal('credential_not_found');
    });

    it('delete by a non-cac provider kind is 400 and deletes nothing', async () => {
        const { deps, store } = makeDeps();
        const cacRes = await enrollCac(deps);
        const cacId = (cacRes.jsonBody as { id: string }).id;

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({ provider: 'openai' }),
            deleteRes,
            deps,
        );

        expect(deleteRes.statusCode).to.equal(400);
        expect(deleteRes.errorBody().error.code).to.equal('invalid_request');
        expect(await store.get('user-a', cacId)).to.not.equal(undefined);
    });

    it('delete by cac kind with a malformed exceptCredentialId is 400', async () => {
        const { deps, store } = makeDeps();
        const cacRes = await enrollCac(deps);
        const cacId = (cacRes.jsonBody as { id: string }).id;

        const deleteRes = new FakeResponse();
        await handleByokCredentialDelete(
            enrollRequest({
                provider: BYOK_CAC_BACKUP_PROVIDER_ID,
                exceptCredentialId: 'a/b',
            }),
            deleteRes,
            deps,
        );

        expect(deleteRes.statusCode).to.equal(400);
        expect(deleteRes.errorBody().error.code).to.equal('invalid_request');
        expect(await store.get('user-a', cacId)).to.not.equal(undefined);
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

    it('malformed credentialId is 400 invalid_request with zero store calls (ENC-1020)', async () => {
        const { deps, store } = makeDeps();
        const { store: counting, calls } = countingStore(store);
        const countingDeps = { ...deps, store: counting };
        for (const credentialId of ['a/b', '..', '', '__x__', 42, null]) {
            const res = new FakeResponse();
            await handleByokCredentialDelete(
                enrollRequest({ credentialId }),
                res,
                countingDeps,
            );
            expect(res.statusCode, String(credentialId)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        expect(calls.put).to.equal(0);
        expect(calls.get).to.equal(0);
        expect(calls.delete).to.equal(0);
    });
});

describe('Firestore vault store credential-id funnel guard (ENC-1020)', () => {
    function makeFakeFirestore() {
        const touched: {
            collection: number;
            doc: number;
            setData?: Record<string, unknown>;
            snapData?: Record<string, unknown>;
        } = { collection: 0, doc: 0 };
        const docRef = {
            set: async (data?: Record<string, unknown>): Promise<void> => {
                touched.setData = data;
            },
            get: async (): Promise<{ exists: boolean; data: () => Record<string, unknown> | undefined }> => ({
                exists: touched.snapData !== undefined,
                data: () => touched.snapData,
            }),
            delete: async (): Promise<void> => undefined,
        };
        const credentialCollection = {
            doc: (_id: string) => {
                touched.doc += 1;
                return docRef;
            },
        };
        const userDoc = {
            collection: (_name: string) => credentialCollection,
        };
        const usersCollection = {
            doc: (_id: string) => {
                touched.doc += 1;
                return userDoc;
            },
        };
        const firestore = {
            collection: (_name: string) => {
                touched.collection += 1;
                return usersCollection;
            },
        };
        return {
            firestore: firestore as unknown as Parameters<
                typeof createFirestoreByokVaultStore
            >[0],
            touched,
        };
    }

    it('get/delete with invalid ids return undefined/false without touching Firestore', async () => {
        const { firestore, touched } = makeFakeFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        for (const bad of ['a/b', '..', '', '__x__', 'a b', 'users/x']) {
            expect(await store.get('user-a', bad), bad).to.equal(undefined);
            expect(await store.delete('user-a', bad), bad).to.equal(false);
        }
        expect(touched.collection).to.equal(0);
        expect(touched.doc).to.equal(0);
    });

    it('put with an invalid id throws without touching Firestore', async () => {
        const { firestore, touched } = makeFakeFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        const record: ByokVaultCredentialRecord = {
            id: 'a/b',
            provider: 'openai',
            label: '',
            wrappedDekB64: '',
            nonceB64: '',
            ciphertextB64: '',
            createdAtMs: 0,
        };
        let thrown: unknown;
        try {
            await store.put('user-a', record);
        } catch (error) {
            thrown = error;
        }
        expect(thrown).to.be.instanceOf(Error);
        expect(String(thrown)).to.contain('invalid credential id');
        expect(touched.collection).to.equal(0);
        expect(touched.doc).to.equal(0);
    });

    it('valid ids still reach Firestore', async () => {
        const { firestore, touched } = makeFakeFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        expect(await store.get('user-a', 'cred-1')).to.equal(undefined);
        expect(touched.collection).to.equal(1);
        expect(touched.doc).to.equal(2);
    });

    it('put writes baseUrl/openaiApiMode only when set (ENC-1499)', async () => {
        const { firestore, touched } = makeFakeFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        const base: ByokVaultCredentialRecord = {
            id: 'cred-1',
            provider: 'openai',
            label: '',
            wrappedDekB64: '',
            nonceB64: '',
            ciphertextB64: '',
            createdAtMs: 0,
        };
        await store.put('user-a', {
            ...base,
            baseUrl: 'https://proxy.example.com/v1',
            openaiApiMode: 'chat_completions',
        });
        expect(touched.setData?.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(touched.setData?.openaiApiMode).to.equal('chat_completions');

        await store.put('user-a', base);
        expect(touched.setData).to.not.have.property('baseUrl');
        expect(touched.setData).to.not.have.property('openaiApiMode');
    });

    it('get maps stored custom fields and drops malformed ones', async () => {
        const { firestore, touched } = makeFakeFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        touched.snapData = {
            provider: 'openai',
            label: 'Main',
            wrappedDekB64: 'w',
            nonceB64: 'n',
            ciphertextB64: 'c',
            createdAtMs: 7,
            baseUrl: 'https://proxy.example.com/v1',
            openaiApiMode: 'responses',
        };
        const record = await store.get('user-a', 'cred-1');
        expect(record?.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(record?.openaiApiMode).to.equal('responses');

        touched.snapData = {
            ...touched.snapData,
            baseUrl: 42,
            openaiApiMode: 'bogus',
        };
        const malformed = await store.get('user-a', 'cred-1');
        expect(malformed?.baseUrl).to.equal(undefined);
        expect(malformed?.openaiApiMode).to.equal(undefined);
    });
});

describe('byokCredentialEnroll custom base URL and API mode (ENC-1499)', () => {
    const publicResolver = async (): Promise<string[]> => ['93.184.216.34'];
    const privateResolver = async (): Promise<string[]> => ['10.0.0.5'];

    function enroll(
        deps: ByokVaultDeps,
        body: Record<string, unknown>,
    ): Promise<FakeResponse> {
        const res = new FakeResponse();
        return handleByokCredentialEnroll(enrollRequest(body), res, deps).then(() => res);
    }

    it('enrolls openai with a normalized custom baseUrl and a mode', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const res = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1/',
            openaiApiMode: 'chat_completions',
        });
        expect(res.statusCode).to.equal(200);
        res.expectNoApiKey();
        const body = res.jsonBody as { id: string; baseUrl?: string; openaiApiMode?: string };
        expect(body.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(body.openaiApiMode).to.equal('chat_completions');
        const stored = await store.get('user-a', body.id);
        expect(stored?.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(stored?.openaiApiMode).to.equal('chat_completions');
        expect(JSON.stringify(stored)).to.not.include(API_KEY);
    });

    it('metadata omits fields that were never set', async () => {
        const { deps } = makeDeps({ customBaseUrlResolver: publicResolver });
        const withUrl = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1',
        });
        expect(withUrl.statusCode).to.equal(200);
        expect(withUrl.jsonBody).to.not.have.property('openaiApiMode');

        const canonical = await enroll(deps, {
            provider: 'openai',
            apiKey: 'sk-' + 'second-key',
        });
        expect(canonical.jsonBody).to.not.have.property('baseUrl');
        expect(canonical.jsonBody).to.not.have.property('openaiApiMode');
    });

    it('enrolls anthropic with a custom baseUrl', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const res = await enroll(deps, {
            provider: 'anthropic',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1',
        });
        expect(res.statusCode).to.equal(200);
        const id = (res.jsonBody as { id: string }).id;
        expect((await store.get('user-a', id))?.baseUrl).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('rejects a custom baseUrl for providers other than openai/anthropic', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        for (const provider of ['google', 'openrouter', 'xai', 'fal', 'cac']) {
            const res = await enroll(deps, {
                provider,
                apiKey: API_KEY,
                baseUrl: 'https://proxy.example.com/v1',
            });
            expect(res.statusCode, provider).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
            expect(
                (await store.listByProvider('user-a', provider as never)).length,
                provider,
            ).to.equal(0);
        }
    });

    it('rejects an API mode for any provider other than openai', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        for (const provider of ['anthropic', 'google']) {
            const res = await enroll(deps, {
                provider,
                apiKey: API_KEY,
                openaiApiMode: 'responses',
            });
            expect(res.statusCode, provider).to.equal(400);
            expect(
                (await store.listByProvider('user-a', provider as never)).length,
                provider,
            ).to.equal(0);
        }
    });

    it('rejects an unknown API mode value', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const res = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            openaiApiMode: 'completions',
        });
        expect(res.statusCode).to.equal(400);
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(0);
    });

    it('rejects a structurally invalid or DNS-blocked baseUrl and stores nothing', async () => {
        const structural = makeDeps({ customBaseUrlResolver: publicResolver });
        const httpRes = await enroll(structural.deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'http://proxy.example.com/v1',
        });
        expect(httpRes.statusCode).to.equal(400);
        expect((await structural.store.listByProvider('user-a', 'openai')).length).to.equal(0);

        const dnsBlocked = makeDeps({ customBaseUrlResolver: privateResolver });
        const dnsRes = await enroll(dnsBlocked.deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1',
        });
        expect(dnsRes.statusCode).to.equal(400);
        expect((await dnsBlocked.store.listByProvider('user-a', 'openai')).length).to.equal(0);
    });

    it('same key and same custom fields dedupes; differing fields do not', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const first = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1',
            openaiApiMode: 'responses',
        });
        const same = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1/',
            openaiApiMode: 'responses',
        });
        const firstId = (first.jsonBody as { id: string }).id;
        expect((same.jsonBody as { id: string }).id).to.equal(firstId);
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(1);

        const otherMode = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            baseUrl: 'https://proxy.example.com/v1',
            openaiApiMode: 'chat_completions',
        });
        expect((otherMode.jsonBody as { id: string }).id).to.not.equal(firstId);

        const canonical = await enroll(deps, { provider: 'openai', apiKey: API_KEY });
        expect((canonical.jsonBody as { id: string }).id).to.not.equal(firstId);
        expect((canonical.jsonBody as { id: string }).id).to.not.equal(
            (otherMode.jsonBody as { id: string }).id,
        );
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(3);
    });
});

describe('byokCredentialUpdate (ENC-1499)', () => {
    const publicResolver = async (): Promise<string[]> => ['93.184.216.34'];
    const privateResolver = async (): Promise<string[]> => ['10.0.0.5'];

    async function update(
        deps: ByokVaultDeps,
        body: Record<string, unknown>,
        headers?: { authorization?: string },
    ): Promise<FakeResponse> {
        const res = new FakeResponse();
        await handleByokCredentialUpdate(enrollRequest(body, headers), res, deps);
        return res;
    }

    async function enrollCustom(deps: ByokVaultDeps): Promise<string> {
        const res = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({
                provider: 'openai',
                label: 'Main',
                apiKey: API_KEY,
                baseUrl: 'https://proxy.example.com/v1',
                openaiApiMode: 'responses',
            }),
            res,
            deps,
        );
        expect(res.statusCode).to.equal(200);
        return (res.jsonBody as { id: string }).id;
    }

    it('label-only update keeps the custom fields and returns no secret', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const res = await update(deps, { credentialId: id, label: 'Renamed' });
        expect(res.statusCode).to.equal(200);
        res.expectNoApiKey();
        const body = res.jsonBody as { label: string; baseUrl?: string; openaiApiMode?: string };
        expect(body.label).to.equal('Renamed');
        expect(body.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(body.openaiApiMode).to.equal('responses');
        const stored = await store.get('user-a', id);
        expect(stored?.label).to.equal('Renamed');
        expect(JSON.stringify(stored)).to.not.include(API_KEY);
    });

    it('sets and toggles the API mode, then clears it with null', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const toggled = await update(deps, { credentialId: id, openaiApiMode: 'chat_completions' });
        expect(toggled.statusCode).to.equal(200);
        expect((await store.get('user-a', id))?.openaiApiMode).to.equal('chat_completions');

        const cleared = await update(deps, { credentialId: id, openaiApiMode: null });
        expect(cleared.statusCode).to.equal(200);
        expect(cleared.jsonBody).to.not.have.property('openaiApiMode');
        expect(await store.get('user-a', id)).to.not.have.property('openaiApiMode');
    });

    it('clears the custom base URL with null and with an empty string', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const byNull = await update(deps, { credentialId: id, baseUrl: null });
        expect(byNull.statusCode).to.equal(200);
        expect(byNull.jsonBody).to.not.have.property('baseUrl');
        expect(await store.get('user-a', id)).to.not.have.property('baseUrl');

        const reset = await update(deps, {
            credentialId: id,
            baseUrl: 'https://proxy.example.com/v2',
        });
        expect(reset.statusCode).to.equal(200);
        const byEmpty = await update(deps, { credentialId: id, baseUrl: '' });
        expect(byEmpty.statusCode).to.equal(200);
        expect(await store.get('user-a', id)).to.not.have.property('baseUrl');
    });

    it('sets a custom base URL on a canonical credential', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'openai', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        const id = (enrollRes.jsonBody as { id: string }).id;
        const res = await update(deps, {
            credentialId: id,
            baseUrl: 'https://proxy.example.com/v1/',
        });
        expect(res.statusCode).to.equal(200);
        expect((await store.get('user-a', id))?.baseUrl).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('rejects setting a base URL on a google credential and leaves it unchanged', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'google', label: 'G', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        const id = (enrollRes.jsonBody as { id: string }).id;
        const res = await update(deps, {
            credentialId: id,
            baseUrl: 'https://proxy.example.com/v1',
        });
        expect(res.statusCode).to.equal(400);
        expect(res.errorBody().error.code).to.equal('invalid_request');
        const stored = await store.get('user-a', id);
        expect(stored?.label).to.equal('G');
        expect(stored).to.not.have.property('baseUrl');
    });

    it('rejects setting an API mode on an anthropic credential', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const enrollRes = new FakeResponse();
        await handleByokCredentialEnroll(
            enrollRequest({ provider: 'anthropic', apiKey: API_KEY }),
            enrollRes,
            deps,
        );
        const id = (enrollRes.jsonBody as { id: string }).id;
        const res = await update(deps, { credentialId: id, openaiApiMode: 'responses' });
        expect(res.statusCode).to.equal(400);
        expect(await store.get('user-a', id)).to.not.have.property('openaiApiMode');
    });

    it('rejects invalid values without mutating the record', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        for (const body of [
            { credentialId: id, baseUrl: 'http://proxy.example.com/v1' },
            { credentialId: id, baseUrl: 'https://169.254.169.254/v1' },
            { credentialId: id, baseUrl: 42 },
            { credentialId: id, openaiApiMode: 'bogus' },
            { credentialId: id, openaiApiMode: 42 },
            { credentialId: id, label: 'x'.repeat(81) },
            { credentialId: id, label: 42 },
        ]) {
            const res = await update(deps, body);
            expect(res.statusCode, JSON.stringify(body)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
        const stored = await store.get('user-a', id);
        expect(stored?.baseUrl).to.equal('https://proxy.example.com/v1');
        expect(stored?.openaiApiMode).to.equal('responses');
        expect(stored?.label).to.equal('Main');
    });

    it('rejects a base URL whose DNS answers are private', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const res = await update(
            { ...deps, customBaseUrlResolver: privateResolver },
            { credentialId: id, baseUrl: 'https://other.example.com/v1' },
        );
        expect(res.statusCode).to.equal(400);
        expect((await store.get('user-a', id))?.baseUrl).to.equal(
            'https://proxy.example.com/v1',
        );
    });

    it('missing credential is 404; malformed credentialId is 400', async () => {
        const { deps } = makeDeps({ customBaseUrlResolver: publicResolver });
        const missing = await update(deps, { credentialId: 'cred-999', label: 'X' });
        expect(missing.statusCode).to.equal(404);
        expect(missing.errorBody().error.code).to.equal('credential_not_found');

        for (const credentialId of ['a/b', '', '__x__', 42, null]) {
            const res = await update(deps, { credentialId, label: 'X' });
            expect(res.statusCode, String(credentialId)).to.equal(400);
            expect(res.errorBody().error.code).to.equal('invalid_request');
        }
    });

    it('another user gets 404 (tenant isolation by path)', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const res = await update(
            deps,
            { credentialId: id, label: 'Hijack' },
            { authorization: 'Bearer ' + 'token' + '-b' },
        );
        expect(res.statusCode).to.equal(404);
        expect((await store.get('user-a', id))?.label).to.equal('Main');
    });

    it('unauthenticated update is 401 before any lookup', async () => {
        const { deps } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const res = await update(deps, { credentialId: id, label: 'X' }, {});
        expect(res.statusCode).to.equal(401);
        expect(res.errorBody().error.code).to.equal('unauthenticated');
    });

    it('a no-field update is an idempotent 200', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const id = await enrollCustom(deps);
        const res = await update(deps, { credentialId: id });
        expect(res.statusCode).to.equal(200);
        expect((await store.get('user-a', id))?.label).to.equal('Main');
    });
});


