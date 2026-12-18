import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import { defineSecret } from 'firebase-functions/params';
import { HttpsError, onCall } from 'firebase-functions/v2/https';
import { randomUUID } from 'node:crypto';
import {
    EntitlementDocs,
    entitlementDocPath,
    isEntitledFromDocs,
    OVERRIDE_ENTITLEMENT_DOC_ID,
    STRIPE_ENTITLEMENT_DOC_ID,
} from '../entitlement/assertEntitled';
import {
    createFirestoreCallableRateLimiter,
    KEY_PROVISIONING_RATE_LIMIT,
} from '../security/callableGuard';
import { createOpenRouterManagementClient, OpenRouterManagementClient } from './openRouterKeysClient';
import { resolveAllowance, ResolvedAllowance } from './plans';
import { createSecretManagerUserKeyStore, UserKeySecretStore } from './userKeyStore';

/**
 * ENC-980: per-user OpenRouter API key provisioning.
 *
 * Entitled users get one OpenRouter key minted through the Management API
 * (limit = plan allowance, monthly reset). The raw key lives only in Secret
 * Manager (`openrouter-key-<uid>`); Firestore users/{uid}/inferenceKey/openrouter
 * carries hash-only metadata behind a client-denied rule. Provisioning runs
 * as the least-privilege `enclave-key-provisioner` service account so only
 * that identity can read the management key secret and write user secrets.
 *
 * Fail closed everywhere: any management/secret/metadata failure surfaces a
 * generic HttpsError, never leaves partial 'active' state, never returns a
 * raw key, and never falls back to a shared key.
 */

export const PROVISIONER_SERVICE_ACCOUNT =
    'enclave-key-provisioner@enclave-497101.iam.gserviceaccount.com';
export const INFERENCE_PROXY_SERVICE_ACCOUNT =
    'enclave-inference-proxy@enclave-497101.iam.gserviceaccount.com';

const CLAIM_TTL_MS = 120_000;
const PROVISIONING_FAILED_MESSAGE = 'Key provisioning failed. Please try again later.';
const ROTATION_FAILED_MESSAGE = 'Key rotation failed. Please try again later.';
const REVOCATION_FAILED_MESSAGE = 'Key revocation failed. Please try again later.';

function metadataDocPath(uid: string): string {
    return `users/${uid}/inferenceKey/openrouter`;
}

export interface ProvisioningMetadata {
    keyHash?: string;
    status: 'provisioning' | 'active' | 'revoked';
    claimToken?: string;
    limitUsd?: number;
    updatedAt: number;
}

export type ClaimOutcome = 'claimed' | 'active' | 'contended';

export interface KeyProvisioningRepository {
    get(uid: string): Promise<ProvisioningMetadata | undefined>;
    claim(uid: string, claimToken: string, nowMs: number): Promise<ClaimOutcome>;
    finalize(
        uid: string,
        claimToken: string,
        fields: { keyHash: string; limitUsd: number; nowMs: number },
    ): Promise<boolean>;
    updateHash(uid: string, keyHash: string, limitUsd: number, nowMs: number): Promise<void>;
    markRevoked(uid: string, nowMs: number): Promise<void>;
}

function isClaimable(metadata: ProvisioningMetadata | undefined, nowMs: number): boolean {
    if (!metadata) {
        return true;
    }
    if (metadata.status === 'revoked') {
        return true;
    }
    return metadata.status === 'provisioning' && nowMs - metadata.updatedAt > CLAIM_TTL_MS;
}

export class InMemoryKeyProvisioningRepository implements KeyProvisioningRepository {
    private readonly docs = new Map<string, ProvisioningMetadata>();

    async get(uid: string): Promise<ProvisioningMetadata | undefined> {
        const doc = this.docs.get(uid);
        return doc ? { ...doc } : undefined;
    }

    async claim(uid: string, claimToken: string, nowMs: number): Promise<ClaimOutcome> {
        const existing = this.docs.get(uid);
        if (existing?.status === 'active') {
            return 'active';
        }
        if (!isClaimable(existing, nowMs)) {
            return 'contended';
        }
        this.docs.set(uid, { status: 'provisioning', claimToken, updatedAt: nowMs });
        return 'claimed';
    }

    async finalize(
        uid: string,
        claimToken: string,
        fields: { keyHash: string; limitUsd: number; nowMs: number },
    ): Promise<boolean> {
        const existing = this.docs.get(uid);
        if (!existing || existing.status !== 'provisioning' || existing.claimToken !== claimToken) {
            return false;
        }
        this.docs.set(uid, {
            status: 'active',
            keyHash: fields.keyHash,
            limitUsd: fields.limitUsd,
            updatedAt: fields.nowMs,
        });
        return true;
    }

    async updateHash(uid: string, keyHash: string, limitUsd: number, nowMs: number): Promise<void> {
        const existing = this.docs.get(uid) ?? { status: 'provisioning' as const, updatedAt: nowMs };
        this.docs.set(uid, { ...existing, keyHash, limitUsd, updatedAt: nowMs });
    }

    async markRevoked(uid: string, nowMs: number): Promise<void> {
        this.docs.set(uid, { status: 'revoked', updatedAt: nowMs });
    }
}

function parseProvisioningMetadata(
    data: Record<string, unknown> | undefined,
): ProvisioningMetadata | undefined {
    if (!data) {
        return undefined;
    }
    const status = data.status;
    if (status !== 'provisioning' && status !== 'active' && status !== 'revoked') {
        return undefined;
    }
    return {
        ...(typeof data.keyHash === 'string' && data.keyHash.length > 0
            ? { keyHash: data.keyHash }
            : {}),
        status,
        ...(typeof data.claimToken === 'string' && data.claimToken.length > 0
            ? { claimToken: data.claimToken }
            : {}),
        ...(typeof data.limitUsd === 'number' && Number.isFinite(data.limitUsd)
            ? { limitUsd: data.limitUsd }
            : {}),
        updatedAt: typeof data.updatedAt === 'number' && Number.isFinite(data.updatedAt) ? data.updatedAt : 0,
    };
}

export function createFirestoreKeyProvisioningRepository(
    db: admin.firestore.Firestore = admin.firestore(),
): KeyProvisioningRepository {
    const refFor = (uid: string) => db.doc(metadataDocPath(uid));

    return {
        async get(uid) {
            const snapshot = await refFor(uid).get();
            return snapshot.exists ? parseProvisioningMetadata(snapshot.data()) : undefined;
        },
        async claim(uid, claimToken, nowMs) {
            const ref = refFor(uid);
            let outcome: ClaimOutcome = 'contended';
            await db.runTransaction(async (tx) => {
                const snapshot = await tx.get(ref);
                const metadata = snapshot.exists
                    ? parseProvisioningMetadata(snapshot.data())
                    : undefined;
                if (metadata?.status === 'active') {
                    outcome = 'active';
                    return;
                }
                if (!snapshot.exists || isClaimable(metadata, nowMs)) {
                    tx.set(ref, { status: 'provisioning', claimToken, updatedAt: nowMs });
                    outcome = 'claimed';
                    return;
                }
                outcome = 'contended';
            });
            return outcome;
        },
        async finalize(uid, claimToken, fields) {
            const ref = refFor(uid);
            let finalized = false;
            await db.runTransaction(async (tx) => {
                const snapshot = await tx.get(ref);
                const metadata = snapshot.exists
                    ? parseProvisioningMetadata(snapshot.data())
                    : undefined;
                if (!metadata || metadata.status !== 'provisioning' || metadata.claimToken !== claimToken) {
                    return;
                }
                tx.set(
                    ref,
                    {
                        status: 'active',
                        keyHash: fields.keyHash,
                        limitUsd: fields.limitUsd,
                        claimToken: admin.firestore.FieldValue.delete(),
                        updatedAt: fields.nowMs,
                    },
                    { merge: true },
                );
                finalized = true;
            });
            return finalized;
        },
        async updateHash(uid, keyHash, limitUsd, nowMs) {
            await refFor(uid).set({ keyHash, limitUsd, updatedAt: nowMs }, { merge: true });
        },
        async markRevoked(uid, nowMs) {
            await refFor(uid).set(
                {
                    status: 'revoked',
                    keyHash: admin.firestore.FieldValue.delete(),
                    claimToken: admin.firestore.FieldValue.delete(),
                    updatedAt: nowMs,
                },
                { merge: true },
            );
        },
    };
}

export interface KeyProvisioningDeps {
    management: OpenRouterManagementClient;
    secretStore: UserKeySecretStore;
    repo: KeyProvisioningRepository;
    getEntitlementDocs(uid: string): Promise<EntitlementDocs>;
    nowMs(): number;
    newClaimToken(): string;
}

async function resolveEntitledAllowance(
    uid: string,
    deps: KeyProvisioningDeps,
): Promise<ResolvedAllowance> {
    const nowMs = deps.nowMs();
    const docs = await deps.getEntitlementDocs(uid);
    if (!isEntitledFromDocs(docs, nowMs)) {
        throw new HttpsError('permission-denied', 'Enclave subscription required.');
    }
    const resolved = resolveAllowance(docs, nowMs);
    if (!resolved) {
        throw new HttpsError('failed-precondition', 'No inference allowance for this account.');
    }
    return resolved;
}

function activeLimit(metadata: ProvisioningMetadata | undefined): number | undefined {
    if (!metadata || metadata.status !== 'active' || !metadata.keyHash) {
        return undefined;
    }
    return typeof metadata.limitUsd === 'number' && Number.isFinite(metadata.limitUsd)
        ? metadata.limitUsd
        : undefined;
}

export async function handleEnsureInferenceKey(
    uid: string,
    deps: KeyProvisioningDeps,
): Promise<{ status: 'provisioned' | 'already-provisioned'; limitUsd: number }> {
    const resolved = await resolveEntitledAllowance(uid, deps);

    const existingLimit = activeLimit(await deps.repo.get(uid));
    if (existingLimit !== undefined) {
        return { status: 'already-provisioned', limitUsd: existingLimit };
    }

    const claimToken = deps.newClaimToken();
    const claim = await deps.repo.claim(uid, claimToken, deps.nowMs());
    if (claim === 'active') {
        const rereadLimit = activeLimit(await deps.repo.get(uid));
        if (rereadLimit !== undefined) {
            return { status: 'already-provisioned', limitUsd: rereadLimit };
        }
        throw new HttpsError('aborted', 'Key provisioning already in progress. Please try again shortly.');
    }
    if (claim === 'contended') {
        throw new HttpsError('aborted', 'Key provisioning already in progress. Please try again shortly.');
    }

    let minted: { rawKey: string; hash: string };
    try {
        minted = await deps.management.createKey({
            name: `enclave-${uid}`,
            limitUsd: resolved.allowanceUsd,
        });
        await deps.secretStore.put(uid, minted.rawKey);
    } catch {
        throw new HttpsError('internal', PROVISIONING_FAILED_MESSAGE);
    }

    let finalized = false;
    try {
        finalized = await deps.repo.finalize(uid, claimToken, {
            keyHash: minted.hash,
            limitUsd: resolved.allowanceUsd,
            nowMs: deps.nowMs(),
        });
    } catch {
        finalized = false;
    }
    if (!finalized) {
        try {
            await deps.management.deleteKey(minted.hash);
        } catch {
            logger.warn('key provisioning: finalize failed and minted key cleanup failed', { uid });
        }
        throw new HttpsError('internal', PROVISIONING_FAILED_MESSAGE);
    }

    logger.info('key provisioning: inference key provisioned', { uid });
    return { status: 'provisioned', limitUsd: resolved.allowanceUsd };
}

export async function handleRotateInferenceKey(
    uid: string,
    deps: KeyProvisioningDeps,
): Promise<{ status: 'rotated' }> {
    const resolved = await resolveEntitledAllowance(uid, deps);

    const metadata = await deps.repo.get(uid);
    const oldHash = metadata?.status === 'active' ? metadata.keyHash : undefined;
    if (!oldHash) {
        throw new HttpsError('failed-precondition', 'No active inference key to rotate.');
    }

    let minted: { rawKey: string; hash: string };
    try {
        minted = await deps.management.createKey({
            name: `enclave-${uid}`,
            limitUsd: resolved.allowanceUsd,
        });
        await deps.secretStore.put(uid, minted.rawKey);
        await deps.repo.updateHash(uid, minted.hash, resolved.allowanceUsd, deps.nowMs());
    } catch {
        throw new HttpsError('internal', ROTATION_FAILED_MESSAGE);
    }

    try {
        await deps.management.deleteKey(oldHash);
    } catch {
        logger.warn('key rotation: old key delete failed; replacement is active', { uid });
    }
    logger.info('key rotation: inference key rotated', { uid });
    return { status: 'rotated' };
}

export async function handleRevokeInferenceKey(
    uid: string,
    deps: KeyProvisioningDeps,
): Promise<{ status: 'revoked' | 'not-provisioned' }> {
    const metadata = await deps.repo.get(uid);
    const hash = metadata?.status === 'active' ? metadata.keyHash : undefined;
    if (!hash) {
        return { status: 'not-provisioned' };
    }

    try {
        await deps.management.updateKey(hash, { disabled: true });
    } catch {
        throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
    }
    try {
        await deps.management.deleteKey(hash);
    } catch {
        logger.warn('key revocation: upstream delete failed after disable', { uid });
    }
    try {
        await deps.secretStore.delete(uid);
    } catch {
        logger.warn('key revocation: secret delete failed', { uid });
    }
    try {
        await deps.repo.markRevoked(uid, deps.nowMs());
    } catch {
        throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
    }
    logger.info('key revocation: inference key revoked', { uid });
    return { status: 'revoked' };
}

const openRouterManagementKey = defineSecret('OPENROUTER_MANAGEMENT_API_KEY');

function defaultKeyProvisioningDeps(): KeyProvisioningDeps {
    const db = admin.firestore();
    return {
        management: createOpenRouterManagementClient({
            managementApiKey: openRouterManagementKey.value(),
        }),
        secretStore: createSecretManagerUserKeyStore({
            projectId: process.env.GCLOUD_PROJECT ?? '',
        }),
        repo: createFirestoreKeyProvisioningRepository(db),
        getEntitlementDocs: async (uid) => {
            const [stripe, override] = await Promise.all([
                db.doc(entitlementDocPath(uid, STRIPE_ENTITLEMENT_DOC_ID)).get(),
                db.doc(entitlementDocPath(uid, OVERRIDE_ENTITLEMENT_DOC_ID)).get(),
            ]);
            return {
                stripe: stripe.data() as EntitlementDocs['stripe'],
                override: override.data() as EntitlementDocs['override'],
            };
        },
        nowMs: () => Date.now(),
        newClaimToken: () => randomUUID(),
    };
}

async function runGuardedKeyOperation<T>(
    req: { auth?: { uid: string } },
    operation: (uid: string, deps: KeyProvisioningDeps) => Promise<T>,
): Promise<T> {
    const uid = req.auth?.uid;
    if (!uid) {
        throw new HttpsError('unauthenticated', 'User must be logged in to manage inference keys.');
    }
    const deps = defaultKeyProvisioningDeps();
    await createFirestoreCallableRateLimiter(admin.firestore()).assertAndRecord(
        uid,
        KEY_PROVISIONING_RATE_LIMIT,
        deps.nowMs(),
    );
    return operation(uid, deps);
}

export const ensureInferenceKey = onCall(
    {
        region: 'us-central1',
        serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    (req) => runGuardedKeyOperation(req, (uid, deps) => handleEnsureInferenceKey(uid, deps)),
);

export const rotateInferenceKey = onCall(
    {
        region: 'us-central1',
        serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    (req) => runGuardedKeyOperation(req, (uid, deps) => handleRotateInferenceKey(uid, deps)),
);

export const revokeInferenceKey = onCall(
    {
        region: 'us-central1',
        serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
        secrets: [openRouterManagementKey],
    },
    (req) => runGuardedKeyOperation(req, (uid, deps) => handleRevokeInferenceKey(uid, deps)),
);
