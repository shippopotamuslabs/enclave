import { expect } from 'chai';
import 'mocha';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    bearerTokenFromHeaders,
    drainRevocationTombstones,
    handleRevokeKeyForAccountDeletion,
    InferenceKeyProvisioningInFlightError,
    revokeInferenceKeyForDeletion,
    revokeKeyForAccountDeletionOptions,
    requestRevocationForAccountDeletion,
    RevocationEndpointError,
    RevokeKeyForAccountDeletionDeps,
    verifiedEmailFromPayload,
} from './accountDeletionRevocation';
import { FakeManagementClient, FakeSecretStore } from './inferenceTestFakes';
import { CLAIM_TTL_MS, handleEnsureInferenceKey, InMemoryKeyProvisioningRepository, KeyProvisioningDeps } from './keyProvisioning';
import { PROVISIONER_SERVICE_ACCOUNT } from './keyProvisioningRuntime';
import { OpenRouterManagementError } from './openRouterKeysClient';
import { InMemoryRevocationTombstoneStore, isValidRevocationUid } from './revocationTombstones';

const NOW_MS = Date.UTC(2026, 11, 18, 12, 0, 0);
const AUDIENCE = 'https://revokeKeyForAccountDeletion-123-uc.a.run.app';
const SA = ACCOUNT_DELETION_SERVICE_ACCOUNT;
function makeHarness() {
    const management = new FakeManagementClient();
    const secretStore = new FakeSecretStore();
    const repo = new InMemoryKeyProvisioningRepository();
    const provisioning: KeyProvisioningDeps = {
        management, secretStore, repo,
        getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
        nowMs: () => NOW_MS, newClaimToken: () => 'claim-token',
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
        expect(o.region).to.equal('us-central1'); expect(o.serviceAccount).to.equal(PROVISIONER_SERVICE_ACCOUNT);
        expect(o.invoker).to.equal(SA); expect(o.invoker).to.not.equal('public'); expect(o.secrets).to.have.lengthOf(1);
    });
    it('401s with no Authorization header and touches nothing', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        expect((await call(h, correctSa, { authorization: undefined })).status).to.equal(401); expect(h.management.patches).to.deep.equal([]);
    });
    it('401s on a bad ID token and on audience mismatch (F2)', async () => {
        const h = makeHarness();
        const bad: Verify = async () => { throw new Error('invalid token'); };
        expect((await call(h, bad)).status).to.equal(401);
        const pinned: Verify = async (_t, aud) => {
            if (aud !== AUDIENCE) throw new Error('wrong audience');
            return { email: SA };
        };
        expect((await call(h, pinned, { audience: 'https://evil.example.com' })).status).to.equal(401);
    });
    it('fails closed with 401 when the configured audience is unset (F2)', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        let verified = false;
        const verify: Verify = async () => { verified = true; return { email: SA }; };
        expect((await call(h, verify, { audience: '' })).status).to.equal(401); expect(verified).to.equal(false); expect(h.management.patches).to.deep.equal([]);
    });
    it("403s a valid token from the wrong service account", async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        const verify: Verify = async () => ({ email: 'enclave-functions-core@enclave-497101.iam.gserviceaccount.com' });
        expect((await call(h, verify)).status).to.equal(403); expect(h.management.patches).to.deep.equal([]);
    });
    it('revokes key + deletes secret for the account-deletion SA', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        const hash = [...h.management.infos.keys()][0];
        const verify: Verify = async (token, audience) => {
            expect(token).to.equal('good-token'); expect(audience).to.equal(AUDIENCE);
            return { email: SA };
        };
        expect(await call(h, verify)).to.deep.equal({ status: 200, body: { status: 'revoked' } });
        expect(h.management.infos.has(hash)).to.equal(false); expect(await h.secretStore.get('uid-key', hash)).to.equal(undefined);
    });
    it('400s a malformed uid after authentication', async () => {
        const h = makeHarness();
        expect((await call(h, correctSa, { body: { uid: '../escape' } })).status).to.equal(400); expect((await call(h, correctSa, { body: { uid: '.' } })).status).to.equal(400);
    });
    it('409s while provisioning is fresh; stale claim sweeps instead (F3)', async () => {
        const h = makeHarness();
        await h.repo.claim('uid-prov', 'claim-token', NOW_MS);
        expect((await call(h, correctSa, { body: { uid: 'uid-prov' } })).status).to.equal(409);
        const stale = makeHarness();
        await stale.repo.claim('uid-stale', 'claim-token', NOW_MS - CLAIM_TTL_MS - 1);
        stale.management.upstreamKeys = [{ hash: 'hashstale', name: 'enclave-uid-stale' }];
        expect((await call(stale, correctSa, { body: { uid: 'uid-stale' } })).status).to.equal(200); expect(stale.management.upstreamKeys).to.deep.equal([]);
    });
});

describe('revokeInferenceKeyForDeletion', () => {
    it('sweeps upstream key + secret by uid when metadata is deleted; disables before delete (F5)', async () => {
        const h = makeHarness();
        // Hyphen-free uid: secret-id parser splits at last hyphen, so a hyphenated uid would not match.
        h.management.upstreamKeys = [{ hash: 'hashgone', name: 'enclave-uid123' }];
        h.secretStore.seed('uid123', 'hashgone', NOW_MS);
        expect(await revokeInferenceKeyForDeletion('uid123', h.provisioning)).to.equal('not-provisioned');
        expect(h.management.patches).to.deep.equal([{ hash: 'hashgone', patch: { disabled: true } }]);
        const upd = h.management.log.findIndex((l) => l.startsWith('update:hashgone'));
        const del = h.management.log.findIndex((l) => l === 'delete:hashgone');
        expect(upd).to.be.greaterThanOrEqual(0); expect(del).to.be.greaterThan(upd);
        expect(h.management.upstreamKeys).to.deep.equal([]); expect(await h.secretStore.get('uid123', 'hashgone')).to.equal(undefined);
    });
    it('still deletes when disable returns 404 (F5)', async () => {
        const h = makeHarness();
        h.management.upstreamKeys = [{ hash: 'hashgone', name: 'enclave-uid123' }];
        h.management.updateKeyError = new OpenRouterManagementError('not found', 404);
        expect(await revokeInferenceKeyForDeletion('uid123', h.provisioning)).to.equal('not-provisioned');
        expect(h.management.upstreamKeys).to.deep.equal([]);
    });
    it('aborts sweep when metadata becomes active mid-sweep (F4)', async () => {
        const h = makeHarness();
        h.management.upstreamKeys = [{ hash: 'hashgone', name: 'enclave-uid123' }];
        const orig = h.repo.get.bind(h.repo);
        let first = true;
        h.repo.get = async (uid) => {
            if (first) { first = false; return orig(uid); }
            return { status: 'active' as const, keyHash: 'hashgone', limitUsd: 1, updatedAt: NOW_MS };
        };
        let caught: unknown;
        try { await revokeInferenceKeyForDeletion('uid123', h.provisioning); } catch (e) { caught = e; }
        expect(caught).to.be.instanceOf(InferenceKeyProvisioningInFlightError); expect(h.management.patches).to.deep.equal([]); expect(h.management.upstreamKeys).to.have.lengthOf(1);
    });
    it('throws in-flight only for a fresh provisioning claim (F3)', async () => {
        const h = makeHarness();
        await h.repo.claim('uid-prov', 'claim-token', NOW_MS);
        let caught: unknown;
        try { await revokeInferenceKeyForDeletion('uid-prov', h.provisioning); } catch (e) { caught = e; }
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
        expect(await h.tombstones.list()).to.deep.equal([]); expect(await h.secretStore.get('uid-key', hash)).to.equal(undefined);
    });
    it('keeps the tombstone when revocation fails', async () => {
        const h = makeHarness();
        await handleEnsureInferenceKey('uid-key', h.provisioning);
        h.management.updateKeyError = new Error('upstream unavailable');
        await h.tombstones.write('uid-key', NOW_MS);
        expect(await drainRevocationTombstones(h.tombstones, h.provisioning)).to.deep.equal({ drained: 0, failures: 1 });
        expect(await h.tombstones.list()).to.deep.equal(['uid-key']);
    });
    it('lists keys/secrets once per drain for N tombstones (F6)', async () => {
        const h = makeHarness();
        let kc = 0; let sc = 0;
        const ok = h.management.listKeys.bind(h.management);
        h.management.listKeys = async () => { kc += 1; return ok(); };
        const os = h.secretStore.listUserKeySecrets.bind(h.secretStore);
        h.secretStore.listUserKeySecrets = async () => { sc += 1; return os(); };
        h.management.upstreamKeys = [{ hash: 'h1', name: 'enclave-u1' }, { hash: 'h2', name: 'enclave-u2' }];
        await h.tombstones.write('u1', NOW_MS); await h.tombstones.write('u2', NOW_MS);
        expect(await drainRevocationTombstones(h.tombstones, h.provisioning)).to.deep.equal({ drained: 2, failures: 0 });
        expect(kc).to.equal(1); expect(sc).to.equal(1); expect(h.management.upstreamKeys).to.deep.equal([]);
    });
});

describe('isValidRevocationUid (F7)', () => {
    it('rejects dot/reserved/whitespace/control/oversize; accepts normal uids', () => {
        for (const bad of ['.', '..', '__x__', 'a b', 'a/b', 'a\nb', 'x'.repeat(129), '']) {
            expect(isValidRevocationUid(bad), JSON.stringify(bad)).to.equal(false);
        }
        expect(isValidRevocationUid('Ab3_-x9')).to.equal(true); expect(isValidRevocationUid('x'.repeat(128))).to.equal(true);
    });
});

describe('requestRevocationForAccountDeletion client (ENC-1036 slice 9B)', () => {
    it('POSTs {uid} with an ID token whose audience is exactly the revocation URL', async () => {
        let audience = ''; let sentUrl = ''; let sentBody = ''; let sentAuth = '';
        const fetchFn = async (url: string, init: { headers: Record<string, string>; body: string; signal?: AbortSignal }) => {
            sentUrl = url; sentBody = init.body; sentAuth = init.headers.Authorization;
            return { ok: true, status: 200, json: async () => ({ status: 'revoked' }) } as Response;
        };
        const outcome = await requestRevocationForAccountDeletion('uid-key', {
            url: AUDIENCE,
            fetchIdToken: async (aud) => { audience = aud; return 'id-token'; },
            fetchFn: fetchFn as typeof fetch,
        });
        expect(outcome).to.equal('revoked'); expect(audience).to.equal(AUDIENCE); expect(sentUrl).to.equal(AUDIENCE);
        expect(sentAuth).to.equal('Bearer id-token'); expect(JSON.parse(sentBody)).to.deep.equal({ uid: 'uid-key' });
    });

    it('surfaces non-200 endpoint responses as RevocationEndpointError', async () => {
        let caught: unknown;
        try {
            await requestRevocationForAccountDeletion('uid-key', {
                url: AUDIENCE,
                fetchIdToken: async () => 'id-token',
                fetchFn: (async () => ({ ok: false, status: 409, json: async () => ({}) })) as unknown as typeof fetch,
            });
        } catch (error) { caught = error; }
        expect(caught).to.be.instanceOf(RevocationEndpointError); expect((caught as RevocationEndpointError).status).to.equal(409);
    });

    it('returns not-provisioned only when HTTP 200 status is explicitly not-provisioned', async () => {
        const outcome = await requestRevocationForAccountDeletion('uid-key', {
            url: AUDIENCE,
            fetchIdToken: async () => 'id-token',
            fetchFn: (async () => ({ ok: true, status: 200, json: async () => ({ status: 'not-provisioned' }) })) as unknown as typeof fetch,
        });
        expect(outcome).to.equal('not-provisioned');
    });

    it('throws RevocationEndpointError on HTTP 200 with an unexpected or missing status', async () => {
        for (const payload of [{ status: 'unexpected' }, {}, null]) {
            let caught: unknown;
            try {
                await requestRevocationForAccountDeletion('uid-key', {
                    url: AUDIENCE,
                    fetchIdToken: async () => 'id-token',
                    fetchFn: (async () => ({ ok: true, status: 200, json: async () => payload })) as unknown as typeof fetch,
                });
            } catch (error) { caught = error; }
            expect(caught, JSON.stringify(payload)).to.be.instanceOf(RevocationEndpointError);
            expect((caught as RevocationEndpointError).status).to.equal(200);
        }
    });

    it('reads bearer token from either Authorization or lowercase authorization header', () => {
        expect(bearerTokenFromHeaders({ Authorization: 'Bearer upper-token' })).to.equal('upper-token');
        expect(bearerTokenFromHeaders({ authorization: 'Bearer lower-token' })).to.equal('lower-token');
        expect(() => bearerTokenFromHeaders({})).to.throw('no bearer token');
        expect(() => bearerTokenFromHeaders({ authorization: 'Basic abc' })).to.throw('no bearer token');
    });

    it('requires email_verified === true when extracting verified caller email', () => {
        expect(verifiedEmailFromPayload({ email: SA, email_verified: true })).to.deep.equal({ email: SA });
        expect(() => verifiedEmailFromPayload({ email: SA, email_verified: false })).to.throw('not verified');
        expect(() => verifiedEmailFromPayload({ email: SA })).to.throw('not verified');
        expect(() => verifiedEmailFromPayload(undefined)).to.throw('not verified');
    });
});
