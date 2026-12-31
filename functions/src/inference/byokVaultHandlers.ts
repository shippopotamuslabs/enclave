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
 * ENC-1159: BYOK vault HTTP handlers (enroll/delete/restore) + wiring.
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

/** POST check + gate + labeled 500 on body failure, shared by all vault handlers. */
async function runByokVaultHandler(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
    logLabel: string,
    handler: (uid: string) => Promise<void>,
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
        await handler(uid);
    } catch {
        logger.error(logLabel, { uid });
        sendError(res, 500, 'internal', 'Internal error.');
    }
}

async function applySupersede(
    deps: ByokVaultDeps,
    uid: string,
    supersedesCredentialId: string | undefined,
    survivingId: string,
    provider: ByokVaultProviderId,
): Promise<void> {
    if (!supersedesCredentialId || supersedesCredentialId === survivingId) {
        return;
    }
    const existing = await deps.store.get(uid, supersedesCredentialId);
    if (!existing || existing.provider !== provider) {
        return;
    }
    await deps.store.delete(uid, supersedesCredentialId);
}

/**
 * POST {provider, label?, apiKey, supersedesCredentialId?} → enrolls
 * the (trimmed) key under a fresh DEK, or returns the existing record
 * for the same provider and key. Response is metadata only; the
 * plaintext key never appears in any response, log line, or stored
 * document.
 */
export async function handleByokCredentialEnroll(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    await runByokVaultHandler(
        req,
        res,
        deps,
        'byok vault: enrollment failed',
        async (uid) => {
            const body = parseRequestJson(req);
            const provider = body?.provider;
            const apiKey = body?.apiKey;
            const label = typeof body?.label === 'string' ? body.label : '';
            const trimmedApiKey = trimmedValidByokApiKey(apiKey);
            const supersedesRaw = body?.supersedesCredentialId;
            const hasSupersedes = supersedesRaw !== undefined && supersedesRaw !== null;
            if (
                typeof provider !== 'string' ||
                !isByokVaultProviderId(provider) ||
                trimmedApiKey === undefined ||
                label.length > MAX_LABEL_CHARS ||
                (hasSupersedes && !isValidCredentialId(supersedesRaw))
            ) {
                sendError(res, 400, 'invalid_request', 'Invalid BYOK credential enrollment request.');
                return;
            }
            const providerId = provider as ByokVaultProviderId;
            const supersedesCredentialId = hasSupersedes
                ? (supersedesRaw as string)
                : undefined;
            const existingRecords = await deps.store.listByProvider(uid, providerId);
            for (const candidate of existingRecords) {
                let opened: string;
                try {
                    opened = await openByokApiKey(deps.kms, candidate);
                } catch {
                    continue;
                }
                if (opened === trimmedApiKey) {
                    let surviving = candidate;
                    if (label !== candidate.label) {
                        surviving = { ...candidate, label };
                        await deps.store.put(uid, surviving);
                    }
                    await applySupersede(
                        deps,
                        uid,
                        supersedesCredentialId,
                        surviving.id,
                        providerId,
                    );
                    res.status(200).json(toByokVaultMetadata(surviving));
                    return;
                }
            }
            const sealed = await sealByokApiKey(deps.kms, trimmedApiKey);
            const record: ByokVaultCredentialRecord = {
                id: deps.newId(),
                provider: providerId,
                label,
                ...sealed,
                createdAtMs: deps.nowMs(),
            };
            await deps.store.put(uid, record);
            await applySupersede(
                deps,
                uid,
                supersedesCredentialId,
                record.id,
                providerId,
            );
            res.status(200).json(toByokVaultMetadata(record));
        },
    );
}

/**
 * POST {credentialId} deletes one credential by id; POST
 * {provider: 'cac', exceptCredentialId?} deletes every `cac` record
 * except the named one. 404 when nothing was deleted.
 */
export async function handleByokCredentialDelete(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    await runByokVaultHandler(
        req,
        res,
        deps,
        'byok vault: delete failed',
        async (uid) => {
            const body = parseRequestJson(req);
            const credentialId = body?.credentialId;
            const provider = body?.provider;
            const exceptCredentialId = body?.exceptCredentialId;
            if (credentialId !== undefined && credentialId !== null) {
                if (!isValidCredentialId(credentialId)) {
                    sendError(res, 400, 'invalid_request', 'Invalid BYOK credential delete request.');
                    return;
                }
                const deleted = await deps.store.delete(uid, credentialId);
                if (!deleted) {
                    sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                    return;
                }
                res.status(200).json({ deleted: true, id: credentialId });
                return;
            }
            if (provider === BYOK_CAC_BACKUP_PROVIDER_ID) {
                if (
                    exceptCredentialId !== undefined &&
                    exceptCredentialId !== null &&
                    !isValidCredentialId(exceptCredentialId)
                ) {
                    sendError(res, 400, 'invalid_request', 'Invalid BYOK credential delete request.');
                    return;
                }
                const deletedCount = await deps.store.deleteCacBackups(
                    uid,
                    typeof exceptCredentialId === 'string' ? exceptCredentialId : undefined,
                );
                if (deletedCount === 0) {
                    sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                    return;
                }
                res.status(200).json({
                    deleted: true,
                    provider: BYOK_CAC_BACKUP_PROVIDER_ID,
                    deletedCount,
                });
                return;
            }
            sendError(res, 400, 'invalid_request', 'Invalid BYOK credential delete request.');
        },
    );
}

/**
 * POST {} → the caller's newest CAC backup password. The only vault
 * read returning secret material; scoped to the `cac` kind, with the
 * provider re-checked before decryption.
 */
export async function handleByokCacCredentialRestore(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    await runByokVaultHandler(
        req,
        res,
        deps,
        'byok vault: cac restore failed',
        async (uid) => {
            const record = await deps.store.getNewestCacBackup(uid);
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
        },
    );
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

/** Fixed options, fresh default deps per request. */
function byokVaultFunction(
    handler: (
        req: HttpProxyRequestLike,
        res: HttpProxyResponseLike,
        deps: ByokVaultDeps,
    ) => Promise<void>,
) {
    return onRequest(VAULT_FUNCTION_OPTIONS, async (req, res) => {
        await handler(
            req as unknown as HttpProxyRequestLike,
            res as unknown as HttpProxyResponseLike,
            defaultByokVaultDeps(),
        );
    });
}

export const byokCredentialEnroll = byokVaultFunction(handleByokCredentialEnroll);

export const byokCredentialDelete = byokVaultFunction(handleByokCredentialDelete);

export const byokCacCredentialRestore = byokVaultFunction(handleByokCacCredentialRestore);
