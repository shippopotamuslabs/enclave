import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { randomUUID } from 'node:crypto';
import { EntitlementDocs, getEntitlementDocs } from '../entitlement/assertEntitled';
import {
    CLAIM_TTL_MS,
    createFirestoreKeyProvisioningRepository,
    handleRevokeInferenceKey,
    KeyProvisioningRepository,
    parseProvisioningMetadata,
    ProvisioningMetadata,
} from './keyProvisioning';
import {
    openRouterManagementKey,
    PROVISIONER_SERVICE_ACCOUNT,
} from './keyProvisioningCallables';
import {
    createOpenRouterManagementClient,
    OpenRouterKeyInfo,
    OpenRouterManagementClient,
} from './openRouterKeysClient';
import { resolveAllowance } from './plans';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
    UserKeySecretStore,
} from './userKeyStore';
import { UsageSummary } from './usageLedger';
import { createFirestoreUsageLedgerRepository } from './usageLedgerFirestore';

/**
 * ENC-1016: daily OpenRouter key reconciliation sweep.
 *
 * Per active user: entitlement loss tears the key down (via the landed
 * revoke handler), plan changes patch the upstream limit only, and
 * month-aligned usage drift / cap-pin anomalies are logged for operators.
 * Orphaned upstream keys and secrets (e.g. account-deletion leftovers —
 * deleteUserAccount recurses Firestore only) are deleted only past a
 * one-hour grace age; unknown ages are warned about, never acted on.
 * Fail closed everywhere: unparseable money data skips the user with an
 * error log, never an action on a guess. No auto-remint: a key deleted
 * upstream out-of-band stays unusable until the user rotates manually
 * (handleEnsureInferenceKey returns already-provisioned for active
 * metadata without consulting upstream, so it cannot heal this).
 */

export const RECONCILIATION_BATCH_LIMIT = 200;
export const ORPHAN_MIN_AGE_MS = 60 * 60 * 1000;
const LIMIT_TOLERANCE_USD = 0.01;
const DRIFT_FLOOR_MICRO_USD = 1_000_000;
const DRIFT_ALLOWANCE_FRACTION = 0.1;
const CAP_PIN_LIMIT_FRACTION = 0.99;
const CAP_PIN_LEDGER_FRACTION = 0.8;
const MICRO_USD_PER_USD = 1_000_000;

export interface ProvisionedUser {
    uid: string;
    metadata: ProvisioningMetadata;
}

export interface KeyReconciliationDeps {
    management: OpenRouterManagementClient;
    secretStore: UserKeySecretStore;
    repo: KeyProvisioningRepository;
    listProvisioned(limit: number): Promise<ProvisionedUser[]>;
    getEntitlementDocs(uid: string): Promise<EntitlementDocs>;
    getLedgerSummary(uid: string, periodKey: string): Promise<UsageSummary | undefined>;
    nowMs(): number;
    newClaimToken(): string;
}

export interface KeyReconciliationSummary {
    checked: number;
    tornDown: number;
    limitPatched: number;
    driftWarnings: number;
    capPins: number;
    missingUpstream: number;
    orphanKeysDeleted: number;
    orphanSecretsDeleted: number;
    failures: number;
}

/** Minted key names are `enclave-<uid>` (keyProvisioning.mintAndStore). */
export function uidFromEnclaveKeyName(name: string | undefined): string | undefined {
    if (!name || !name.startsWith('enclave-')) {
        return undefined;
    }
    const uid = name.slice('enclave-'.length);
    if (uid.length === 0 || uid.includes('/') || /\s/.test(uid)) {
        return undefined;
    }
    return uid;
}

function hashSuffix(hash: string): string {
    return hash.slice(-8);
}

function isNotFound(error: unknown): boolean {
    if (error !== null && typeof error === 'object' && 'status' in error) {
        return (error as { status?: unknown }).status === 404;
    }
    return false;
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
    const resolved = resolveAllowance(docs, nowMs);
    if (!resolved) {
        logger.info('key reconciliation: tearing down key for unentitled user', {
            uid,
            reason: 'entitlement-lost',
        });
        const result = await handleRevokeInferenceKey(uid, {
            management: deps.management,
            secretStore: deps.secretStore,
            repo: deps.repo,
            getEntitlementDocs: deps.getEntitlementDocs,
            nowMs: deps.nowMs,
            newClaimToken: deps.newClaimToken,
        });
        if (result.status === 'revoked') {
            summary.tornDown += 1;
            // Orphan phases must not treat the torn-down hash as active
            // (a secret whose delete failed inside revoke is still reapable).
            metadataCache.delete(uid);
        }
        return;
    }

    let info: OpenRouterKeyInfo;
    try {
        info = await deps.management.getKeyInfo(hash);
    } catch (error) {
        if (isNotFound(error)) {
            summary.missingUpstream += 1;
            logger.error(
                'key reconciliation: active metadata but key missing upstream; manual rotate needed',
                { uid, hashSuffix: hashSuffix(hash) },
            );
            return;
        }
        throw error;
    }

    if (
        info.limitUsd === null ||
        Math.abs(info.limitUsd - resolved.allowanceUsd) > LIMIT_TOLERANCE_USD
    ) {
        await deps.management.updateKey(hash, { limitUsd: resolved.allowanceUsd });
        summary.limitPatched += 1;
    }

    const allowanceMicroUsd = Math.round(resolved.allowanceUsd * MICRO_USD_PER_USD);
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
        info.limitUsd !== null
            ? Math.round(info.limitUsd * MICRO_USD_PER_USD)
            : allowanceMicroUsd;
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

async function reapOrphanKeys(
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const keys = await deps.management.listKeys();
    const nowMs = deps.nowMs();
    for (const key of keys) {
        const uid = uidFromEnclaveKeyName(key.name);
        if (!uid) {
            continue;
        }
        try {
            const metadata = await lookupMetadata(uid, cache, deps);
            if (isActiveHash(metadata, key.hash)) {
                continue;
            }
            if (!isOlderThan(key.createdAtMillis, nowMs, ORPHAN_MIN_AGE_MS)) {
                logger.warn('key reconciliation: orphan key not old enough to delete', {
                    uid,
                    hashSuffix: hashSuffix(key.hash),
                    reason: key.createdAtMillis === undefined ? 'age-unknown' : 'too-young',
                });
                continue;
            }
            logger.info('key reconciliation: deleting orphan upstream key', {
                uid,
                hashSuffix: hashSuffix(key.hash),
                reason: 'orphan-upstream-key',
            });
            await deps.management.deleteKey(key.hash);
            summary.orphanKeysDeleted += 1;
        } catch {
            summary.failures += 1;
            logger.error('key reconciliation: failed to reap orphan upstream key', {
                uid,
                hashSuffix: hashSuffix(key.hash),
            });
        }
    }
}

async function reapOrphanSecrets(
    deps: KeyReconciliationDeps,
    summary: KeyReconciliationSummary,
    cache: Map<string, ProvisioningMetadata | undefined>,
): Promise<void> {
    const secrets = await deps.secretStore.listUserKeySecrets();
    const nowMs = deps.nowMs();
    for (const secret of secrets) {
        try {
            const metadata = await lookupMetadata(secret.uid, cache, deps);
            if (isActiveHash(metadata, secret.keyHash)) {
                continue;
            }
            if (!isOlderThan(secret.createTimeMillis, nowMs, ORPHAN_MIN_AGE_MS)) {
                logger.warn('key reconciliation: orphan secret not old enough to delete', {
                    uid: secret.uid,
                    hashSuffix: hashSuffix(secret.keyHash),
                    reason: secret.createTimeMillis === undefined ? 'age-unknown' : 'too-young',
                });
                continue;
            }
            logger.info('key reconciliation: deleting orphan user-key secret', {
                uid: secret.uid,
                hashSuffix: hashSuffix(secret.keyHash),
                reason: 'orphan-secret',
            });
            await deps.secretStore.delete(secret.uid, secret.keyHash);
            summary.orphanSecretsDeleted += 1;
        } catch {
            summary.failures += 1;
            logger.error('key reconciliation: failed to reap orphan user-key secret', {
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
        orphanKeysDeleted: 0,
        orphanSecretsDeleted: 0,
        failures: 0,
    };

    const provisioned = await deps.listProvisioned(RECONCILIATION_BATCH_LIMIT);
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
        await reapOrphanKeys(deps, summary, cache);
    } catch {
        summary.failures += 1;
        logger.error('key reconciliation: orphan key sweep failed; secret sweep skipped');
        logger.info('key reconciliation: sweep complete', { ...summary });
        return summary;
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

function createFirestoreListProvisioned(
    db: admin.firestore.Firestore,
): KeyReconciliationDeps['listProvisioned'] {
    return async (limit) => {
        const snap = await db.collectionGroup('inferenceKey').limit(limit).get();
        const entries: ProvisionedUser[] = [];
        for (const doc of snap.docs) {
            const parts = doc.ref.path.split('/');
            // users/{uid}/inferenceKey/openrouter
            if (parts.length !== 4 || parts[0] !== 'users' || parts[2] !== 'inferenceKey') {
                continue;
            }
            const metadata = parseProvisioningMetadata(doc.data());
            if (!metadata) {
                continue;
            }
            entries.push({ uid: parts[1], metadata });
        }
        return entries;
    };
}

export function createProductionKeyReconciliationDeps(): KeyReconciliationDeps {
    const db = admin.firestore();
    const usageLedger = createFirestoreUsageLedgerRepository(db);
    return {
        management: createOpenRouterManagementClient({
            managementApiKey: openRouterManagementKey.value(),
        }),
        secretStore: createSecretManagerUserKeyStore({
            projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
        }),
        repo: createFirestoreKeyProvisioningRepository(db),
        listProvisioned: createFirestoreListProvisioned(db),
        getEntitlementDocs,
        getLedgerSummary: (uid, periodKey) => usageLedger.getSummary(uid, periodKey),
        nowMs: () => Date.now(),
        newClaimToken: () => randomUUID(),
    };
}

export const reconcileOpenRouterKeys = onSchedule(
    {
        schedule: 'every 24 hours',
        region: 'us-central1',
        serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    async () => {
        await runKeyReconciliation(createProductionKeyReconciliationDeps());
    },
);
