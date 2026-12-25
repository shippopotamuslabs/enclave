import { randomUUID } from 'node:crypto';
import { logger } from 'firebase-functions';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { KmsEnvelopeClient, openByokApiKey, sealByokApiKey } from './byokKms';
import {
    BYOK_CAC_BACKUP_PROVIDER_ID,
    ByokVaultProviderId,
    isByokVaultProviderId,
} from './byokProviderMatrix';
import {
    getDefaultByokKms,
    getDefaultByokStore,
    parseRequestJson,
    runByokGate,
    trimmedValidByokApiKey,
} from './byokShared';
import {
    ByokVaultCredentialRecord,
    ByokVaultStore,
    toByokVaultMetadata,
} from './byokVaultStore';
import { isValidCredentialId } from './credentialId';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';

/**
 * ENC-1159: BYOK vault HTTP handlers (enroll/delete) + function wiring.
 * See byokVaultStore.ts / byokKms.ts for storage and envelope encryption.
 */

const MAX_LABEL_CHARS = 80;

export interface ByokVaultDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    store: ByokVaultStore;
    kms: KmsEnvelopeClient;
    nowMs: () => number;
    newId: () => string;
}

const VAULT_GATE_MESSAGES = {
    unauthenticated: 'User must be logged in to use the BYOK vault.',
    rateLimited: 'BYOK vault rate limit exceeded. Please try again later.',
};

/**
 * POST {provider, label?, apiKey} → enrolls the (trimmed) key under a
 * fresh DEK. Response is metadata only; the plaintext key never appears
 * in any response, log line, or stored document.
 */
export async function handleByokCredentialEnroll(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runByokGate(req, res, deps, VAULT_GATE_MESSAGES);
    if (uid === undefined) {
        return;
    }
    const body = parseRequestJson(req);
    const provider = body?.provider;
    const apiKey = body?.apiKey;
    const label = typeof body?.label === 'string' ? body.label : '';
    const trimmedApiKey = trimmedValidByokApiKey(apiKey);
    if (
        typeof provider !== 'string' ||
        !isByokVaultProviderId(provider) ||
        trimmedApiKey === undefined ||
        label.length > MAX_LABEL_CHARS
    ) {
        sendError(res, 400, 'invalid_request', 'Invalid BYOK credential enrollment request.');
        return;
    }
    try {
        const sealed = await sealByokApiKey(deps.kms, trimmedApiKey);
        const record: ByokVaultCredentialRecord = {
            id: deps.newId(),
            provider: provider as ByokVaultProviderId,
            label,
            ...sealed,
            createdAtMs: deps.nowMs(),
        };
        await deps.store.put(uid, record);
        res.status(200).json(toByokVaultMetadata(record));
    } catch {
        logger.error('byok vault: enrollment failed', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/** POST {credentialId} → deletes the caller's own credential; 404 when absent. */
export async function handleByokCredentialDelete(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runByokGate(req, res, deps, VAULT_GATE_MESSAGES);
    if (uid === undefined) {
        return;
    }
    const credentialId = parseRequestJson(req)?.credentialId;
    if (!isValidCredentialId(credentialId)) {
        sendError(res, 400, 'invalid_request', 'Invalid BYOK credential delete request.');
        return;
    }
    try {
        const deleted = await deps.store.delete(uid, credentialId);
        if (!deleted) {
            sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
            return;
        }
        res.status(200).json({ deleted: true, id: credentialId });
    } catch {
        logger.error('byok vault: delete failed', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

/**
 * POST {} → the caller's newest CAC backup password (ENC-1100).
 *
 * This is the one vault read that returns secret material, and it is
 * fenced to the CAC backup kind: the lookup is by provider, the
 * record's provider is re-checked after decryption, and any other
 * kind (chat/search/media) can never be read back through this
 * endpoint. The client calls it once on a fresh install to restore
 * the device-local CAC copy; it is never a per-session fetch. The
 * password is never logged.
 */
export async function handleByokCacCredentialRestore(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    if (req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runByokGate(req, res, deps, VAULT_GATE_MESSAGES);
    if (uid === undefined) {
        return;
    }
    try {
        const record = await deps.store.getByProvider(uid, BYOK_CAC_BACKUP_PROVIDER_ID);
        if (!record || record.provider !== BYOK_CAC_BACKUP_PROVIDER_ID) {
            sendError(res, 404, 'credential_not_found', 'CAC backup credential not found.');
            return;
        }
        const password = await openByokApiKey(deps.kms, record);
        res.status(200).json({
            id: record.id,
            provider: record.provider,
            createdAtMs: record.createdAtMs,
            password,
        });
    } catch {
        logger.error('byok vault: cac restore failed', { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

function defaultByokVaultDeps(): ByokVaultDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        store: getDefaultByokStore(),
        kms: getDefaultByokKms(),
        nowMs: () => Date.now(),
        newId: () => randomUUID(),
    };
}

const VAULT_FUNCTION_OPTIONS = {
    region: 'us-central1',
    invoker: 'public' as const,
    timeoutSeconds: 60,
    // Same dedicated identity as the other Provided endpoints: reads
    // entitlement docs + the vault store (roles/datastore.user),
    // verifies revocation-checked ID tokens (roles/firebaseauth.viewer),
    // and will hold roles/cloudkms.cryptoKeyEncrypterDecrypter on the
    // BYOK KMS key (granted in GCP when Sean creates the key).
    serviceAccount: LEDGER_API_SERVICE_ACCOUNT,
};

export const byokCredentialEnroll = onRequest(
    VAULT_FUNCTION_OPTIONS,
    async (req, res) => {
        await handleByokCredentialEnroll(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokVaultDeps(),
        );
    },
);

export const byokCredentialDelete = onRequest(
    VAULT_FUNCTION_OPTIONS,
    async (req, res) => {
        await handleByokCredentialDelete(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokVaultDeps(),
        );
    },
);

export const byokCacCredentialRestore = onRequest(
    VAULT_FUNCTION_OPTIONS,
    async (req, res) => {
        await handleByokCacCredentialRestore(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokVaultDeps(),
        );
    },
);
