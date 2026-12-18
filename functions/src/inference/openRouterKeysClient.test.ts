import { expect } from 'chai';
import 'mocha';
import {
    createOpenRouterManagementClient,
    OpenRouterManagementError,
} from './openRouterKeysClient';

interface CapturedCall {
    url: string;
    method: string;
    authorization: string | undefined;
    body: unknown;
}

function jsonResponse(status: number, body: unknown): Response {
    return {
        ok: status >= 200 && status < 300,
        status,
        json: async () => body,
    } as Response;
}

function fakeFetch(handler: (call: CapturedCall) => Response): { fetchFn: typeof fetch; calls: CapturedCall[] } {
    const calls: CapturedCall[] = [];
    const fetchFn = (async (input: unknown, init?: { method?: string; headers?: Record<string, string>; body?: string }) => {
        const call: CapturedCall = {
            url: String(input),
            method: init?.method ?? 'GET',
            authorization: init?.headers?.Authorization,
            body: init?.body !== undefined ? (JSON.parse(init.body) as unknown) : undefined,
        };
        calls.push(call);
        return handler(call);
    }) as unknown as typeof fetch;
    return { fetchFn, calls };
}

describe('createOpenRouterManagementClient', () => {
    it('createKey posts name/limit/monthly reset and parses raw key + hash', async () => {
        const { fetchFn, calls } = fakeFetch(() =>
            jsonResponse(201, {
                data: {
                    hash: 'hash_abc',
                    limit: 50,
                    limit_remaining: 50,
                    limit_reset: 'monthly',
                    usage: 0,
                    disabled: false,
                },
                key: 'sk-or-raw-secret',
            }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const minted = await client.createKey({ name: 'enclave-alice', limitUsd: 50 });

        expect(minted).to.deep.equal({ rawKey: 'sk-or-raw-secret', hash: 'hash_abc' });
        expect(calls).to.have.lengthOf(1);
        expect(calls[0].url).to.equal('https://openrouter.ai/api/v1/keys');
        expect(calls[0].method).to.equal('POST');
        expect(calls[0].authorization).to.equal('Bearer mgmt_test');
        expect(calls[0].body).to.deep.equal({
            name: 'enclave-alice',
            limit: 50,
            limit_reset: 'monthly',
        });
    });

    it('createKey fails closed when the raw key or hash is missing', async () => {
        const missingKey = createOpenRouterManagementClient({
            managementApiKey: 'mgmt_test',
            fetchFn: fakeFetch(() => jsonResponse(201, { data: { hash: 'hash_abc' } })).fetchFn,
        });
        let keyError: unknown;
        try {
            await missingKey.createKey({ name: 'enclave-alice', limitUsd: 50 });
        } catch (error) {
            keyError = error;
        }
        expect(keyError).to.be.instanceOf(Error);

        const missingHash = createOpenRouterManagementClient({
            managementApiKey: 'mgmt_test',
            fetchFn: fakeFetch(() => jsonResponse(201, { data: {}, key: 'sk-or-raw' })).fetchFn,
        });
        let hashError: unknown;
        try {
            await missingHash.createKey({ name: 'enclave-alice', limitUsd: 50 });
        } catch (error) {
            hashError = error;
        }
        expect(hashError).to.be.instanceOf(Error);
    });

    it('updateKey PATCHes only the provided fields', async () => {
        const { fetchFn, calls } = fakeFetch(() => jsonResponse(200, { data: { hash: 'hash_abc' } }));
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        await client.updateKey('hash_abc', { disabled: true });

        expect(calls[0].method).to.equal('PATCH');
        expect(calls[0].body).to.deep.equal({ disabled: true });
    });

    it('deleteKey issues DELETE by hash', async () => {
        const { fetchFn, calls } = fakeFetch(() => jsonResponse(200, {}));
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        await client.deleteKey('hash_abc');

        expect(calls[0].method).to.equal('DELETE');
        expect(calls[0].url).to.equal('https://openrouter.ai/api/v1/keys/hash_abc');
    });

    it('non-2xx throws without leaking the response body or management key', async () => {
        const { fetchFn } = fakeFetch(() =>
            jsonResponse(401, { error: { message: 'bad key mgmt_test super-secret-body' } }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        let caught: unknown;
        try {
            await client.createKey({ name: 'enclave-alice', limitUsd: 50 });
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(OpenRouterManagementError);
        expect((caught as OpenRouterManagementError).status).to.equal(401);
        const message = (caught as Error).message;
        expect(message).to.contain('401');
        expect(message).to.not.contain('super-secret-body');
        expect(message).to.not.contain('mgmt_test');
    });

    it('network failure throws OpenRouterManagementError without a status', async () => {
        const client = createOpenRouterManagementClient({
            managementApiKey: 'mgmt_test',
            fetchFn: (async () => {
                throw new Error('socket reset mgmt_test');
            }) as unknown as typeof fetch,
        });

        let caught: unknown;
        try {
            await client.deleteKey('hash_abc');
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(OpenRouterManagementError);
        expect((caught as OpenRouterManagementError).status).to.equal(undefined);
        expect((caught as Error).message).to.equal('OpenRouter management request failed.');
    });
});
