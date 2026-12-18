import { expect } from 'chai';
import 'mocha';
import {
    createSecretManagerUserKeyStore,
    InMemoryUserKeySecretStore,
    openRouterUserSecretId,
} from './userKeyStore';

class FakeSecretManagerClient {
    created: { parent: string; secretId: string }[] = [];
    added: { parent: string; data: string }[] = [];
    deleted: string[] = [];
    accessed: string[] = [];
    private readonly secrets = new Set<string>();
    private readonly values = new Map<string, string>();

    async accessSecretVersion(request: { name: string }): Promise<[{ payload: { data: Buffer } }]> {
        this.accessed.push(request.name);
        const secret = request.name.replace(/\/versions\/latest$/, '');
        const value = this.values.get(secret);
        if (value === undefined) {
            throw Object.assign(new Error('not found'), { code: 5 });
        }
        return [{ payload: { data: Buffer.from(value, 'utf8') } }];
    }

    async addSecretVersion(request: {
        parent: string;
        payload: { data: Buffer };
    }): Promise<[unknown]> {
        if (!this.secrets.has(request.parent)) {
            throw Object.assign(new Error('not found'), { code: 5 });
        }
        this.added.push({ parent: request.parent, data: request.payload.data.toString('utf8') });
        this.values.set(request.parent, request.payload.data.toString('utf8'));
        return [{}];
    }

    async createSecret(request: {
        parent: string;
        secretId: string;
    }): Promise<[unknown]> {
        this.created.push({ parent: request.parent, secretId: request.secretId });
        this.secrets.add(`${request.parent}/secrets/${request.secretId}`);
        return [{}];
    }

    async deleteSecret(request: { name: string }): Promise<[unknown]> {
        this.deleted.push(request.name);
        if (!this.secrets.has(request.name)) {
            throw Object.assign(new Error('not found'), { code: 5 });
        }
        this.secrets.delete(request.name);
        this.values.delete(request.name);
        return [{}];
    }
}

describe('openRouterUserSecretId', () => {
    it('is hash-addressed under the openrouter-key- prefix', () => {
        expect(openRouterUserSecretId('alice', 'hash_1')).to.equal('openrouter-key-alice-hash_1');
        expect(openRouterUserSecretId('alice', 'hash_1')).to.contain('openrouter-key-');
    });
});

describe('InMemoryUserKeySecretStore', () => {
    it('keeps two hashes for one uid isolated', async () => {
        const store = new InMemoryUserKeySecretStore();

        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        await store.put('alice', 'hash_2', 'sk-or-raw-2');

        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
        expect(await store.get('alice', 'hash_2')).to.equal('sk-or-raw-2');
    });

    it('delete removes only the addressed hash', async () => {
        const store = new InMemoryUserKeySecretStore();
        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        await store.put('alice', 'hash_2', 'sk-or-raw-2');

        await store.delete('alice', 'hash_1');

        expect(await store.get('alice', 'hash_1')).to.equal(undefined);
        expect(await store.get('alice', 'hash_2')).to.equal('sk-or-raw-2');
    });

    it('delete of a missing secret succeeds and get of missing returns undefined', async () => {
        const store = new InMemoryUserKeySecretStore();

        await store.delete('alice', 'hash_missing');

        expect(await store.get('alice', 'hash_missing')).to.equal(undefined);
    });
});

describe('createSecretManagerUserKeyStore', () => {
    it('creates and addresses the hash-named secret', async () => {
        const client = new FakeSecretManagerClient();
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        expect(client.created).to.deep.equal([
            { parent: 'projects/test-project', secretId: 'openrouter-key-alice-hash_1' },
        ]);
        expect(client.added.map((entry) => entry.parent)).to.deep.equal([
            'projects/test-project/secrets/openrouter-key-alice-hash_1',
        ]);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
        expect(await store.get('alice', 'hash_2')).to.equal(undefined);
    });

    it('delete targets only the addressed hash and tolerates a missing secret', async () => {
        const client = new FakeSecretManagerClient();
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });
        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        await store.put('alice', 'hash_2', 'sk-or-raw-2');

        await store.delete('alice', 'hash_1');
        await store.delete('alice', 'hash_missing');

        expect(client.deleted).to.deep.equal([
            'projects/test-project/secrets/openrouter-key-alice-hash_1',
            'projects/test-project/secrets/openrouter-key-alice-hash_missing',
        ]);
        expect(await store.get('alice', 'hash_1')).to.equal(undefined);
        expect(await store.get('alice', 'hash_2')).to.equal('sk-or-raw-2');
    });
});
