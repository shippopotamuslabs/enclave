import * as admin from 'firebase-admin';
import { logger } from 'firebase-functions';
import * as functions from 'firebase-functions/v1';
import {
    ENTITLEMENT_REQUIRED_CODE,
    ENTITLEMENT_REQUIRED_MESSAGE,
    EntitlementDocs,
    isEntitledFromDocs,
} from '../entitlement/assertEntitled';
import {
    managementErrorStatus,
    OpenRouterManagementClient,
} from './openRouterKeysClient';
import { resolveAllowance, ResolvedAllowance } from './plans';
import { UserKeySecretStore } from './userKeyStore';

const HttpsError = functions.https.HttpsError;

/**
 * ENC-980: per-user OpenRouter API key provisioning.
 *
 * Entitled users get one OpenRouter key minted through the Management API
 * (limit = plan allowance, monthly reset). The raw key lives only in Secret
 * Manager (`openrouter-key-<uid>-<keyHash>`); Firestore users/{uid}/inferenceKey/openrouter
 * carries hash-only metadata behind a client-denied rule. Provisioning runs
 * as the least-privilege `enclave-key-provisioner` service account so only
 * that identity can read the management key secret and write user secrets.
 *
 * Fail closed everywhere: any management/secret/metadata failure surfaces a
 * generic HttpsError, never leaves partial 'active' state, never returns a
 * raw key, and never falls back to a shared key.
 */

export const CLAIM_TTL_MS = 120_000;
const PROVISIONING_FAILED_MESSAGE = 'Key provisioning failed. Please try again later.';
const ROTATION_FAILED_MESSAGE = 'Key rotation failed. Please try again later.';
const REVOCATION_FAILED_MESSAGE = 'Key revocation failed. Please try again later.';

function metadataDocPath(uid: string): string {
    return `users/${uid}/inferenceKey/openrouter`;
}

export type ProvisioningMetadata =
    | { status: 'provisioning'; claimToken: string; updatedAt: number }
    | { status: 'active'; keyHash: string; limitUsd: number; updatedAt: number }
    | { status: 'revoked'; updatedAt: number };

export type ClaimOutcome = 'claimed' | 'active' | 'contended';

export interface ProvisionedUser {
    uid: string;
    metadata: ProvisioningMetadata;
}

/** Minted upstream key names are `enclave-<uid>` (see mintAndStore). */
export function enclaveKeyName(uid: string): string {
    return `enclave-${uid}`;
}

export function parseEnclaveKeyName(name: string | undefined): string | undefined {
    if (!name || !name.startsWith('enclave-')) {
        return undefined;
    }
    const uid = name.slice('enclave-'.length);
    if (uid.length === 0 || uid.includes('/') || /\s/.test(uid)) {
        return undefined;
    }
    return uid;
}

export interface KeyProvisioningRepository {
    get(uid: string): Promise<ProvisioningMetadata | undefined>;
    claim(uid: string, claimToken: string, nowMs: number): Promise<ClaimOutcome>;
    finalize(
        uid: string,
        claimToken: string,
        fields: { keyHash: string; limitUsd: number; nowMs: number },
    ): Promise<boolean>;
    updateHash(
        uid: string,
        expectedOldHash: string,
        newHash: string,
        limitUsd: number,
        nowMs: number,
    ): Promise<boolean>;
    markRevoked(uid: string, nowMs: number): Promise<void>;
    listProvisioned(): Promise<ProvisionedUser[]>;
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

    async updateHash(
        uid: string,
        expectedOldHash: string,
        newHash: string,
        limitUsd: number,
        nowMs: number,
    ): Promise<boolean> {
        const existing = this.docs.get(uid);
        if (!existing || existing.status !== 'active' || existing.keyHash !== expectedOldHash) {
            return false;
        }
        this.docs.set(uid, { status: 'active', keyHash: newHash, limitUsd, updatedAt: nowMs });
        return true;
    }

    async markRevoked(uid: string, nowMs: number): Promise<void> {
        this.docs.set(uid, { status: 'revoked', updatedAt: nowMs });
    }

    async listProvisioned(): Promise<ProvisionedUser[]> {
        return [...this.docs.entries()].map(([uid, metadata]) => ({
            uid,
            metadata: { ...metadata },
        }));
    }
}

export function parseProvisioningMetadata(
    data: Record<string, unknown> | undefined,
): ProvisioningMetadata | undefined {
    if (!data) {
        return undefined;
    }
    const updatedAt =
        typeof data.updatedAt === 'number' && Number.isFinite(data.updatedAt)
            ? data.updatedAt
            : undefined;
    if (updatedAt === undefined) {
        return undefined;
    }
    if (data.status === 'provisioning') {
        return typeof data.claimToken === 'string' && data.claimToken.length > 0
            ? { status: 'provisioning', claimToken: data.claimToken, updatedAt }
            : undefined;
    }
    if (data.status === 'active') {
        return typeof data.keyHash === 'string' &&
            data.keyHash.length > 0 &&
            typeof data.limitUsd === 'number' &&
            Number.isFinite(data.limitUsd)
            ? { status: 'active', keyHash: data.keyHash, limitUsd: data.limitUsd, updatedAt }
            : undefined;
    }
    if (data.status === 'revoked') {
        return { status: 'revoked', updatedAt };
    }
    return undefined;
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
                if (!snapshot.exists || (metadata && isClaimable(metadata, nowMs))) {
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
        async updateHash(uid, expectedOldHash, newHash, limitUsd, nowMs) {
            const ref = refFor(uid);
            let updated = false;
            await db.runTransaction(async (tx) => {
                const snapshot = await tx.get(ref);
                const metadata = snapshot.exists
                    ? parseProvisioningMetadata(snapshot.data())
                    : undefined;
                if (!metadata || metadata.status !== 'active' || metadata.keyHash !== expectedOldHash) {
                    return;
                }
                tx.set(
                    ref,
                    {
                        status: 'active',
                        keyHash: newHash,
                        limitUsd,
                        claimToken: admin.firestore.FieldValue.delete(),
                        updatedAt: nowMs,
                    },
                    { merge: true },
                );
                updated = true;
            });
            return updated;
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
        async listProvisioned() {
            const PAGE_SIZE = 200;
            const MAX_PAGES = 100;
            const entries: ProvisionedUser[] = [];
            let lastDoc: admin.firestore.QueryDocumentSnapshot | undefined;
            for (let page = 0; page < MAX_PAGES; page += 1) {
                let query = db.collectionGroup('inferenceKey').limit(PAGE_SIZE);
                if (lastDoc) {
                    query = query.startAfter(lastDoc);
                }
                const snap = await query.get();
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
                if (snap.docs.length < PAGE_SIZE) {
                    return entries;
                }
                lastDoc = snap.docs[snap.docs.length - 1];
            }
            logger.warn('key provisioning: provisioned-user listing truncated at page cap', {
                maxPages: MAX_PAGES,
            });
            return entries;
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
        throw new HttpsError('permission-denied', ENTITLEMENT_REQUIRED_MESSAGE, {
            code: ENTITLEMENT_REQUIRED_CODE,
        });
    }
    const resolved = resolveAllowance(docs, nowMs);
    if (!resolved) {
        throw new HttpsError('failed-precondition', 'No inference allowance for this account.');
    }
    return resolved;
}

async function cleanupMintedKey(
    uid: string,
    hash: string,
    deps: Pick<KeyProvisioningDeps, 'management' | 'secretStore'>,
): Promise<void> {
    try {
        await deps.management.deleteKey(hash);
    } catch {
        logger.warn('key provisioning: minted key cleanup failed', { uid });
    }
    try {
        await deps.secretStore.delete(uid, hash);
    } catch {
        logger.warn('key provisioning: minted secret cleanup failed', { uid });
    }
}

async function mintAndStore(
    uid: string,
    limitUsd: number,
    deps: Pick<KeyProvisioningDeps, 'management' | 'secretStore'>,
): Promise<{ rawKey: string; hash: string }> {
    const minted = await deps.management.createKey({
        name: enclaveKeyName(uid),
        limitUsd,
    });
    try {
        await deps.secretStore.put(uid, minted.hash, minted.rawKey);
    } catch (error) {
        await cleanupMintedKey(uid, minted.hash, deps);
        throw error;
    }
    return minted;
}

export async function handleEnsureInferenceKey(
    uid: string,
    deps: KeyProvisioningDeps,
): Promise<{ status: 'provisioned' | 'already-provisioned'; limitUsd: number }> {
    const resolved = await resolveEntitledAllowance(uid, deps);

    const existing = await deps.repo.get(uid);
    if (existing?.status === 'active') {
        return { status: 'already-provisioned', limitUsd: existing.limitUsd };
    }

    const claimToken = deps.newClaimToken();
    const claim = await deps.repo.claim(uid, claimToken, deps.nowMs());
    if (claim === 'active') {
        const reread = await deps.repo.get(uid);
        if (reread?.status === 'active') {
            return { status: 'already-provisioned', limitUsd: reread.limitUsd };
        }
        throw new HttpsError('aborted', 'Key provisioning already in progress. Please try again shortly.');
    }
    if (claim === 'contended') {
        throw new HttpsError('aborted', 'Key provisioning already in progress. Please try again shortly.');
    }

    let minted: { rawKey: string; hash: string };
    try {
        minted = await mintAndStore(uid, resolved.allowanceUsd, deps);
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
        await cleanupMintedKey(uid, minted.hash, deps);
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
    if (metadata?.status !== 'active') {
        throw new HttpsError('failed-precondition', 'No active inference key to rotate.');
    }
    const oldHash = metadata.keyHash;

    let minted: { rawKey: string; hash: string };
    try {
        minted = await mintAndStore(uid, resolved.allowanceUsd, deps);
    } catch {
        throw new HttpsError('internal', ROTATION_FAILED_MESSAGE);
    }

    let updated: boolean;
    try {
        updated = await deps.repo.updateHash(
            uid,
            oldHash,
            minted.hash,
            resolved.allowanceUsd,
            deps.nowMs(),
        );
    } catch {
        await cleanupMintedKey(uid, minted.hash, deps);
        throw new HttpsError('internal', ROTATION_FAILED_MESSAGE);
    }
    if (!updated) {
        await cleanupMintedKey(uid, minted.hash, deps);
        throw new HttpsError('aborted', 'Key rotation already in progress. Please try again shortly.');
    }

    try {
        await deps.management.deleteKey(oldHash);
    } catch {
        logger.warn('key rotation: old key delete failed; replacement is active', { uid });
    }
    try {
        // A stranded old secret is unreferenced; the ENC-1016 sweep recovers it.
        await deps.secretStore.delete(uid, oldHash);
    } catch {
        logger.warn('key rotation: old secret delete failed; replacement is active', { uid });
    }
    logger.info('key rotation: inference key rotated', { uid });
    return { status: 'rotated' };
}

export async function handleRevokeInferenceKey(
    uid: string,
    deps: Pick<KeyProvisioningDeps, 'management' | 'secretStore' | 'repo' | 'nowMs'>,
): Promise<{ status: 'revoked' | 'not-provisioned' }> {
    const metadata = await deps.repo.get(uid);
    if (metadata?.status !== 'active') {
        return { status: 'not-provisioned' };
    }
    const hash = metadata.keyHash;

    try {
        await deps.management.updateKey(hash, { disabled: true });
    } catch (error) {
        if (managementErrorStatus(error) !== 404) {
            throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
        }
        logger.warn('key revocation: upstream key not found on disable; continuing', { uid });
    }
    // Delete failures propagate as internal errors (metadata stays 'active',
    // so the caller/reconciler can retry): reporting 'revoked' while the
    // upstream key or the raw-key secret still exists would record a cleanup
    // that did not happen. The key is already disabled at this point, so a
    // retry starts from a safe state.
    try {
        await deps.management.deleteKey(hash);
    } catch {
        throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
    }
    try {
        await deps.secretStore.delete(uid, hash);
    } catch {
        throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
    }
    try {
        await deps.repo.markRevoked(uid, deps.nowMs());
    } catch {
        throw new HttpsError('internal', REVOCATION_FAILED_MESSAGE);
    }
    logger.info('key revocation: inference key revoked', { uid });
    return { status: 'revoked' };
}
