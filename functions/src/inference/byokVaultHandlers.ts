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
import {
    CustomBaseUrlHostnameResolver,
    OpenAiApiMode,
    parseClearableStringField,
    parseOpenAiApiModeField,
    resolveAndValidateCustomBaseUrl,
    supportsCustomBaseUrl,
    supportsOpenAiApiMode,
} from './customBaseUrl';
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
    /** DNS resolver for custom-base-URL egress checks (ENC-1499); tests inject fakes. */
    customBaseUrlResolver?: CustomBaseUrlHostnameResolver;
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
 * POST {provider, label?, apiKey, supersedesCredentialId?, baseUrl?,
 * openaiApiMode?} → enrolls the (trimmed) key under a fresh DEK, or
 * returns the existing record for the same provider, key, custom base
 * URL, and API mode (ENC-1499: differing custom fields are a different
 * credential, never a dedupe collision). A set `baseUrl` must pass the
 * SSRF-safe egress check and is stored only normalized; a set mode is
 * stored as given. Clearing values (`null`/blank) mean unset here.
 * Response is metadata only; the plaintext key never appears in any
 * response, log line, or stored document.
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
            const baseUrlField = parseClearableStringField(body?.baseUrl);
            const modeField = parseOpenAiApiModeField(body?.openaiApiMode);
            if (
                typeof provider !== 'string' ||
                !isByokVaultProviderId(provider) ||
                trimmedApiKey === undefined ||
                label.length > MAX_LABEL_CHARS ||
                (hasSupersedes && !isValidCredentialId(supersedesRaw)) ||
                baseUrlField.kind === 'invalid' ||
                modeField.kind === 'invalid' ||
                (baseUrlField.kind === 'set' && !supportsCustomBaseUrl(provider)) ||
                (modeField.kind === 'set' && !supportsOpenAiApiMode(provider))
            ) {
                sendError(res, 400, 'invalid_request', 'Invalid BYOK credential enrollment request.');
                return;
            }
            const providerId = provider as ByokVaultProviderId;
            let normalizedBaseUrl: string | undefined;
            if (baseUrlField.kind === 'set') {
                const validated = await resolveAndValidateCustomBaseUrl(
                    baseUrlField.value,
                    deps.customBaseUrlResolver,
                );
                if (!validated.ok) {
                    sendError(res, 400, 'invalid_request', 'Invalid BYOK credential enrollment request.');
                    return;
                }
                normalizedBaseUrl = validated.normalized;
            }
            const openaiApiMode: OpenAiApiMode | undefined =
                modeField.kind === 'set' ? modeField.value : undefined;
            const supersedesCredentialId = hasSupersedes
                ? (supersedesRaw as string)
                : undefined;
            const existingRecords = await deps.store.listByProvider(uid, providerId);
            for (const candidate of existingRecords) {
                if (
                    candidate.baseUrl !== normalizedBaseUrl ||
                    candidate.openaiApiMode !== openaiApiMode
                ) {
                    continue;
                }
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
                ...(normalizedBaseUrl !== undefined ? { baseUrl: normalizedBaseUrl } : {}),
                ...(openaiApiMode !== undefined ? { openaiApiMode } : {}),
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
 * POST {credentialId, label?, baseUrl?, openaiApiMode?} → metadata-only
 * update of one vaulted credential (ENC-1499); never returns secret
 * material. Absent fields keep their stored values. `baseUrl: null` or
 * `''` clears the custom URL back to the provider's canonical one;
 * `openaiApiMode: null` or `''` clears the stored mode back to unset
 * (the routing default). Setting a base URL is openai/anthropic-only
 * and must pass the SSRF-safe egress check; setting a mode is
 * openai-only. Clearing is allowed on any provider (a no-op there).
 * Label follows enroll validation: a string up to 80 chars, `null`
 * clears to empty. Validation order: field shapes, then credential
 * existence (404), then provider restrictions and DNS (400). A body
 * with no fields is an idempotent no-change update.
 */
export async function handleByokCredentialUpdate(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    await runByokVaultHandler(
        req,
        res,
        deps,
        'byok vault: update failed',
        async (uid) => {
            const body = parseRequestJson(req);
            const credentialId = body?.credentialId;
            const labelRaw = body?.label;
            const labelInvalid =
                labelRaw !== undefined &&
                labelRaw !== null &&
                (typeof labelRaw !== 'string' || labelRaw.length > MAX_LABEL_CHARS);
            const baseUrlField = parseClearableStringField(body?.baseUrl);
            const modeField = parseOpenAiApiModeField(body?.openaiApiMode);
            if (
                !body ||
                !isValidCredentialId(credentialId) ||
                labelInvalid ||
                baseUrlField.kind === 'invalid' ||
                modeField.kind === 'invalid'
            ) {
                sendError(res, 400, 'invalid_request', 'Invalid BYOK credential update request.');
                return;
            }
            const record = await deps.store.get(uid, credentialId);
            if (!record) {
                sendError(res, 404, 'credential_not_found', 'BYOK credential not found.');
                return;
            }
            if (
                (baseUrlField.kind === 'set' && !supportsCustomBaseUrl(record.provider)) ||
                (modeField.kind === 'set' && !supportsOpenAiApiMode(record.provider))
            ) {
                sendError(res, 400, 'invalid_request', 'Invalid BYOK credential update request.');
                return;
            }
            const updated: ByokVaultCredentialRecord = { ...record };
            if (labelRaw !== undefined) {
                updated.label = typeof labelRaw === 'string' ? labelRaw : '';
            }
            if (baseUrlField.kind === 'cleared') {
                delete updated.baseUrl;
            } else if (baseUrlField.kind === 'set') {
                const validated = await resolveAndValidateCustomBaseUrl(
                    baseUrlField.value,
                    deps.customBaseUrlResolver,
                );
                if (!validated.ok) {
                    sendError(res, 400, 'invalid_request', 'Invalid BYOK credential update request.');
                    return;
                }
                updated.baseUrl = validated.normalized;
            }
            if (modeField.kind === 'cleared') {
                delete updated.openaiApiMode;
            } else if (modeField.kind === 'set') {
                updated.openaiApiMode = modeField.value;
            }
            await deps.store.put(uid, updated);
            res.status(200).json(toByokVaultMetadata(updated));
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

export const byokCredentialUpdate = byokVaultFunction(handleByokCredentialUpdate);

export const byokCredentialDelete = byokVaultFunction(handleByokCredentialDelete);

export const byokCacCredentialRestore = byokVaultFunction(handleByokCacCredentialRestore);
