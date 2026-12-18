import { expect } from 'chai';
import { logger } from 'firebase-functions';
import 'mocha';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
    INFERENCE_PROXY_ACCESSOR_MEMBER,
    InMemoryUserKeySecretStore,
    openRouterUserSecretId,
    parseOpenRouterUserSecretId,
    SECRET_ACCESSOR_ROLE,
    SecretIamPolicy,
} from './userKeyStore';

function copyPolicy(policy: SecretIamPolicy): SecretIamPolicy {
    return {
        ...policy,
        bindings: (policy.bindings ?? []).map((binding) => ({
            ...binding,
            members: [...(binding.members ?? [])],
        })),
    };
}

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
        if (this.failCreateAlreadyExists) {
            // The winning concurrent creator's secret is already there.
            this.secrets.add(`${request.parent}/secrets/${request.secretId}`);
            throw Object.assign(new Error('already exists'), { code: 6 });
        }
        const name = `${request.parent}/secrets/${request.secretId}`;
        this.secrets.add(name);
        if (this.policyOnCreate) {
            this.policies.set(name, copyPolicy(this.policyOnCreate));
        }
        return [{}];
    }

    failCreateAlreadyExists = false;
    policyOnCreate: SecretIamPolicy | undefined;
    failGetIamPolicy = false;
    failSetIamPolicy = false;
    abortedSetFailuresRemaining = 0;
    getIamPolicyCalls: string[] = [];
    setIamPolicyCalls: { resource: string; policy: SecretIamPolicy }[] = [];
    private readonly policies = new Map<string, SecretIamPolicy>();

    policyFor(name: string): SecretIamPolicy {
        return copyPolicy(this.policies.get(name) ?? { bindings: [] });
    }

    async getIamPolicy(request: { resource: string }): Promise<[SecretIamPolicy]> {
        this.getIamPolicyCalls.push(request.resource);
        if (this.failGetIamPolicy) {
            throw Object.assign(new Error('getIamPolicy failed'), { code: 13 });
        }
        if (!this.secrets.has(request.resource)) {
            throw Object.assign(new Error('not found'), { code: 5 });
        }
        return [this.policyFor(request.resource)];
    }

    async setIamPolicy(request: {
        resource: string;
        policy: SecretIamPolicy;
    }): Promise<[SecretIamPolicy]> {
        this.setIamPolicyCalls.push({
            resource: request.resource,
            policy: copyPolicy(request.policy),
        });
        if (this.abortedSetFailuresRemaining > 0) {
            this.abortedSetFailuresRemaining -= 1;
            throw Object.assign(new Error('etag mismatch'), { code: 10 });
        }
        if (this.failSetIamPolicy) {
            throw Object.assign(new Error('setIamPolicy failed'), { code: 13 });
        }
        this.policies.set(request.resource, copyPolicy(request.policy));
        return [copyPolicy(request.policy)];
    }

    listedSecrets: { name: string; createTime?: { seconds: number; nanos: number } }[] = [];

    async *listSecretsAsync(): AsyncIterable<{
        name: string;
        createTime?: { seconds: number; nanos: number };
    }> {
        for (const secret of this.listedSecrets) {
            yield secret;
        }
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

describe('parseOpenRouterUserSecretId', () => {
    it('splits uid and hash at the last hyphen', () => {
        expect(parseOpenRouterUserSecretId('openrouter-key-alice_deadbeef-hash_1')).to.deep.equal({
            uid: 'alice_deadbeef',
            keyHash: 'hash_1',
        });
    });

    it('returns undefined outside the Enclave format', () => {
        expect(parseOpenRouterUserSecretId('other-secret')).to.equal(undefined);
        expect(parseOpenRouterUserSecretId('openrouter-key-alice')).to.equal(undefined);
        expect(parseOpenRouterUserSecretId('openrouter-key--hash_1')).to.equal(undefined);
        expect(parseOpenRouterUserSecretId('openrouter-key-alice-')).to.equal(undefined);
        expect(parseOpenRouterUserSecretId('openrouter-key-')).to.equal(undefined);
    });

    it('assertSecretManagerProjectId throws a clear error when unset', () => {
        expect(() => assertSecretManagerProjectId(undefined)).to.throw('GCLOUD_PROJECT is not set');
        expect(() => assertSecretManagerProjectId('')).to.throw('GCLOUD_PROJECT is not set');
        expect(assertSecretManagerProjectId('enclave-497101')).to.equal('enclave-497101');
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

    it('listUserKeySecrets returns parsed summaries with create times', async () => {
        const store = new InMemoryUserKeySecretStore();
        const before = Date.now();
        await store.put('alice', 'hash_1', '[REDACTED]');
        await store.put('alice', 'hash_2', '[REDACTED]');

        const listed = await store.listUserKeySecrets();

        expect(listed.map((entry) => `${entry.uid}/${entry.keyHash}`)).to.deep.equal([
            'alice/hash_1',
            'alice/hash_2',
        ]);
        for (const entry of listed) {
            expect(entry.createTimeMillis).to.be.a('number');
            expect(entry.createTimeMillis as number).to.be.at.least(before);
        }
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

    it('adds the proxy accessor binding on the create path, preserving existing bindings', async () => {
        const client = new FakeSecretManagerClient();
        client.policyOnCreate = {
            etag: 'etag-1',
            bindings: [
                {
                    role: 'roles/secretmanager.admin',
                    members: ['serviceAccount:enclave-key-provisioner@test-project.iam.gserviceaccount.com'],
                },
                {
                    role: SECRET_ACCESSOR_ROLE,
                    members: ['serviceAccount:someone-else@test-project.iam.gserviceaccount.com'],
                },
            ],
        };
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        const name = 'projects/test-project/secrets/openrouter-key-alice-hash_1';
        // One probe (secret does not exist yet) plus the post-create ensure.
        expect(client.getIamPolicyCalls).to.deep.equal([name, name]);
        expect(client.setIamPolicyCalls).to.have.lengthOf(1);
        expect(client.setIamPolicyCalls[0].resource).to.equal(name);
        expect(client.setIamPolicyCalls[0].policy.etag).to.equal('etag-1');
        expect(client.setIamPolicyCalls[0].policy.bindings).to.deep.equal([
            {
                role: 'roles/secretmanager.admin',
                members: ['serviceAccount:enclave-key-provisioner@test-project.iam.gserviceaccount.com'],
            },
            {
                role: SECRET_ACCESSOR_ROLE,
                members: [
                    'serviceAccount:someone-else@test-project.iam.gserviceaccount.com',
                    INFERENCE_PROXY_ACCESSOR_MEMBER,
                ],
            },
        ]);
        expect(INFERENCE_PROXY_ACCESSOR_MEMBER).to.equal(
            'serviceAccount:enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com',
        );
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('skips setIamPolicy when the created secret already carries the proxy binding', async () => {
        const client = new FakeSecretManagerClient();
        client.policyOnCreate = {
            bindings: [{ role: SECRET_ACCESSOR_ROLE, members: [INFERENCE_PROXY_ACCESSOR_MEMBER] }],
        };
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        expect(client.getIamPolicyCalls).to.have.lengthOf(2);
        expect(client.setIamPolicyCalls).to.deep.equal([]);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('checks but does not re-add or clobber the binding on the existing-secret path', async () => {
        const client = new FakeSecretManagerClient();
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });
        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        const policyAfterCreate = client.policyFor(
            'projects/test-project/secrets/openrouter-key-alice-hash_1',
        );

        await store.put('alice', 'hash_1', 'sk-or-raw-2');

        // The second put re-checks the policy (so an unbound leftover would
        // self-heal) but, finding the binding present, never re-sets it.
        // (First put: one probe plus the post-create ensure = 2 gets.)
        expect(client.getIamPolicyCalls).to.have.lengthOf(3);
        expect(client.setIamPolicyCalls).to.have.lengthOf(1);
        expect(
            client.policyFor('projects/test-project/secrets/openrouter-key-alice-hash_1'),
        ).to.deep.equal(policyAfterCreate);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-2');
    });

    it('heals a pre-existing secret that is missing the binding', async () => {
        const client = new FakeSecretManagerClient();
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });
        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        // Simulate a secret created before the binding existed: strip it.
        const name = 'projects/test-project/secrets/openrouter-key-alice-hash_1';
        await client.setIamPolicy({ resource: name, policy: { bindings: [] } });
        const setsBefore = client.setIamPolicyCalls.length;

        await store.put('alice', 'hash_1', 'sk-or-raw-2');

        expect(client.setIamPolicyCalls.length).to.equal(setsBefore + 1);
        expect(client.policyFor(name).bindings).to.deep.equal([
            { role: SECRET_ACCESSOR_ROLE, members: [INFERENCE_PROXY_ACCESSOR_MEMBER] },
        ]);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-2');
    });

    it('ensures the binding before adding a version when create loses the already-exists race', async () => {
        const client = new FakeSecretManagerClient();
        client.failCreateAlreadyExists = true;
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        const name = 'projects/test-project/secrets/openrouter-key-alice-hash_1';
        expect(client.policyFor(name).bindings).to.deep.equal([
            { role: SECRET_ACCESSOR_ROLE, members: [INFERENCE_PROXY_ACCESSOR_MEMBER] },
        ]);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('retries the policy merge on an etag conflict (ABORTED)', async () => {
        const client = new FakeSecretManagerClient();
        client.abortedSetFailuresRemaining = 1;
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        expect(client.setIamPolicyCalls).to.have.lengthOf(2);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('fails the put without a version when the binding call fails, and a retry self-heals', async () => {
        const client = new FakeSecretManagerClient();
        client.failSetIamPolicy = true;
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        let caught: unknown;
        try {
            await store.put('alice', 'hash_1', 'sk-or-raw-1');
        } catch (error) {
            caught = error;
        }

        expect(caught).to.be.an('error');
        expect((caught as Error).message).to.equal('setIamPolicy failed');
        // No version was ever added, so no key is live without its binding.
        // The empty secret is NOT deleted (Secret Manager soft-deletes
        // reserve the id for 30 days); a retry heals it in place instead.
        expect(client.added).to.deep.equal([]);
        expect(client.deleted).to.deep.equal([]);
        expect(await store.get('alice', 'hash_1')).to.equal(undefined);

        client.failSetIamPolicy = false;
        await store.put('alice', 'hash_1', 'sk-or-raw-1');

        const name = 'projects/test-project/secrets/openrouter-key-alice-hash_1';
        expect(client.policyFor(name).bindings).to.deep.equal([
            { role: SECRET_ACCESSOR_ROLE, members: [INFERENCE_PROXY_ACCESSOR_MEMBER] },
        ]);
        expect(await store.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('fails the put when getIamPolicy fails on an existing secret', async () => {
        const client = new FakeSecretManagerClient();
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });
        await store.put('alice', 'hash_1', 'sk-or-raw-1');
        client.failGetIamPolicy = true;

        let caught: unknown;
        try {
            await store.put('alice', 'hash_1', 'sk-or-raw-2');
        } catch (error) {
            caught = error;
        }

        expect((caught as Error | undefined)?.message).to.equal('getIamPolicy failed');
        expect(client.added).to.have.lengthOf(1);
        expect(client.deleted).to.deep.equal([]);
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

    it('listUserKeySecrets parses listed secrets and skips unparseable names', async () => {
        const client = new FakeSecretManagerClient();
        client.listedSecrets = [
            {
                name: 'projects/test-project/secrets/openrouter-key-alice-hash_1',
                createTime: { seconds: 1_765_000_000, nanos: 500_000_000 },
            },
            { name: 'projects/test-project/secrets/some-other-secret', createTime: { seconds: 1, nanos: 0 } },
            { name: 'projects/test-project/secrets/openrouter-key-bob-hash_2' },
        ];
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        const listed = await store.listUserKeySecrets();

        expect(listed).to.deep.equal([
            { uid: 'alice', keyHash: 'hash_1', createTimeMillis: 1_765_000_000_500 },
            { uid: 'bob', keyHash: 'hash_2' },
        ]);
    });

    it('listUserKeySecrets silently skips non-prefixed secrets and warns only on prefixed-unparseable', async () => {
        const client = new FakeSecretManagerClient();
        client.listedSecrets = [
            { name: 'projects/test-project/secrets/openrouter-management-key' },
            { name: 'projects/test-project/secrets/some-other-secret' },
            { name: 'projects/test-project/secrets/openrouter-key-alice' },
            { name: 'projects/test-project/secrets/openrouter-key-bob-hash_2' },
        ];
        const store = createSecretManagerUserKeyStore({ projectId: 'test-project', client: client as never });

        const warnings: string[] = [];
        const originalWarn = logger.warn;
        (logger as { warn: typeof logger.warn }).warn = ((message: unknown) => {
            warnings.push(String(message));
        }) as typeof logger.warn;
        let listed;
        try {
            listed = await store.listUserKeySecrets();
        } finally {
            (logger as { warn: typeof logger.warn }).warn = originalWarn;
        }

        expect(listed).to.deep.equal([{ uid: 'bob', keyHash: 'hash_2' }]);
        expect(warnings).to.deep.equal(['key reconciliation: unparseable secret name skipped']);
    });
});
