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
import { FakeManagementClient } from './inferenceTestFakes';
import { OpenRouterManagementError } from './openRouterKeysClient';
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

class LoggingSecretStore extends InMemoryUserKeySecretStore {
    failPut = false;

    constructor(private readonly log: string[]) {
        super();
    }

    override async put(uid: string, keyHash: string, rawKey: string): Promise<void> {
        this.log.push('put');
        if (this.failPut) {
            throw new Error('secret put failed');
        }
        await super.put(uid, keyHash, rawKey);
    }
}

class FailDeleteSecretStore extends LoggingSecretStore {
    override async delete(): Promise<void> {
        throw new Error('secret delete failed');
    }
}

class LoggingRepo extends InMemoryKeyProvisioningRepository {
    failUpdateHash = false;
    failFinalize = false;

    constructor(private readonly log: string[]) {
        super();
    }

    override async finalize(
        uid: string,
        claimToken: string,
        fields: { keyHash: string; limitUsd: number; nowMs: number },
    ): Promise<boolean> {
        if (this.failFinalize) {
            throw new Error('finalize failed');
        }
        return super.finalize(uid, claimToken, fields);
    }

    override async updateHash(
        uid: string,
        expectedOldHash: string,
        newHash: string,
        limitUsd: number,
        nowMs: number,
    ): Promise<boolean> {
        this.log.push('updateHash');
        if (this.failUpdateHash) {
            throw new Error('updateHash failed');
        }
        return super.updateHash(uid, expectedOldHash, newHash, limitUsd, nowMs);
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
        expect(await secretStore.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        expect(metadata?.status === 'active' ? metadata.keyHash : undefined).to.equal('hash_1');
        expect(metadata?.status === 'active' ? metadata.limitUsd : undefined).to.equal(50);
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
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
    });

    it('secret put failure after mint surfaces an error and never finalizes', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        secretStore.failPut = true;

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'internal');

        expect(management.mintCount).to.equal(1);
        expect(management.log).to.include('delete:hash_1');
        expect((await repo.get('alice'))?.status).to.not.equal('active');
    });

    it('finalize failure deletes the minted upstream key and its secret', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        repo.failFinalize = true;

        await expectErrorCode(handleEnsureInferenceKey('alice', deps), 'internal');

        expect(management.log).to.include('delete:hash_1');
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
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
        expect(await secretStore.get('alice', 'hash_2')).to.equal('sk-or-raw-2');
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        expect(metadata?.status === 'active' ? metadata.keyHash : undefined).to.equal('hash_2');
    });

    it('rotate without an active key fails precondition', async () => {
        const { deps } = makeDeps({});

        await expectErrorCode(handleRotateInferenceKey('alice', deps), 'failed-precondition');
    });

    it('updateHash failure after put deletes the minted secret and key, and leaves the old secret and metadata unchanged', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        await handleEnsureInferenceKey('alice', deps);
        const originalRaw = await secretStore.get('alice', 'hash_1');
        management.log.length = 0;
        repo.failUpdateHash = true;

        await expectErrorCode(handleRotateInferenceKey('alice', deps), 'internal');

        expect(await secretStore.get('alice', 'hash_1')).to.equal(originalRaw);
        expect(await secretStore.get('alice', 'hash_2')).to.equal(undefined);
        expect(management.log).to.include('delete:hash_2');
        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        expect(metadata?.status === 'active' ? metadata.keyHash : undefined).to.equal('hash_1');
    });

    it('concurrent rotates: exactly one wins and the loser aborts with its minted key deleted', async () => {
        const management = new FakeManagementClient();
        const { deps, secretStore, repo } = makeDeps({ management });
        await handleEnsureInferenceKey('alice', deps);
        management.log.length = 0;
        const gate = deferred();
        management.createGate = gate.promise;

        const first = handleRotateInferenceKey('alice', deps);
        await new Promise((resolve) => setImmediate(resolve));
        await new Promise((resolve) => setImmediate(resolve));
        const second = handleRotateInferenceKey('alice', deps);
        await new Promise((resolve) => setImmediate(resolve));
        await new Promise((resolve) => setImmediate(resolve));

        gate.resolve();
        management.createGate = undefined;
        const results = await Promise.allSettled([first, second]);

        const fulfilled = results.filter((r) => r.status === 'fulfilled');
        const rejected = results.filter((r) => r.status === 'rejected');
        expect(fulfilled).to.have.lengthOf(1);
        expect((fulfilled[0] as PromiseFulfilledResult<{ status: string }>).value).to.deep.equal({
            status: 'rotated',
        });
        expect(rejected).to.have.lengthOf(1);
        expect((rejected[0] as PromiseRejectedResult).reason.code).to.equal('aborted');

        const metadata = await repo.get('alice');
        expect(metadata?.status).to.equal('active');
        const winnerHash = metadata?.status === 'active' ? metadata.keyHash : undefined;
        expect(['hash_2', 'hash_3']).to.include(winnerHash);
        const loserHash = winnerHash === 'hash_2' ? 'hash_3' : 'hash_2';
        expect(management.log).to.include(`delete:${loserHash}`);
        // Hash-addressed secrets: metadata and the winner secret agree, the
        // loser's secret is gone, and the old hash is retired exactly once.
        const winnerRaw = winnerHash === 'hash_2' ? 'sk-or-raw-2' : 'sk-or-raw-3';
        expect(await secretStore.get('alice', winnerHash as string)).to.equal(winnerRaw);
        expect(await secretStore.get('alice', loserHash)).to.equal(undefined);
        expect(management.log.filter((entry) => entry === 'delete:hash_1')).to.have.lengthOf(1);
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
        expect(management.log).to.not.include(`delete:${winnerHash}`);
    });
});

describe('handleRevokeInferenceKey', () => {
    it('disables and deletes upstream, deletes the secret, and marks metadata revoked', async () => {
        const { deps, management, secretStore, repo } = makeDeps({});
        await handleEnsureInferenceKey('alice', deps);
        management.log.length = 0;

        const result = await handleRevokeInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'revoked' });
        expect(management.log).to.deep.equal(['update:hash_1:limit=undefined:disabled=true', 'delete:hash_1']);
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
        expect((await repo.get('alice'))?.status).to.equal('revoked');
    });

    it('revoke completes when upstream updateKey reports 404', async () => {
        const management = new FakeManagementClient();
        const { deps, secretStore, repo } = makeDeps({ management });
        await handleEnsureInferenceKey('alice', deps);
        management.log.length = 0;
        management.updateKeyError = new OpenRouterManagementError(
            'OpenRouter management request failed (status 404).',
            404,
        );

        const result = await handleRevokeInferenceKey('alice', deps);

        expect(result).to.deep.equal({ status: 'revoked' });
        expect(management.log).to.deep.equal(['update:hash_1:limit=undefined:disabled=true', 'delete:hash_1']);
        expect(await secretStore.get('alice', 'hash_1')).to.equal(undefined);
        expect((await repo.get('alice'))?.status).to.equal('revoked');
    });

    it('revoke aborts on a non-404 updateKey failure and keeps metadata active', async () => {
        const management = new FakeManagementClient();
        const { deps, repo } = makeDeps({ management });
        await handleEnsureInferenceKey('alice', deps);
        management.updateKeyError = new OpenRouterManagementError(
            'OpenRouter management request failed (status 500).',
            500,
        );

        await expectErrorCode(handleRevokeInferenceKey('alice', deps), 'internal');

        expect((await repo.get('alice'))?.status).to.equal('active');
    });

    it('revoke aborts when the upstream delete fails and keeps metadata active', async () => {
        const management = new FakeManagementClient();
        const { deps, secretStore, repo } = makeDeps({ management });
        await handleEnsureInferenceKey('alice', deps);
        management.failDeleteOld = true;

        await expectErrorCode(handleRevokeInferenceKey('alice', deps), 'internal');

        // Not reported as revoked: metadata stays active for a retry, and
        // the secret is untouched (the upstream key is disabled, not deleted).
        expect((await repo.get('alice'))?.status).to.equal('active');
        expect(await secretStore.get('alice', 'hash_1')).to.equal('sk-or-raw-1');
    });

    it('revoke aborts when the secret delete fails and keeps metadata active', async () => {
        const management = new FakeManagementClient();
        const secretStore = new FailDeleteSecretStore(management.log);
        const { deps, repo } = makeDeps({ management, secretStore });
        await handleEnsureInferenceKey('alice', deps);

        await expectErrorCode(handleRevokeInferenceKey('alice', deps), 'internal');

        expect((await repo.get('alice'))?.status).to.equal('active');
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
        expect(await secretStore.get('alice', 'hash_2')).to.equal('sk-or-raw-2');
        const finalMetadata = await repo.get('alice');
        expect(finalMetadata?.status === 'active' ? finalMetadata.keyHash : undefined).to.equal('hash_2');
    });
});

describe('InMemoryKeyProvisioningRepository.listProvisioned', () => {
    it('returns every seeded user with its metadata', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        for (const uid of ['alice', 'bob', 'carol']) {
            const token = `seed-${uid}`;
            await repo.claim(uid, token, NOW_MS);
            await repo.finalize(uid, token, { keyHash: `hash-${uid}`, limitUsd: 50, nowMs: NOW_MS });
        }
        await repo.claim('dave', 'seed-dave', NOW_MS);

        const entries = await repo.listProvisioned();

        expect(entries.map((entry) => entry.uid)).to.deep.equal(['alice', 'bob', 'carol', 'dave']);
        expect(entries[0].metadata).to.deep.equal({
            status: 'active',
            keyHash: 'hash-alice',
            limitUsd: 50,
            updatedAt: NOW_MS,
        });
        expect(entries[3].metadata.status).to.equal('provisioning');
    });
});
