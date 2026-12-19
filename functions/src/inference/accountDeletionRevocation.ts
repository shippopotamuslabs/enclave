import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { OAuth2Client } from 'google-auth-library';
import { ACCOUNT_DELETION_SERVICE_ACCOUNT } from '../coreFunctionsRuntime';
import {
    handleRevokeInferenceKey,
    KeyProvisioningDeps,
    parseEnclaveKeyName,
} from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
    PROVISIONER_SERVICE_ACCOUNT,
} from './keyProvisioningRuntime';
import {
    isValidRevocationUid,
    RevocationTombstoneStore,
} from './revocationTombstones';

/**
 * ENC-1036 slice 9: private revocation endpoint on the key provisioner.
 *
 * deleteUserAccount's SA (enclave-account-deletion) holds no OpenRouter
 * management secret and no Secret Manager access, so it cannot revoke
 * inline. It writes a revocation tombstone, then POSTs {uid} here with a
 * Google OIDC ID token minted for this endpoint's URL. The function is
 * not public: its invoker is pinned to the account-deletion SA, and the
 * handler additionally verifies the caller token's email is exactly that
 * SA (defense in depth if invoker config drifts). Revocation reuses the
 * provisioner-internal handleRevokeInferenceKey; when the users/{uid}
 * metadata doc is already gone (endpoint call failed during deletion and
 * the reconciler drains later) the uid's upstream keys (named
 * enclave-<uid>) and per-user secrets are swept directly.
 */

export class InferenceKeyProvisioningInFlightError extends Error {
    constructor(uid: string) {
        super(`Inference key provisioning is in flight for account ${uid}.`);
        this.name = 'InferenceKeyProvisioningInFlightError';
    }
}

type RevocationDeps = Pick<KeyProvisioningDeps, 'management' | 'secretStore' | 'repo' | 'nowMs'>;

export async function revokeInferenceKeyForDeletion(
    uid: string,
    deps: RevocationDeps,
): Promise<'revoked' | 'not-provisioned'> {
    const metadata = await deps.repo.get(uid);
    if (metadata?.status === 'provisioning') {
        throw new InferenceKeyProvisioningInFlightError(uid);
    }
    if (metadata?.status === 'active') {
        return (await handleRevokeInferenceKey(uid, deps)).status;
    }
    for (const key of await deps.management.listKeys()) {
        if (parseEnclaveKeyName(key.name) === uid) {
            await deps.management.deleteKey(key.hash);
        }
    }
    for (const secret of await deps.secretStore.listUserKeySecrets()) {
        if (secret.uid === uid) {
            await deps.secretStore.delete(secret.uid, secret.keyHash);
        }
    }
    return 'not-provisioned';
}

/** Drains tombstones for the reconciler; failures keep their tombstone. */
export async function drainRevocationTombstones(
    tombstones: RevocationTombstoneStore,
    deps: RevocationDeps,
): Promise<{ drained: number; failures: number }> {
    let drained = 0;
    let failures = 0;
    for (const uid of await tombstones.list()) {
        try {
            await revokeInferenceKeyForDeletion(uid, deps);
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
    if (req.method !== 'POST') {
        return { status: 405, body: { error: 'method-not-allowed' } };
    }
    const match = /^Bearer (.+)$/.exec(req.authorization ?? '');
    if (!match) {
        return { status: 401, body: { error: 'unauthenticated' } };
    }
    let email: string | undefined;
    try {
        email = (await deps.verifyCallerIdToken(match[1], req.audience)).email;
    } catch {
        return { status: 401, body: { error: 'unauthenticated' } };
    }
    if (email !== ACCOUNT_DELETION_SERVICE_ACCOUNT) {
        return { status: 403, body: { error: 'forbidden' } };
    }
    const uid = (req.body as { uid?: unknown } | undefined)?.uid;
    if (!isValidRevocationUid(uid)) {
        return { status: 400, body: { error: 'invalid-uid' } };
    }
    try {
        const status = await revokeInferenceKeyForDeletion(uid, deps.provisioning);
        return { status: 200, body: { status } };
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

const oauth2Client = new OAuth2Client();

async function verifyGoogleIdToken(
    idToken: string,
    audience: string,
): Promise<{ email?: string }> {
    const ticket = await oauth2Client.verifyIdToken({ idToken, audience });
    return { email: ticket.getPayload()?.email };
}

export const revokeKeyForAccountDeletion = onRequest(
    revokeKeyForAccountDeletionOptions,
    async (req, res) => {
        const response = await handleRevokeKeyForAccountDeletion(
            {
                method: req.method,
                authorization: req.headers.authorization,
                body: req.body,
                audience: `${req.protocol}://${req.get('host')}`,
            },
            {
                verifyCallerIdToken: verifyGoogleIdToken,
                provisioning: createDefaultKeyProvisioningDeps(),
            },
        );
        res.status(response.status).json(response.body);
    },
);
