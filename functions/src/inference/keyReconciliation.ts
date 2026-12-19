import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { isEntitledFromDocs } from '../entitlement/assertEntitled';
import {
    CLAIM_TTL_MS,
    handleRevokeInferenceKey,
    KeyProvisioningDeps,
    parseEnclaveKeyName,
    ProvisionedUser,
    ProvisioningMetadata,
} from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
    PROVISIONER_SERVICE_ACCOUNT,
} from './keyProvisioningRuntime';
import {
    managementErrorStatus,
    OpenRouterKeyInfo,
} from './openRouterKeysClient';
import { drainRevocationTombstones } from './accountDeletionRevocation';
import { resolveAllowance } from './plans';
import {
    createFirestoreRevocationTombstoneStore,
    RevocationTombstoneStore,
} from './revocationTombstones';
import { UsageSummary, usdToMicro } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';

/**
 * ENC-1016: daily OpenRouter key reconciliation sweep.
 *
 * Per active user: entitlement loss tears the key down (via the landed
 * revoke handler), plan changes patch the upstream limit only, and
 * month-aligned usage drift / cap-pin anomalies are logged for operators.
 * Orphaned upstream keys and secrets (e.g. leftovers from a failed inline
 * revoke during account deletion, ENC-1043) are deleted only past a
 * one-hour grace age; unknown ages are warned about, never acted on.
 * Fail closed everywhere: unparseable money data skips the user with an
 * error log, never an action on a guess. The provisioned-user listing pages
 * through all metadata docs in the repository (no caller-side batch cap).
 * No auto-remint: a key deleted
 * upstream out-of-band stays unusable until the user rotates manually
 * (handleEnsureInferenceKey returns already-provisioned for active
 * metadata without consulting upstream, so it cannot heal this).
 */

export const ORPHAN_MIN_AGE_MS = 60 * 60 * 1000;
const LIMIT_TOLERANCE_USD = 0.01;
const DRIFT_FLOOR_MICRO_USD = 1_000_000;
const DRIFT_ALLOWANCE_FRACTION = 0.1;
const CAP_PIN_LIMIT_FRACTION = 0.99;
const CAP_PIN_LEDGER_FRACTION = 0.8;

export type KeyReconciliationDeps = KeyProvisioningDeps & {
    tombstones: RevocationTombstoneStore;
    getLedgerSummary(uid: string, periodKey: string): Promise<UsageSummary | undefined>;
};

export interface KeyReconciliationSummary {
    checked: number;
    tornDown: number;
    limitPatched: number;
    driftWarnings: number;
    capPins: number;
    missingUpstream: number;
    disabledUpstream: number;
    orphanKeysDeleted: number;
    orphanSecretsDeleted: number;
    proxyBindingsEnsured: number;
    failures: number;
}

function hashSuffix(hash: string): string {
    return hash.slice(-8);
}

function isOlderThan(ageBaseMillis: number | undefined, nowMs: number, minAgeMs: number): boolean {
    return ageBaseMillis !== undefined && nowMs - ageBaseMillis > minAgeMs;
}

async function reconcileUser(
    uid: string,
    metadata: ProvisioningMetadata,
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    metadataCache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const nowMs = deps.nowMs();
    if (metadata.status === 'revoked') {
        return;
    }
    if (metadata.status === 'provisioning') {
        if (nowMs - metadata.updatedAt > CLAIM_TTL_MS) {
            logger.warn('key reconciliation: stale provisioning claim ignored', { uid });
        }
        return;
    }

    const hash = metadata.keyHash;
    const docs = await deps.getEntitlementDocs(uid);
    if (!isEntitledFromDocs(docs, nowMs)) {
        logger.info('key reconciliation: tearing down key for unentitled user', {
            uid,
            reason: 'entitlement-lost',
        });
        const result = await handleRevokeInferenceKey(uid, deps);
        if (result.status === 'revoked') {
            summary.tornDown += 1;
            // Orphan phases must not treat the torn-down hash as active.
            metadataCache.delete(uid);
        }
        return;
    }
    const resolved = resolveAllowance(docs, nowMs);
    if (!resolved) {
        // Entitled per isEntitledFromDocs (e.g. Stripe doc without a finite
        // expiry) but no allowance resolves: never tear down on a guess.
        summary.failures += 1;
        logger.warn('key reconciliation: entitled user has no resolvable allowance', {
            uid,
            reason: 'entitled-but-no-allowance',
        });
        return;
    }

    let info: OpenRouterKeyInfo;
    try {
        info = await deps.management.getKeyInfo(hash);
    } catch (error) {
        if (managementErrorStatus(error) === 404) {
            summary.missingUpstream += 1;
            logger.error(
                'key reconciliation: active metadata but key missing upstream; manual rotate needed',
                { uid, hashSuffix: hashSuffix(hash) },
            );
            return;
        }
        throw error;
    }

    if (info.disabled) {
        summary.disabledUpstream += 1;
        logger.error(
            'key reconciliation: active metadata but upstream key disabled; manual rotate needed',
            { uid, hashSuffix: hashSuffix(hash) },
        );
        return;
    }

    if (
        info.limitUsd === null ||
        Math.abs(info.limitUsd - resolved.allowanceUsd) > LIMIT_TOLERANCE_USD
    ) {
        await deps.management.updateKey(hash, { limitUsd: resolved.allowanceUsd });
        summary.limitPatched += 1;
    }

    const allowanceMicroUsd = usdToMicro(resolved.allowanceUsd);
    if (!resolved.periodKey.startsWith('m_')) {
        logger.info('key reconciliation: drift check skipped for non-monthly period', {
            uid,
            periodKey: resolved.periodKey,
        });
        return;
    }
    const ledger = await deps.getLedgerSummary(uid, resolved.periodKey);
    const ledgerMicroUsd = ledger?.settledTokensMicroUsd ?? 0;
    const diffMicroUsd = info.usageMonthlyMicroUsd - ledgerMicroUsd;
    const driftThreshold = Math.max(
        DRIFT_FLOOR_MICRO_USD,
        Math.round(DRIFT_ALLOWANCE_FRACTION * allowanceMicroUsd),
    );
    if (Math.abs(diffMicroUsd) > driftThreshold) {
        summary.driftWarnings += 1;
        logger.warn('key reconciliation: usage drift between OpenRouter and ledger', {
            uid,
            orMonthlyUsageMicro: info.usageMonthlyMicroUsd,
            ledgerMicro: ledgerMicroUsd,
            diff: diffMicroUsd,
        });
    }
    const limitMicroUsd =
        info.limitUsd !== null ? usdToMicro(info.limitUsd) : allowanceMicroUsd;
    if (
        limitMicroUsd > 0 &&
        info.usageMonthlyMicroUsd >= CAP_PIN_LIMIT_FRACTION * limitMicroUsd &&
        ledgerMicroUsd < CAP_PIN_LEDGER_FRACTION * allowanceMicroUsd
    ) {
        summary.capPins += 1;
        logger.error('key reconciliation: possible off-proxy key use (cap-pin anomaly)', {
            uid,
            orMonthlyUsageMicro: info.usageMonthlyMicroUsd,
            limitMicro: limitMicroUsd,
            ledgerMicro: ledgerMicroUsd,
        });
    }
}

async function metadataByUid(
    deps: KeyReconciliationDeps,
    provisioned: ProvisionedUser[],
): Promise<Map<string, ProvisioningMetadata | undefined>> {
    const cache = new Map<string, ProvisioningMetadata | undefined>();
    for (const entry of provisioned) {
        cache.set(entry.uid, entry.metadata);
    }
    return cache;
}

async function lookupMetadata(
    uid: string,
    cache: Map<string, ProvisioningMetadata | undefined>,
    deps: KeyReconciliationDeps,
): Promise<ProvisioningMetadata | undefined> {
    if (!cache.has(uid)) {
        cache.set(uid, await deps.repo.get(uid));
    }
    return cache.get(uid);
}

function isActiveHash(
    metadata: ProvisioningMetadata | undefined,
    hash: string,
): boolean {
    return metadata?.status === 'active' && metadata.keyHash === hash;
}

interface OrphanSweep<T> {
    uidOf(item: T): string | undefined;
    hashOf(item: T): string;
    ageOf(item: T): number | undefined;
    deleteItem(item: T): Promise<void>;
    counter: 'orphanKeysDeleted' | 'orphanSecretsDeleted';
    tooYoungMessage: string;
    deletingMessage: string;
    deletingReason: string;
    failureMessage: string;
}

async function reapOrphans<T>(
    items: readonly T[],
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
    sweep: OrphanSweep<T>,
): Promise<void> {
    const nowMs = deps.nowMs();
    for (const item of items) {
        const uid = sweep.uidOf(item);
        if (!uid) {
            continue;
        }
        const hash = sweep.hashOf(item);
        try {
            const metadata = await lookupMetadata(uid, cache, deps);
            if (isActiveHash(metadata, hash)) {
                continue;
            }
            const ageMillis = sweep.ageOf(item);
            if (!isOlderThan(ageMillis, nowMs, ORPHAN_MIN_AGE_MS)) {
                logger.warn(sweep.tooYoungMessage, {
                    uid,
                    hashSuffix: hashSuffix(hash),
                    reason: ageMillis === undefined ? 'age-unknown' : 'too-young',
                });
                continue;
            }
            logger.info(sweep.deletingMessage, {
                uid,
                hashSuffix: hashSuffix(hash),
                reason: sweep.deletingReason,
            });
            await sweep.deleteItem(item);
            summary[sweep.counter] += 1;
        } catch {
            summary.failures += 1;
            logger.error(sweep.failureMessage, {
                uid,
                hashSuffix: hashSuffix(hash),
            });
        }
    }
}

async function reapOrphanKeys(
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const keys = await deps.management.listKeys();
    await reapOrphans(keys, deps, summary, cache, {
        uidOf: (key) => parseEnclaveKeyName(key.name),
        hashOf: (key) => key.hash,
        ageOf: (key) => key.createdAtMillis,
        deleteItem: (key) => deps.management.deleteKey(key.hash),
        counter: 'orphanKeysDeleted',
        tooYoungMessage: 'key reconciliation: orphan key not old enough to delete',
        deletingMessage: 'key reconciliation: deleting orphan upstream key',
        deletingReason: 'orphan-upstream-key',
        failureMessage: 'key reconciliation: failed to reap orphan upstream key',
    });
}

async function reapOrphanSecrets(
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const secrets = await deps.secretStore.listUserKeySecrets();
    await reapOrphans(secrets, deps, summary, cache, {
        uidOf: (secret) => secret.uid,
        hashOf: (secret) => secret.keyHash,
        ageOf: (secret) => secret.createTimeMillis,
        deleteItem: (secret) => deps.secretStore.delete(secret.uid, secret.keyHash),
        counter: 'orphanSecretsDeleted',
        tooYoungMessage: 'key reconciliation: orphan secret not old enough to delete',
        deletingMessage: 'key reconciliation: deleting orphan user-key secret',
        deletingReason: 'orphan-secret',
        failureMessage: 'key reconciliation: failed to reap orphan user-key secret',
    });
}

/**
 * ENC-1038 backfill: every ACTIVE user-key secret carries the inference
 * proxy's per-secret accessor binding, so secrets created before the
 * creation-time binding landed are healed before the proxy's project-wide
 * secretAccessor grant is dropped. Idempotent; runs before the orphan
 * reap so a secret about to be reaped is not bound pointlessly.
 */
async function backfillProxyBindings(
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const secrets = await deps.secretStore.listUserKeySecrets();
    for (const secret of secrets) {
        const metadata = await lookupMetadata(secret.uid, cache, deps);
        if (!isActiveHash(metadata, secret.keyHash)) {
            continue;
        }
        try {
            await deps.secretStore.ensureProxyBinding(secret.uid, secret.keyHash);
            summary.proxyBindingsEnsured += 1;
        } catch {
            summary.failures += 1;
            logger.error('key reconciliation: failed to ensure proxy binding', {
                uid: secret.uid,
                hashSuffix: hashSuffix(secret.keyHash),
            });
        }
    }
}

export async function runKeyReconciliation(
    deps: KeyReconciliationDeps,
): Promise<KeyReconciliationSummary> {
    const summary: KeyReconciliationSummary = {
        checked: 0,
        tornDown: 0,
        limitPatched: 0,
        driftWarnings: 0,
        capPins: 0,
        missingUpstream: 0,
        disabledUpstream: 0,
        orphanKeysDeleted: 0,
        orphanSecretsDeleted: 0,
        proxyBindingsEnsured: 0,
        failures: 0,
    };

    // ENC-1036 slice 9: drain account-deletion revocation tombstones first
    // so a drained user is already 'revoked' (or metadata-gone) when the
    // per-user checks below run. Failures keep their tombstone for the
    // next sweep and count as failures; the rest of the sweep proceeds.
    try {
        const drained = await drainRevocationTombstones(deps.tombstones, deps);
        summary.failures += drained.failures;
        if (drained.drained > 0) {
            logger.info('key reconciliation: revocation tombstones drained', {
                drained: drained.drained,
            });
        }
    } catch {
        summary.failures += 1;
        logger.error('key reconciliation: revocation tombstone drain failed');
    }

    const provisioned = await deps.repo.listProvisioned();
    summary.checked = provisioned.length;
    const cache = await metadataByUid(deps, provisioned);

    for (const entry of provisioned) {
        try {
            await reconcileUser(entry.uid, entry.metadata, deps, summary, cache);
        } catch {
            summary.failures += 1;
            logger.error('key reconciliation: per-user reconciliation failed', {
                uid: entry.uid,
            });
        }
    }

    try {
        await backfillProxyBindings(deps, summary, cache);
    } catch {
        summary.failures += 1;
        logger.error('key reconciliation: proxy binding backfill failed');
    }
    try {
        await reapOrphanKeys(deps, summary, cache);
    } catch {
        summary.failures += 1;
        logger.error('key reconciliation: orphan key sweep failed');
    }
    try {
        await reapOrphanSecrets(deps, summary, cache);
    } catch {
        summary.failures += 1;
        logger.error('key reconciliation: orphan secret sweep failed');
    }

    logger.info('key reconciliation: sweep complete', { ...summary });
    return summary;
}

function createDefaultKeyReconciliationDeps(): KeyReconciliationDeps {
    const db = admin.firestore();
    const usageLedger = createFirestoreUsageLedgerRepository(db);
    return {
        ...createDefaultKeyProvisioningDeps(db),
        tombstones: createFirestoreRevocationTombstoneStore(db),
        getLedgerSummary: (uid, periodKey) => usageLedger.getSummary(uid, periodKey),
    };
}

export const reconcileOpenRouterKeys = onSchedule(
    {
        schedule: 'every 24 hours',
        region: 'us-central1',
        timeoutSeconds: 540,
        serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    async () => {
        await runKeyReconciliation(createDefaultKeyReconciliationDeps());
    },
);
