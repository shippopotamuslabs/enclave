import { expect } from 'chai';
import 'mocha';
import { EntitlementDocs } from '../entitlement/assertEntitled';
import { FakeManagementClient, FakeSecretStore } from './inferenceTestFakes';
import {
    CLAIM_TTL_MS,
    enclaveKeyName,
    InMemoryKeyProvisioningRepository,
    parseEnclaveKeyName,
    ProvisionedUser,
} from './keyProvisioning';
import {
    KeyReconciliationDeps,
    runKeyReconciliation,
} from './keyReconciliation';
import { InMemoryRevocationTombstoneStore } from './revocationTombstones';
import {
    OpenRouterKeyInfo,
    OpenRouterManagementError,
} from './openRouterKeysClient';
import { UsageSummary } from './usageLedger';

const NOW_MS = Date.UTC(2026, 11, 17, 12, 0, 0);
const MONTH_PERIOD_KEY = 'm_2026-12';
const FREE_ACCESS_DOCS: EntitlementDocs = { override: { freeAccess: true } };
const HOUR_MS = 60 * 60 * 1000;

function ledgerSummary(settledTokensMicroUsd: number): UsageSummary {
    return {
        allowanceMicroUsd: 50_000_000,
        settledTokensMicroUsd,
        settledComputeMicroUsd: 0,
        reservedTokensMicroUsd: 0,
        reservedComputeMicroUsd: 0,
        periodStartMillis: NOW_MS,
        periodEndMillis: NOW_MS + 24 * HOUR_MS,
        updatedAt: NOW_MS,
    };
}

async function seedActive(
    repo: InMemoryKeyProvisioningRepository,
    uid: string,
    keyHash: string,
    limitUsd = 50,
): Promise<void> {
    const token = `seed-${uid}`;
    await repo.claim(uid, token, NOW_MS);
    await repo.finalize(uid, token, { keyHash, limitUsd, nowMs: NOW_MS });
}

interface Harness {
    deps: KeyReconciliationDeps;
    management: FakeManagementClient;
    secretStore: FakeSecretStore;
    repo: InMemoryKeyProvisioningRepository;
    tombstones: InMemoryRevocationTombstoneStore;
    log: string[];
    ledgerCalls: string[];
}

function makeHarness(options: {
    provisioned?: ProvisionedUser[];
    docsByUid?: Record<string, EntitlementDocs>;
    ledgerByKey?: Record<string, UsageSummary | undefined>;
    repo?: InMemoryKeyProvisioningRepository;
    tombstones?: InMemoryRevocationTombstoneStore;
}): Harness {
    const log: string[] = [];
    const management = new FakeManagementClient(log);
    const secretStore = new FakeSecretStore(log);
    const repo = options.repo ?? new InMemoryKeyProvisioningRepository();
    const ledgerCalls: string[] = [];
    // Entries passed here are the listing the sweep sees; tests that seed
    // the repo directly (e.g. the 250-user sweep) omit this and use the
    // repository's own listProvisioned.
    const provisionedEntries = options.provisioned;
    if (provisionedEntries) {
        repo.listProvisioned = async () =>
            provisionedEntries.map((entry) => ({ uid: entry.uid, metadata: { ...entry.metadata } }));
    }
    const docsByUid = options.docsByUid ?? {};
    const ledgerByKey = options.ledgerByKey ?? {};
    const tombstones = options.tombstones ?? new InMemoryRevocationTombstoneStore();
    const deps: KeyReconciliationDeps = {
        management,
        secretStore,
        repo,
        tombstones,
        getEntitlementDocs: async (uid) => docsByUid[uid] ?? FREE_ACCESS_DOCS,
        getLedgerSummary: async (uid, periodKey) => {
            ledgerCalls.push(`${uid}/${periodKey}`);
            return ledgerByKey[`${uid}/${periodKey}`];
        },
        nowMs: () => NOW_MS,
        newClaimToken: () => 'sweep-claim',
    };
    return { deps, management, secretStore, repo, tombstones, log, ledgerCalls };
}

function activeEntry(uid: string, keyHash: string): ProvisionedUser {
    return {
        uid,
        metadata: { status: 'active', keyHash, limitUsd: 50, updatedAt: NOW_MS },
    };
}

function keyInfo(hash: string, overrides: Partial<OpenRouterKeyInfo> = {}): OpenRouterKeyInfo {
    return {
        hash,
        limitUsd: 50,
        usageMicroUsd: 5_000_000,
        usageMonthlyMicroUsd: 5_000_000,
        disabled: false,
        ...overrides,
    };
}

describe('parseEnclaveKeyName', () => {
    it('extracts the uid from enclave-<uid> and rejects other names', () => {
        expect(parseEnclaveKeyName('enclave-alice')).to.equal('alice');
        expect(parseEnclaveKeyName('enclave-')).to.equal(undefined);
        expect(parseEnclaveKeyName('someone-elses-key')).to.equal(undefined);
        expect(parseEnclaveKeyName(undefined)).to.equal(undefined);
    });

    it('round-trips enclaveKeyName', () => {
        expect(enclaveKeyName('alice')).to.equal('enclave-alice');
        expect(parseEnclaveKeyName(enclaveKeyName('user-123'))).to.equal('user-123');
    });
});

describe('runKeyReconciliation per-user checks', () => {
    it('entitled and in-sync user is a no-op', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management, secretStore } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA'));
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];
        secretStore.seed('alice', 'hashA', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary).to.deep.equal({
            checked: 1,
            tornDown: 0,
            limitPatched: 0,
            driftWarnings: 0,
            capPins: 0,
            missingUpstream: 0,
            disabledUpstream: 0,
            orphanKeysDeleted: 0,
            orphanSecretsDeleted: 0,
            proxyBindingsEnsured: 1,
            failures: 0,
        });
        expect(management.patches).to.deep.equal([]);
        expect(secretStore.ensuredProxyBindings).to.deep.equal(['openrouter-key-alice-hashA']);
        expect(await secretStore.get('alice', 'hashA')).to.equal('sk-or-raw');
    });

    it('unentitled user is torn down in revoke order: disable -> delete -> secret -> revoked metadata', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management, secretStore, log } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            docsByUid: { alice: {} },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA'));
        secretStore.seed('alice', 'hashA', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.tornDown).to.equal(1);
        expect(summary.checked).to.equal(1);
        expect(log).to.deep.equal([
            'update:hashA:limit=undefined:disabled=true',
            'delete:hashA',
            'secret-delete:alice:hashA',
        ]);
        expect(await secretStore.get('alice', 'hashA')).to.equal(undefined);
        expect((await repo.get('alice'))?.status).to.equal('revoked');
        // Torn-down user must not be double-counted as missing upstream or failure.
        expect(summary.missingUpstream).to.equal(0);
        expect(summary.failures).to.equal(0);
    });

    it('plan change patches only the upstream limit', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA', 20);
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA', { limitUsd: 20 }));
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.limitPatched).to.equal(1);
        expect(management.patches).to.deep.equal([{ hash: 'hashA', patch: { limitUsd: 50 } }]);
    });

    it('limit within the $0.01 tolerance is not patched', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA', { limitUsd: 50.005 }));
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.limitPatched).to.equal(0);
        expect(management.patches).to.deep.equal([]);
    });

    it('drift warns on both sides of the threshold and not at exactly the threshold', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        await seedActive(repo, 'bob', 'hashB');
        await seedActive(repo, 'carol', 'hashC');
        const { deps, management } = makeHarness({
            provisioned: [
                activeEntry('alice', 'hashA'),
                activeEntry('bob', 'hashB'),
                activeEntry('carol', 'hashC'),
            ],
            ledgerByKey: {
                [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(10_000_000),
                [`bob/${MONTH_PERIOD_KEY}`]: ledgerSummary(20_000_000),
                [`carol/${MONTH_PERIOD_KEY}`]: ledgerSummary(10_000_000),
            },
            repo,
        });
        // Allowance $50 -> threshold max($1, 10%) = $5 = 5_000_000 micro.
        // Lifetime figures deliberately differ from monthly: drift is judged
        // on usageMonthlyMicroUsd only.
        management.infos.set(
            'hashA',
            keyInfo('hashA', { usageMicroUsd: 100_000_000, usageMonthlyMicroUsd: 20_000_000 }),
        );
        management.infos.set(
            'hashB',
            keyInfo('hashB', { usageMicroUsd: 1_000_000, usageMonthlyMicroUsd: 10_000_000 }),
        );
        management.infos.set(
            'hashC',
            keyInfo('hashC', { usageMicroUsd: 1_000_000, usageMonthlyMicroUsd: 15_000_000 }),
        );
        management.upstreamKeys = [
            { hash: 'hashA', name: 'enclave-alice' },
            { hash: 'hashB', name: 'enclave-bob' },
            { hash: 'hashC', name: 'enclave-carol' },
        ];

        const summary = await runKeyReconciliation(deps);

        expect(summary.driftWarnings).to.equal(2);
        expect(summary.capPins).to.equal(0);
        expect(summary.failures).to.equal(0);
    });

    it('cap-pin anomaly errors when upstream usage is pinned at the limit but the ledger is low', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(10_000_000) },
            repo,
        });
        // Lifetime differs from monthly: cap-pin is judged on monthly only.
        management.infos.set(
            'hashA',
            keyInfo('hashA', { usageMicroUsd: 100_000_000, usageMonthlyMicroUsd: 49_500_000 }),
        );
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.capPins).to.equal(1);
    });

    it('huge lifetime usage with monthly equal to ledger fires no drift and no cap-pin', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set(
            'hashA',
            keyInfo('hashA', { usageMicroUsd: 500_000_000, usageMonthlyMicroUsd: 5_000_000 }),
        );
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.driftWarnings).to.equal(0);
        expect(summary.capPins).to.equal(0);
        expect(summary.failures).to.equal(0);
    });

    it('monthly drift beyond threshold fires even when lifetime equals ledger', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        // Lifetime matches the ledger; monthly is $20 vs $5 ledger (diff $15 > $5 threshold).
        management.infos.set(
            'hashA',
            keyInfo('hashA', { usageMicroUsd: 5_000_000, usageMonthlyMicroUsd: 20_000_000 }),
        );
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.driftWarnings).to.equal(1);
        expect(summary.capPins).to.equal(0);
        expect(summary.failures).to.equal(0);
    });

    it('non-monthly (Stripe) periods skip drift and cap-pin checks without reading the ledger', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const stripeDocs: EntitlementDocs = {
            stripe: { active: true, expiryTimeMillis: NOW_MS + 30 * 24 * HOUR_MS },
        };
        const { deps, management, ledgerCalls } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            docsByUid: { alice: stripeDocs },
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(0) },
            repo,
        });
        // Standard plan allowance $20; upstream limit already matches it.
        management.infos.set(
            'hashA',
            keyInfo('hashA', {
                limitUsd: 20,
                usageMicroUsd: 19_900_000,
                usageMonthlyMicroUsd: 19_900_000,
            }),
        );
        management.upstreamKeys = [{ hash: 'hashA', name: 'enclave-alice' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.driftWarnings).to.equal(0);
        expect(summary.capPins).to.equal(0);
        expect(summary.limitPatched).to.equal(0);
        expect(ledgerCalls).to.deep.equal([]);
    });

    it('active metadata with a 404 upstream key logs missing-upstream and changes nothing', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management, secretStore } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            repo,
        });
        secretStore.seed('alice', 'hashA', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.missingUpstream).to.equal(1);
        expect(summary.failures).to.equal(0);
        expect(summary.tornDown).to.equal(0);
        expect(management.patches).to.deep.equal([]);
        expect((await repo.get('alice'))?.status).to.equal('active');
        expect(await secretStore.get('alice', 'hashA')).to.equal('sk-or-raw');
    });

    it('entitled Stripe user without a finite expiry is never torn down', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const stripeNoExpiry: EntitlementDocs = {
            stripe: { active: true, stripeCustomerId: 'cus_1', stripeSubscriptionId: 'sub_1' },
        };
        const { deps, management, secretStore, log } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            docsByUid: { alice: stripeNoExpiry },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA'));
        secretStore.seed('alice', 'hashA', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.failures).to.equal(1);
        expect(summary.tornDown).to.equal(0);
        expect(summary.limitPatched).to.equal(0);
        expect(management.patches).to.deep.equal([]);
        expect(log.filter((entry) => entry.startsWith('delete:'))).to.deep.equal([]);
        expect(log.filter((entry) => entry.startsWith('secret-delete:'))).to.deep.equal([]);
        expect((await repo.get('alice'))?.status).to.equal('active');
        expect(await secretStore.get('alice', 'hashA')).to.equal('sk-or-raw');
    });

    it('disabled upstream key is counted and left alone (no patch, no drift/cap-pin)', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management, secretStore } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(0) },
            repo,
        });
        management.infos.set(
            'hashA',
            keyInfo('hashA', { limitUsd: 20, disabled: true, usageMonthlyMicroUsd: 49_500_000 }),
        );
        secretStore.seed('alice', 'hashA', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.disabledUpstream).to.equal(1);
        expect(summary.limitPatched).to.equal(0);
        expect(summary.driftWarnings).to.equal(0);
        expect(summary.capPins).to.equal(0);
        expect(summary.failures).to.equal(0);
        expect(management.patches).to.deep.equal([]);
        expect((await repo.get('alice'))?.status).to.equal('active');
        expect(await secretStore.get('alice', 'hashA')).to.equal('sk-or-raw');
    });

    it('revoked users and stale provisioning claims are skipped without upstream calls', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        await repo.markRevoked('alice', NOW_MS);
        await repo.claim('bob', 'seed-bob', NOW_MS - CLAIM_TTL_MS - 1_000);
        const { deps, management, log } = makeHarness({
            provisioned: [
                { uid: 'alice', metadata: { status: 'revoked', updatedAt: NOW_MS } },
                {
                    uid: 'bob',
                    metadata: {
                        status: 'provisioning',
                        claimToken: 'seed-bob',
                        updatedAt: NOW_MS - CLAIM_TTL_MS - 1_000,
                    },
                },
            ],
            repo,
        });

        const summary = await runKeyReconciliation(deps);

        expect(summary.checked).to.equal(2);
        expect(summary.tornDown).to.equal(0);
        expect(summary.failures).to.equal(0);
        expect(management.patches).to.deep.equal([]);
        expect(log.filter((entry) => entry.startsWith('getKeyInfo'))).to.deep.equal([]);
    });

    it('one user throwing does not stop the others and is counted as a failure', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        await seedActive(repo, 'bob', 'hashB');
        const { deps, management } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA'), activeEntry('bob', 'hashB')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA'));
        management.infoErrors.set(
            'hashB',
            new OpenRouterManagementError('OpenRouter management request failed (status 500).', 500),
        );
        management.upstreamKeys = [
            { hash: 'hashA', name: 'enclave-alice' },
            { hash: 'hashB', name: 'enclave-bob' },
        ];

        const summary = await runKeyReconciliation(deps);

        expect(summary.checked).to.equal(2);
        expect(summary.failures).to.equal(1);
    });

    it('sweep checks every provisioned user via the repository listing (250 users)', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        for (let i = 0; i < 250; i += 1) {
            await seedActive(repo, `user${i}`, `hash${i}`);
        }
        const { deps } = makeHarness({ repo });

        const summary = await runKeyReconciliation(deps);

        expect(summary.checked).to.equal(250);
    });
});

describe('runKeyReconciliation orphan reaping', () => {
    it('reaps a metadata-missing upstream key and secret (account-deletion leftovers)', async () => {
        const { deps, management, secretStore, log } = makeHarness({ provisioned: [] });
        management.upstreamKeys = [
            { hash: 'orphanHash', name: 'enclave-ghost', createdAtMillis: NOW_MS - 2 * HOUR_MS },
        ];
        secretStore.seed('ghost', 'orphanHash', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanKeysDeleted).to.equal(1);
        expect(summary.orphanSecretsDeleted).to.equal(1);
        expect(summary.failures).to.equal(0);
        expect(log).to.include('delete:orphanHash');
        expect(log).to.include('secret-delete:ghost:orphanHash');
        expect(management.upstreamKeys).to.deep.equal([]);
        expect(await secretStore.get('ghost', 'orphanHash')).to.equal(undefined);
    });

    it('warns only on a young orphan key and never deletes it', async () => {
        const { deps, management } = makeHarness({ provisioned: [] });
        management.upstreamKeys = [
            { hash: 'youngHash', name: 'enclave-ghost', createdAtMillis: NOW_MS - 10 * 60_000 },
        ];

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanKeysDeleted).to.equal(0);
        expect(management.upstreamKeys).to.have.lengthOf(1);
    });

    it('warns only on an orphan key with unknown age and never deletes it', async () => {
        const { deps, management } = makeHarness({ provisioned: [] });
        management.upstreamKeys = [{ hash: 'agelessHash', name: 'enclave-ghost' }];

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanKeysDeleted).to.equal(0);
        expect(management.upstreamKeys).to.have.lengthOf(1);
    });

    it('deletes an orphan secret whose upstream key is gone', async () => {
        const { deps, secretStore } = makeHarness({ provisioned: [] });
        secretStore.seed('ghost', 'secretHash', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanSecretsDeleted).to.equal(1);
        expect(await secretStore.get('ghost', 'secretHash')).to.equal(undefined);
    });

    it('does not delete a young orphan secret', async () => {
        const { deps, secretStore } = makeHarness({ provisioned: [] });
        secretStore.seed('ghost', 'secretHash', NOW_MS - 5 * 60_000);

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanSecretsDeleted).to.equal(0);
        expect(await secretStore.get('ghost', 'secretHash')).to.equal('sk-or-raw');
    });

    it('reaps a rotated-away key and secret whose hash no longer matches active metadata', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'newHash');
        const { deps, management, secretStore } = makeHarness({
            provisioned: [activeEntry('alice', 'newHash')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('newHash', keyInfo('newHash'));
        management.upstreamKeys = [
            { hash: 'newHash', name: 'enclave-alice' },
            { hash: 'oldHash', name: 'enclave-alice', createdAtMillis: NOW_MS - 2 * HOUR_MS },
        ];
        secretStore.seed('alice', 'newHash', NOW_MS - 2 * HOUR_MS);
        secretStore.seed('alice', 'oldHash', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanKeysDeleted).to.equal(1);
        expect(summary.orphanSecretsDeleted).to.equal(1);
        expect(await secretStore.get('alice', 'newHash')).to.equal('sk-or-raw');
        expect(await secretStore.get('alice', 'oldHash')).to.equal(undefined);
    });

    it('ignores upstream keys whose names are not in the Enclave format', async () => {
        const { deps, management } = makeHarness({ provisioned: [] });
        management.upstreamKeys = [
            { hash: 'foreignHash', name: 'someone-elses-key', createdAtMillis: NOW_MS - 48 * HOUR_MS },
            { hash: 'namelessHash', createdAtMillis: NOW_MS - 48 * HOUR_MS },
        ];

        const summary = await runKeyReconciliation(deps);

        expect(summary.orphanKeysDeleted).to.equal(0);
        expect(summary.failures).to.equal(0);
        expect(management.upstreamKeys).to.have.lengthOf(2);
    });

    it('a failing listKeys counts one failure but orphan secrets are still reaped', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'alice', 'hashA');
        const { deps, management, secretStore } = makeHarness({
            provisioned: [activeEntry('alice', 'hashA')],
            ledgerByKey: { [`alice/${MONTH_PERIOD_KEY}`]: ledgerSummary(5_000_000) },
            repo,
        });
        management.infos.set('hashA', keyInfo('hashA'));
        management.listKeysError = new OpenRouterManagementError(
            'OpenRouter management request failed (status 500).',
            500,
        );
        secretStore.seed('ghost', 'secretHash', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.checked).to.equal(1);
        expect(summary.failures).to.equal(1);
        expect(summary.orphanSecretsDeleted).to.equal(1);
        expect(await secretStore.get('ghost', 'secretHash')).to.equal(undefined);
    });
});

describe('runKeyReconciliation revocation tombstone drain (ENC-1036 slice 9)', () => {
    it('drains a tombstone during the sweep: revokes key, deletes secret, clears tombstone', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'ghost', 'hashG');
        const tombstones = new InMemoryRevocationTombstoneStore();
        await tombstones.write('ghost', NOW_MS);
        const { deps, management, secretStore } = makeHarness({ provisioned: [], repo, tombstones });
        management.infos.set('hashG', keyInfo('hashG'));
        secretStore.seed('ghost', 'hashG', NOW_MS - 2 * HOUR_MS);

        const summary = await runKeyReconciliation(deps);

        expect(summary.failures).to.equal(0);
        expect(await tombstones.list()).to.deep.equal([]);
        expect(management.infos.has('hashG')).to.equal(false);
        expect(await secretStore.get('ghost', 'hashG')).to.equal(undefined);
    });

    it('keeps the tombstone and counts a failure when the drain revocation fails', async () => {
        const repo = new InMemoryKeyProvisioningRepository();
        await seedActive(repo, 'ghost', 'hashG');
        const tombstones = new InMemoryRevocationTombstoneStore();
        await tombstones.write('ghost', NOW_MS);
        const { deps, management } = makeHarness({ provisioned: [], repo, tombstones });
        management.infos.set('hashG', keyInfo('hashG'));
        management.updateKeyError = new Error('upstream unavailable');

        const summary = await runKeyReconciliation(deps);

        expect(summary.failures).to.equal(1);
        expect(await tombstones.list()).to.deep.equal(['ghost']);
    });
});
