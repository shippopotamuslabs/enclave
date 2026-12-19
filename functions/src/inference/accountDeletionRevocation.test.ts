import { expect } from 'chai';
import 'mocha';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    drainRevocationTombstones,
    handleRevokeKeyForAccountDeletion,
    InferenceKeyProvisioningInFlightError,
    revokeInferenceKeyForDeletion,
    revokeKeyForAccountDeletionOptions,
    RevokeKeyForAccountDeletionDeps,
} from './accountDeletionRevocation';
import { FakeManagementClient, FakeSecretStore } from './inferenceTestFakes';
import {
    handleEnsureInferenceKey,
    InMemoryKeyProvisioningRepository,
    KeyProvisioningDeps,
} from './keyProvisioning';
import { PROVISIONER_SERVICE_ACCOUNT } from './keyProvisioningRuntime';
import { InMemoryRevocationTombstoneStore } from './revocationTombstones';

const NOW_MS = Date.UTC(2026, 11, 18, 12, 0, 0);
const AUDIENCE = 'https://revokeKeyForAccountDeletion-123-uc.a.run.app';
const SA = ACCOUNT_DELETION_SERVICE_ACCOUNT;

function makeHarness() {
    const management = new FakeManagementClient();
    const secretStore = new FakeSecretStore();
    const repo = new InMemoryKeyProvisioningRepository();
    const provisioning: KeyProvisioningDeps = {
        management,
        secretStore,
        repo,
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => NOW_MS,
        newClaimToken: () => 'claim-token',
    };
    return { provisioning, management, secretStore, repo, tombstones: new InMemoryRevocationTombstoneStore() };
}

type Verify = RevokeKeyForAccountDeletionDeps['verifyCallerIdToken'];
const correctSa: Verify = async () => ({ email: SA });
const call = (h: ReturnType<typeof makeHarness>, verify: Verify, over: object = {}) =>
    handleRevokeKeyForAccountDeletion(
        { method: 'POST', authorization: 'Bearer good-token', body: { uid: 'uid-key' }, audience: AUDIENCE, ...over },
        { verifyCallerIdToken: verify, provisioning: h.provisioning },
    );

describe('revokeKeyForAccountDeletion endpoint (ENC-1036 slice 9)', () => {
    it('pins provisioner SA, region, and account-deletion-only invoker', () => {
        const o = revokeKeyForAccountDeletionOptions;
        expect(o.region).to.equal('us-central1');
        expect(o.serviceAccount).to.equal(PROVISIONER_SERVICE_ACCOUNT);
        expect(o.invoker).to.equal(SA);
        expect(o.invoker).to.not.equal('public');
        expect(o.secrets).to.have.lengthOf(1);
    });

    it('401s with no Authorization header and touches nothing', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        expect((await call(h, correctSa, { authorization: undefined })).status).to.equal(401);
        expect(h.management.patches).to.deep.equal([]);
    });

    it('401s on a bad ID token', async () => {
        const h = makeHarness();
        const verify: Verify = async () => { throw new Error('invalid token'); };
        expect((await call(h, verify)).status).to.equal(401);
    });

    it('403s a valid token from the wrong service account', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        const verify: Verify = async () => ({ email: 'enclave-functions-core@enclave-497101.iam.gserviceaccount.com' });
        expect((await call(h, verify)).status).to.equal(403);
        expect(h.management.patches).to.deep.equal([]);
    });

    it('revokes key + deletes secret for the account-deletion SA', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        const hash = [...h.management.infos.keys()][0];
        const verify: Verify = async (token, audience) => {
            expect(token).to.equal('good-token');
            expect(audience).to.equal(AUDIENCE);
            return { email: SA };
        };
        expect(await call(h, verify)).to.deep.equal({ status: 200, body: { status: 'revoked' } });
        expect(h.management.infos.has(hash)).to.equal(false);
        expect(await h.secretStore.get('uid-key', hash)).to.equal(undefined);
    });

    it('400s a malformed uid after authentication', async () => {
        const h = makeHarness();
        expect((await call(h, correctSa, { body: { uid: '../escape' } })).status).to.equal(400);
    });

    it('409s while provisioning is in flight', async () => {
        const h = makeHarness();
        await h.repo.claim('uid-prov', 'claim-token', NOW_MS);
        expect((await call(h, correctSa, { body: { uid: 'uid-prov' } })).status).to.equal(409);
    });
});

describe('revokeInferenceKeyForDeletion', () => {
    it('sweeps upstream key + secret by uid when metadata is already deleted', async () => {
        const h = makeHarness();
        // Hyphen-free uid: the secret-id parser splits at the last hyphen
        // (Firebase uids contain none), so a hyphenated test uid would
        // parse to a different uid and never match the sweep filter.
        h.management.upstreamKeys = [{ hash: 'hashgone', name: 'enclave-uid123' }];
        h.secretStore.seed('uid123', 'hashgone', NOW_MS);
        expect(await revokeInferenceKeyForDeletion('uid123', h.provisioning)).to.equal('not-provisioned');
        expect(h.management.upstreamKeys).to.deep.equal([]);
        expect(await h.secretStore.get('uid123', 'hashgone')).to.equal(undefined);
    });

    it('throws in-flight for a provisioning claim', async () => {
        const h = makeHarness();
        await h.repo.claim('uid-prov', 'claim-token', NOW_MS);
        let caught: unknown;
        try {
            await revokeInferenceKeyForDeletion('uid-prov', h.provisioning);
        } catch (error) {
            caught = error;
        }
        expect(caught).to.be.instanceOf(InferenceKeyProvisioningInFlightError);
    });
});

describe('drainRevocationTombstones', () => {
    it('revokes, deletes secret, and clears the tombstone on success', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        const hash = [...h.management.infos.keys()][0];
        await h.tombstones.write('uid-key', NOW_MS);
        expect(await drainRevocationTombstones(h.tombstones, h.provisioning)).to.deep.equal({ drained: 1, failures: 0 });
        expect(await h.tombstones.list()).to.deep.equal([]);
        expect(await h.secretStore.get('uid-key', hash)).to.equal(undefined);
    });

    it('keeps the tombstone when revocation fails', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        h.management.updateKeyError = new Error('upstream unavailable');
        await h.tombstones.write('uid-key', NOW_MS);
        expect(await drainRevocationTombstones(h.tombstones, h.provisioning)).to.deep.equal({ drained: 0, failures: 1 });
        expect(await h.tombstones.list()).to.deep.equal(['uid-key']);
    });
});
