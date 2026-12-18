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

    it('getKeyInfo parses limit/usage/usage_monthly/disabled/created_at, converting usage to micro-USD', async () => {
        const { fetchFn, calls } = fakeFetch(() =>
            jsonResponse(200, {
                data: {
                    hash: 'hash_abc',
                    name: 'enclave-alice',
                    limit: 50,
                    usage: 12.345678,
                    usage_monthly: 3.25,
                    disabled: false,
                    created_at: '2026-12-01T00:00:00.000Z',
                },
            }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const info = await client.getKeyInfo('hash_abc');

        expect(info).to.deep.equal({
            hash: 'hash_abc',
            name: 'enclave-alice',
            limitUsd: 50,
            usageMicroUsd: 12_345_678,
            usageMonthlyMicroUsd: 3_250_000,
            disabled: false,
            createdAtMillis: Date.UTC(2026, 11, 1),
        });
        expect(calls[0].method).to.equal('GET');
        expect(calls[0].url).to.equal('https://openrouter.ai/api/v1/keys/hash_abc');
    });

    it('getKeyInfo maps a null limit to null (unlimited)', async () => {
        const { fetchFn } = fakeFetch(() =>
            jsonResponse(200, {
                data: { hash: 'hash_abc', limit: null, usage: 0, usage_monthly: 0, disabled: true },
            }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const info = await client.getKeyInfo('hash_abc');

        expect(info.limitUsd).to.equal(null);
        expect(info.disabled).to.equal(true);
        expect(info.createdAtMillis).to.equal(undefined);
    });

    it('getKeyInfo fails closed (502) on missing/invalid money or disabled fields', async () => {
        const bodies: unknown[] = [
            { data: { hash: 'hash_abc', limit: 50, usage_monthly: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: -1, usage_monthly: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: 'x', usage_monthly: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: 1, usage_monthly: -1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: 1, usage_monthly: 'x', disabled: false } },
            { data: { hash: 'hash_abc', usage: 1, usage_monthly: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: -5, usage: 1, usage_monthly: 1, disabled: false } },
            { data: { hash: 'hash_abc', limit: 50, usage: 1, usage_monthly: 1 } },
            { data: { limit: 50, usage: 1, usage_monthly: 1, disabled: false } },
        ];
        for (const body of bodies) {
            const client = createOpenRouterManagementClient({
                managementApiKey: 'mgmt_test',
                fetchFn: fakeFetch(() => jsonResponse(200, body)).fetchFn,
            });
            let caught: unknown;
            try {
                await client.getKeyInfo('hash_abc');
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(OpenRouterManagementError);
            expect((caught as OpenRouterManagementError).status).to.equal(502);
        }
    });

    it('listKeys parses the data envelope and optional fields', async () => {
        const { fetchFn, calls } = fakeFetch((call) =>
            call.url.includes('offset=0')
                ? jsonResponse(200, {
                      data: [
                          {
                              hash: 'hash_a',
                              name: 'enclave-alice',
                              created_at: '2026-12-01T00:00:00.000Z',
                          },
                          { hash: 'hash_b' },
                      ],
                  })
                : jsonResponse(200, { data: [] }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const keys = await client.listKeys();

        expect(keys).to.deep.equal([
            { hash: 'hash_a', name: 'enclave-alice', createdAtMillis: Date.UTC(2026, 11, 1) },
            { hash: 'hash_b' },
        ]);
        expect(calls[0].method).to.equal('GET');
        expect(calls[0].url).to.equal(
            'https://openrouter.ai/api/v1/keys?include_disabled=true&offset=0',
        );
    });

    it('listKeys paginates across pages using offset', async () => {
        const { fetchFn, calls } = fakeFetch((call) => {
            if (call.url.includes('offset=0')) {
                return jsonResponse(200, { data: [{ hash: 'hash_a' }, { hash: 'hash_b' }] });
            }
            if (call.url.includes('offset=2')) {
                return jsonResponse(200, { data: [{ hash: 'hash_c' }] });
            }
            return jsonResponse(200, { data: [] });
        });
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const keys = await client.listKeys();

        expect(keys.map((key) => key.hash)).to.deep.equal(['hash_a', 'hash_b', 'hash_c']);
        expect(calls.map((call) => call.url)).to.deep.equal([
            'https://openrouter.ai/api/v1/keys?include_disabled=true&offset=0',
            'https://openrouter.ai/api/v1/keys?include_disabled=true&offset=2',
            'https://openrouter.ai/api/v1/keys?include_disabled=true&offset=3',
        ]);
    });

    it('listKeys terminates when a page repeats previously-seen hashes', async () => {
        const { fetchFn, calls } = fakeFetch(() =>
            jsonResponse(200, { data: [{ hash: 'hash_a' }, { hash: 'hash_b' }] }),
        );
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        const keys = await client.listKeys();

        expect(keys.map((key) => key.hash)).to.deep.equal(['hash_a', 'hash_b']);
        expect(calls).to.have.lengthOf(2);
        expect(calls[1].url).to.equal(
            'https://openrouter.ai/api/v1/keys?include_disabled=true&offset=2',
        );
    });

    it('listKeys fails closed on malformed envelopes and items', async () => {
        const bodies: unknown[] = [
            { data: { hash_abc: true } },
            { data: [{ name: 'enclave-alice' }] },
            { data: ['nope'] },
            'nope',
        ];
        for (const body of bodies) {
            const client = createOpenRouterManagementClient({
                managementApiKey: 'mgmt_test',
                fetchFn: fakeFetch(() => jsonResponse(200, body)).fetchFn,
            });
            let caught: unknown;
            try {
                await client.listKeys();
            } catch (error) {
                caught = error;
            }
            expect(caught).to.be.instanceOf(OpenRouterManagementError);
            expect((caught as OpenRouterManagementError).status).to.equal(502);
        }
    });

    it('updateKey PATCHes only the provided fields', async () => {
        const { fetchFn, calls } = fakeFetch(() => jsonResponse(200, { data: { hash: 'hash_abc' } }));
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        await client.updateKey('hash_abc', { disabled: true });

        expect(calls[0].method).to.equal('PATCH');
        expect(calls[0].body).to.deep.equal({ disabled: true });
    });

    it('updateKey with a limit sends only the limit (no limit_reset re-pin)', async () => {
        const { fetchFn, calls } = fakeFetch(() => jsonResponse(200, { data: { hash: 'hash_abc' } }));
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        await client.updateKey('hash_abc', { limitUsd: 20 });

        expect(calls[0].body).to.deep.equal({ limit: 20 });
    });

    it('updateKey with limit and disabled sends exactly those two fields', async () => {
        const { fetchFn, calls } = fakeFetch(() => jsonResponse(200, { data: { hash: 'hash_abc' } }));
        const client = createOpenRouterManagementClient({ managementApiKey: 'mgmt_test', fetchFn });

        await client.updateKey('hash_abc', { limitUsd: 20, disabled: true });

        expect(calls[0].body).to.deep.equal({ limit: 20, disabled: true });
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
