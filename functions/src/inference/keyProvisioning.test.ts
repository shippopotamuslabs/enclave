import { expect } from 'chai';
import 'mocha';
import { EntitlementDocs } from '../entitlement/assertEntitled';
import {
    handleEnsureInferenceKey,
    handleRevokeInferenceKey,
    handleRotateInferenceKey,
    InMemoryKeyProvisioningRepository,
    KeyProvisioningDeps,
} from './keyProvisioning';
import { OpenRouterKeyInfo, OpenRouterManagementClient } from './openRouterKeysClient';
import { InMemoryUserKeySecretStore } from './userKeyStore';

const NOW_MS = Date.UTC(2026, 11, 17, 12, 0, 0);

const FREE_ACCESS_DOCS: EntitlementDocs = { override: { freeAccess: true } };

type ErrorCode = 'permission-denied' | 'failed-precondition' | 'internal' | 'aborted';

async function expectErrorCode(promise: Promise<unknown>, code: ErrorCode): Promise<void> {
    let caught: unknown;
    try {
        await promise;
    } catch (error) {
        caught = error;
    }
    expect(caught, `expected HttpsError(${code})`).to.not.equal(undefined);
    expect((caught as { code?: unknown }).code).to.equal(code);
}

class FakeManagementClient implements OpenRouterManagementClient {
    log: string[] = [];
    mintCount = 0;
    failCreate = false;
    failDeleteOld = false;
    createGate: Promise<void> | undefined;
    private sequence = 0;

    async createKey(params: { name: string; limitUsd: number }): Promise<{ rawKey: string; hash: string }> {
        this.log.push(`create:${params.name}:${params.limitUsd}`);
        if (this.createGate) {
            await this.createGate;
        }
        if (this.failCreate) {
            throw new Error('upstream create failed with secret body');
        }
        this.mintCount += 1;
        this.sequence += 1;
        return { rawKey: `sk-or-raw-${this.sequence}`, hash: `hash_${this.sequence}` };
    }

    async getKey(hash: string): Promise<OpenRouterKeyInfo> {
        this.log.push(`get:${hash}`);
        return { hash, limitUsd: 50, usageUsd: 0, limitRemainingUsd: 50, disabled: false };
    }

    async updateKey(hash: string, patch: { limitUsd?: number; disabled?: boolean }): Promise<void> {
        this.log.push(`update:${hash}:disabled=${String(patch.disabled)}`);
    }

    async deleteKey(hash: string): Promise<void> {
        this.log.push(`delete:${hash}`);
        if (this.failDeleteOld) {
            throw new Error('delete failed');
        }
    }
}

class LoggingSecretStore extends InMemoryUserKeySecretStore {
    failPut = false;

    constructor(private readonly log: string[]) {
        super();
    }

    override async put(uid: string, rawKey: string): Promise<void> {
        this.log.push('put');
        if (this.failPut) {
            throw new Error('secret put failed');
        }
        await super.put(uid, rawKey);
    }
}

class LoggingRepo extends InMemoryKeyProvisioningRepository {
    constructor(private readonly log: string[]) {
        super();
    }

    override async updateHash(uid: string, keyHash: string, limitUsd: number, nowMs: number): Promise<void> {
        this.log.push('updateHash');
        await super.updateHash(uid, keyHash, limitUsd, nowMs);
    }
}

function deferred(): { promise: Promise<void>; resolve: () => void } {
    let resolve: () => void = () => undefined;
    const promise = new Promise<void>((res) => {
        resolve = res;
    });
    return { promise, resolve };
}

function makeDeps(overrides: {
    docs?: EntitlementDocs;
    management?: FakeManagementClient;
    secretStore?: LoggingSecretStore;
    repo?: LoggingRepo;
}): {
    deps: KeyProvisioningDeps;
    management: FakeManagementClient;
    secretStore: LoggingSecretStore;
    repo: LoggingRepo;
} {
    const management = overrides.management ?? new FakeManagementClient();
    const secretStore = overrides.secretStore ?? new LoggingSecretStore(management.log);
    const repo = overrides.repo ?? new LoggingRepo(management.log);
    let tokenSequence = 0;
    const docs = overrides.docs ?? FREE_ACCESS_DOCS;
    return {
        deps: {
            management,
            secretStore,
            repo,
            getEntitlementDocs: async () => docs,
            nowMs: () => NOW_MS,
            newClaimToken: () => `claim-${(tokenSequence += 1)}`,
        },
        management,
        secretStore,
        repo,
    };
}

describe('handleEnsureInferenceKey', () => {
    it('mints for freeAccess docs with limit 50, stores the raw key in the secret store, and records hash-only active metadata', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});

        const result = await handleEnsureInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'provisioned', limitUsd: 50 });
        expect(management.mintCount).to.equal(1);
        expect(management.log[0]).to.equal('create:enclave-alice:50');
        expect(await secretStore.get('alice')).to.equal('sk-or-raw-1');
        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        expect(metadata?.keyHash).to.equal('hash_1');
        expect(metadata?.limitUsd).to.equal(50);
        expect(JSON.stringify(metadata)).to.not.contain('sk-or-raw');
        expect(JSON.stringify(result)).to.not.contain('sk-or-raw');
    });

    it('second ensure returns already-provisioned without reminting', async () => {
        const { deps, management } = makeDeps({});

        await handleEnsureInferenceKey('alice', deps);
        const second = await handleEnsureInferenceKey('alice', deps);

        expect(second).to.deep.equal({ status: 'already-provisioned', limitUsd: 50 });
        expect(management.mintCount).to.equal(1);
    });

    it('unentitled users get permission-denied with zero mints', async () => {
        const { deps, management } = makeDeps({ docs: {} });

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'permission-denied');
        expect(management.mintCount).to.equal(0);
    });

    it('Stripe docs without a finite expiry get failed-precondition with zero mints', async () => {
        const { deps, management } = makeDeps({
            docs: { stripe: { active: true, stripeCustomerId: 'cus_1', stripeSubscriptionId: 'sub_1' } },
        });

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'failed-precondition');
        expect(management.mintCount).to.equal(0);
    });

    it('management create failure surfaces internal, leaves metadata non-active, and stores no secret', async () => {
        const management = new FakeManagementClient();
        management.failCreate = true;
        const { deps, secretStore, repo } = makeDeps({ management });

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'internal');

        expect((await repo.get('alice'))?.status).to.not.equal('active');
        expect(await secretStore.get('alice')).to.equal(undefined);
    });

    it('secret put failure after mint surfaces an error and never finalizes', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        secretStore.failPut = true;

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'internal');

        expect(management.mintCount).to.equal(1);
        expect((await repo.get('alice'))?.status).to.not.equal('active');
    });

    it('concurrent ensure mints exactly once; the loser is aborted', async () => {
        const management = new FakeManagementClient();
        const gate = deferred();
        management.createGate = gate.promise;
        const { deps, repo } = makeDeps({ management });

        const first = handleEnsureInferenceKey('alice', deps);
        // Let the first call claim and enter the gated mint.
        await new Promise((resolve) => setImmediate(resolve));
        await new Promise((resolve) => setImmediate(resolve));

        const second = handleEnsureInferenceKey('alice', deps);
        await expectErrorCode(second, 'aborted');

        gate.resolve();
        management.createGate = undefined;
        const firstResult = await first;

        expect(firstResult).to.deep.equal({ status: 'provisioned', limitUsd: 50 });
        expect(management.mintCount).to.equal(1);
        expect((await repo.get('alice'))?.status).to.equal('active');
    });
});

describe('handleRotateInferenceKey', () => {
    it('orders create -> put -> updateHash -> delete old, and still succeeds when delete-old fails', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        await handleEnsureInferenceKey('alice', deps);
        management.log.length = 0;
        management.failDeleteOld = true;

        const result = await handleRotateInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'rotated' });
        expect(management.log).to.deep.equal([
            'create:enclave-alice:50',
            'put',
            'updateHash',
            'delete:hash_1',
        ]);
        expect(await secretStore.get('alice')).to.equal('sk-or-raw-2');
        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        expect(metadata?.keyHash).to.equal('hash_2');
    });

    it('rotate without an active key fails precondition', async () => {
        const { deps } = makeDeps({});

        await expectErrorCode(handleRotateInferenceKey('alice', deps), 'failed-precondition');
    });
});

describe('handleRevokeInferenceKey', () => {
    it('disables and deletes upstream, deletes the secret, and marks metadata revoked', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        await handleEnsureInferenceKey('alice', deps);
        management.log.length = 0;

        const result = await handleRevokeInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'revoked' });
        expect(management.log).to.deep.equal(['update:hash_1:disabled=true', 'delete:hash_1']);
        expect(await secretStore.get('alice')).to.equal(undefined);
        expect((await repo.get('alice'))?.status).to.equal('revoked');
    });

    it('revoke when never provisioned returns not-provisioned', async () => {
        const { deps } = makeDeps({});

        const result = await handleRevokeInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'not-provisioned' });
    });

    it('ensure after revoke mints a fresh key', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        await handleEnsureInferenceKey('alice', deps);
        await handleRevokeInferenceKey('alice', deps);

        const result = await handleEnsureInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'provisioned', limitUsd: 50 });
        expect(management.mintCount).to.equal(2);
        expect(await secretStore.get('alice')).to.equal('sk-or-raw-2');
        expect((await repo.get('alice'))?.keyHash).to.equal('hash_2');
    });
});
