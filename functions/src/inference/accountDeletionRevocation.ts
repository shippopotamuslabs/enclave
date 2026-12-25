import { logger } from 'firebase-functions';
import { defineString } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { GoogleAuth, OAuth2Client } from 'google-auth-library';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import { parseBearerToken } from '../security/httpProxyGuard';
import {
    CLAIM_TTL_MS,
    handleRevokeInferenceKey,
    KeyProvisioningDeps,
    parseEnclaveKeyName,
} from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
    PROVISIONER_SERVICE_ACCOUNT,
} from './keyProvisioningRuntime';
import { managementErrorStatus } from './openRouterKeysClient';
import { isValidRevocationUid, RevocationTombstoneStore } from './revocationTombstones';

/**
 * ENC-1036 slice 9 (staged): private revocation endpoint on the provisioner.
 * This endpoint + drain have landed; wiring deleteUserAccount to write the
 * tombstone and POST here as enclave-account-deletion is follow-up Part B,
 * so the eventual-revocation guarantee applies only once that is wired.
 * Until then only the pinned invoker can reach it; the handler also verifies
 * the caller token's email is exactly that SA. Revocation reuses the
 * provisioner-internal handleRevokeInferenceKey; when users/{uid} metadata
 * is gone the uid's upstream keys (enclave-<uid>) and secrets are swept.
 */
export const accountDeletionRevocationUrl = defineString('ACCOUNT_DELETION_REVOCATION_URL');

export class InferenceKeyProvisioningInFlightError extends Error {
    constructor(uid: string) {
        super(`Inference key provisioning is in flight for account ${uid}.`);
        this.name = 'InferenceKeyProvisioningInFlightError';
    }
}

type RevocationDeps = Pick<KeyProvisioningDeps, 'management' | 'secretStore' | 'repo' | 'nowMs'>;
type SweepSnapshot = {
    keys: Awaited<ReturnType<RevocationDeps['management']['listKeys']>>;
    secrets: Awaited<ReturnType<RevocationDeps['secretStore']['listUserKeySecrets']>>;
};

/** Abort a sweep if provisioning became active/fresh mid-sweep (F4 race guard). */
async function assertNotProvisioned(uid: string, deps: RevocationDeps, hash: string): Promise<void> {
    const m = await deps.repo.get(uid);
    if (m?.status === 'active' && m.keyHash === hash) throw new InferenceKeyProvisioningInFlightError(uid);
    if (m?.status === 'provisioning' && deps.nowMs() - m.updatedAt <= CLAIM_TTL_MS) {
        throw new InferenceKeyProvisioningInFlightError(uid);
    }
}

async function sweepUid(uid: string, deps: RevocationDeps, snap: SweepSnapshot): Promise<void> {
    for (const key of snap.keys.filter((k) => parseEnclaveKeyName(k.name) === uid)) {
        await assertNotProvisioned(uid, deps, key.hash);
        try {
            await deps.management.updateKey(key.hash, { disabled: true });
        } catch (error) {
            if (managementErrorStatus(error) !== 404) throw error;
        }
        await deps.management.deleteKey(key.hash);
    }
    for (const secret of snap.secrets.filter((s) => s.uid === uid)) {
        await assertNotProvisioned(uid, deps, secret.keyHash);
        await deps.secretStore.delete(secret.uid, secret.keyHash);
    }
}

export async function revokeInferenceKeyForDeletion(
    uid: string,
    deps: RevocationDeps,
    snap?: SweepSnapshot,
): Promise<'revoked' | 'not-provisioned'> {
    const metadata = await deps.repo.get(uid);
    if (metadata?.status === 'provisioning' && deps.nowMs() - metadata.updatedAt <= CLAIM_TTL_MS) {
        throw new InferenceKeyProvisioningInFlightError(uid);
    }
    if (metadata?.status === 'active') return (await handleRevokeInferenceKey(uid, deps)).status;
    await sweepUid(uid, deps, snap ?? {
        keys: await deps.management.listKeys(),
        secrets: await deps.secretStore.listUserKeySecrets(),
    });
    return 'not-provisioned';
}

/** Drains tombstones for the reconciler; failures keep their tombstone. Lists once (F6). */
export async function drainRevocationTombstones(
    tombstones: RevocationTombstoneStore,
    deps: RevocationDeps,
): Promise<{ drained: number; failures: number }> {
    const uids = await tombstones.list();
    let snap: SweepSnapshot;
    try {
        snap = { keys: await deps.management.listKeys(), secrets: await deps.secretStore.listUserKeySecrets() };
    } catch (error) {
        logger.error('revocation tombstone drain: listing failed; tombstones kept', {
            error: error instanceof Error ? error.message : String(error),
        });
        return { drained: 0, failures: uids.length };
    }
    let drained = 0;
    let failures = 0;
    for (const uid of uids) {
        try {
            await revokeInferenceKeyForDeletion(uid, deps, snap);
            await tombstones.delete(uid);
            drained += 1;
        } catch (error) {
            failures += 1;
            logger.error('revocation tombstone drain failed; tombstone kept', {
                uid,
                error: error instanceof Error ? error.message : String(error),
            });
        }
    }
    return { drained, failures };
}

export interface RevokeKeyForAccountDeletionDeps {
    verifyCallerIdToken(idToken: string, audience: string): Promise<{ email?: string }>;
    provisioning: RevocationDeps;
}
export interface RevokeKeyRequestLike {
    method?: string;
    authorization?: string;
    body?: unknown;
    audience: string;
}
export interface RevokeKeyResponse {
    status: number;
    body: Record<string, unknown>;
}

export async function handleRevokeKeyForAccountDeletion(
    req: RevokeKeyRequestLike,
    deps: RevokeKeyForAccountDeletionDeps,
): Promise<RevokeKeyResponse> {
    if (req.method !== 'POST') return { status: 405, body: { error: 'method-not-allowed' } };
    const token = parseBearerToken(req.authorization);
    if (!token || !req.audience) return { status: 401, body: { error: 'unauthenticated' } }; // fail closed: no pinned audience (F2)
    let email: string | undefined;
    try {
        email = (await deps.verifyCallerIdToken(token, req.audience)).email;
    } catch {
        return { status: 401, body: { error: 'unauthenticated' } };
    }
    if (email !== ACCOUNT_DELETION_SERVICE_ACCOUNT) return { status: 403, body: { error: 'forbidden' } };
    const uid = (req.body as { uid?: unknown } | undefined)?.uid;
    if (!isValidRevocationUid(uid)) return { status: 400, body: { error: 'invalid-uid' } };
    try {
        return { status: 200, body: { status: await revokeInferenceKeyForDeletion(uid, deps.provisioning) } };
    } catch (error) {
        if (error instanceof InferenceKeyProvisioningInFlightError) {
            return { status: 409, body: { error: 'provisioning-in-flight' } };
        }
        logger.error('account-deletion revocation endpoint: revoke failed', {
            uid,
            error: error instanceof Error ? error.message : String(error),
        });
        return { status: 500, body: { error: 'revocation-failed' } };
    }
}

export const revokeKeyForAccountDeletionOptions = {
    region: 'us-central1',
    serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
    secrets: [openRouterManagementKey],
    invoker: ACCOUNT_DELETION_SERVICE_ACCOUNT,
};

export function verifiedEmailFromPayload(
    payload: { email?: string; email_verified?: boolean } | undefined,
): { email?: string } {
    if (payload?.email_verified !== true) {
        throw new Error('Google ID token email is not verified.');
    }
    return { email: payload.email };
}

const oauth2Client = new OAuth2Client();
async function verifyGoogleIdToken(idToken: string, audience: string): Promise<{ email?: string }> {
    const ticket = await oauth2Client.verifyIdToken({ idToken, audience });
    return verifiedEmailFromPayload(ticket.getPayload());
}

/** Non-200 from this endpoint (409 = provisioning in flight); the caller's tombstone stays for the reconciler drain. */
export class RevocationEndpointError extends Error {
    constructor(readonly status: number) {
        super(`Account-deletion revocation endpoint returned ${status}.`);
        this.name = 'RevocationEndpointError';
    }
}

export interface RevocationRequestDeps {
    url: string;
    fetchIdToken(audience: string): Promise<string>;
    fetchFn: typeof fetch;
}

export function bearerTokenFromHeaders(headers: { Authorization?: string; authorization?: string }): string {
    const token = parseBearerToken(headers.Authorization ?? headers.authorization);
    if (!token) throw new Error('GoogleAuth ID token client returned no bearer token.');
    return token;
}

const googleAuth = new GoogleAuth();
async function fetchGoogleIdToken(audience: string): Promise<string> {
    const client = await googleAuth.getIdTokenClient(audience);
    const headers = await client.getRequestHeaders();
    return bearerTokenFromHeaders(headers);
}

/** POST {uid} with an ID token whose audience is exactly `deps.url`; 10s deadline so a hang stays catchable. */
export async function requestRevocationForAccountDeletion(uid: string, deps: RevocationRequestDeps): Promise<'revoked' | 'not-provisioned'> {
    const token = await deps.fetchIdToken(deps.url);
    const res = await deps.fetchFn(deps.url, { method: 'POST', headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }, body: JSON.stringify({ uid }), signal: AbortSignal.timeout(10_000) });
    if (!res.ok) throw new RevocationEndpointError(res.status);
    const body = (await res.json()) as { status?: unknown } | null;
    if (body?.status === 'revoked' || body?.status === 'not-provisioned') {
        return body.status;
    }
    throw new RevocationEndpointError(res.status);
}

/** Production client deps for a revocation URL, mirroring createDefaultKeyProvisioningDeps. */
export function createRevocationRequestDeps(url: string): RevocationRequestDeps { return { url, fetchIdToken: fetchGoogleIdToken, fetchFn: fetch }; }

export const revokeKeyForAccountDeletion = onRequest(revokeKeyForAccountDeletionOptions, async (req, res) => {
    const response = await handleRevokeKeyForAccountDeletion(
        { method: req.method, authorization: req.headers.authorization, body: req.body, audience: accountDeletionRevocationUrl.value() },
        { verifyCallerIdToken: verifyGoogleIdToken, provisioning: createDefaultKeyProvisioningDeps() },
    );
    res.status(response.status).json(response.body);
});
