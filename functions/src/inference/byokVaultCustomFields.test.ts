import { expect } from 'chai';
import 'mocha';
import {
    FAKE_BYOK_API_KEY as API_KEY,
    FakeVaultResponse as FakeResponse,
    fakeVaultRequest as enrollRequest,
    makeFakeByokVaultDeps as makeDeps,
    makeFakeVaultFirestore,
} from './byokTestFakes';
import {
    ByokVaultDeps,
    createFirestoreByokVaultStore,
    handleByokCredentialEnroll,
    handleByokCredentialUpdate,
} from './byokVault';
import {
    ByokVaultCredentialRecord,
} from './byokVaultStore';

describe('Firestore vault store custom fields (ENC-1499)', () => {
    it('put writes baseUrl/openaiApiMode only when set (ENC-1499)', async () => {
        const { firestore, touched } = makeFakeVaultFirestore();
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

    it('get maps stored custom fields and drops non-string or invalid mode fields', async () => {
        const { firestore, touched } = makeFakeVaultFirestore();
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

    it('get preserves raw stored baseUrl strings verbatim (ENC-1499)', async () => {
        const { firestore, touched } = makeFakeVaultFirestore();
        const store = createFirestoreByokVaultStore(firestore);
        const base = {
            provider: 'openai',
            label: 'Main',
            wrappedDekB64: 'w',
            nonceB64: 'n',
            ciphertextB64: 'c',
            createdAtMs: 7,
        };
        for (const baseUrl of [
            'http://proxy.example.com/v1',
            'https://user:pass@proxy.example.com/v1',
            'https://169.254.169.254/v1',
            'https://127.0.0.1/v1',
            'https://[::1]/v1',
            'https://proxy.example.com/v1?x=1',
            'https://localhost/v1',
            'https://proxy.example.com/v1/',
        ]) {
            touched.snapData = { ...base, baseUrl };
            const record = await store.get('user-a', 'cred-1');
            expect(record?.baseUrl, baseUrl).to.equal(baseUrl);
        }
        touched.snapData = { ...base, baseUrl: '' };
        expect((await store.get('user-a', 'cred-1'))?.baseUrl).to.equal(undefined);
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

    it('explicit responses mode dedupes a legacy record with no stored mode', async () => {
        const { deps, store } = makeDeps({ customBaseUrlResolver: publicResolver });
        const legacy = await enroll(deps, { provider: 'openai', apiKey: API_KEY });
        const legacyId = (legacy.jsonBody as { id: string }).id;
        expect((await store.get('user-a', legacyId))?.openaiApiMode).to.equal(undefined);

        const explicit = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            openaiApiMode: 'responses',
        });
        expect((explicit.jsonBody as { id: string }).id).to.equal(legacyId);
        expect((await store.listByProvider('user-a', 'openai')).length).to.equal(1);

        const chat = await enroll(deps, {
            provider: 'openai',
            apiKey: API_KEY,
            openaiApiMode: 'chat_completions',
        });
        expect((chat.jsonBody as { id: string }).id).to.not.equal(legacyId);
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


