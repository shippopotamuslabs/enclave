import { createCipheriv, createDecipheriv, randomBytes, randomUUID } from 'node:crypto';
import * as admin from 'firebase-admin';
import { KeyManagementServiceClient } from '@google-cloud/kms';
import { logger } from 'firebase-functions';
import { defineString } from 'firebase-functions/params';
import { onRequest } from 'firebase-functions/v2/https';
import { assertUserEntitled } from '../entitlement/assertEntitled';
import {
    CallableRateLimiter,
    enforceCallableRateLimit,
    INFERENCE_PROXY_RATE_LIMIT,
} from '../security/callableGuard';
import {
    HttpProxyRequestLike,
    HttpProxyResponseLike,
    rawBodyFromRequest,
    runHttpProxyGate,
    sendError,
    verifyIdTokenRevocationChecked,
} from '../security/httpProxyGuard';
import { BYOK_PROVIDER_MATRIX, ByokProviderId } from './byokProviderMatrix';
import { LEDGER_API_SERVICE_ACCOUNT } from './usageLedgerApi';

/**
 * ENC-1159: BYOK-through-proxy credential vault.
 *
 * A signed-in, entitled user enrolls their own provider API key. The key
 * never rests in plaintext server-side: a fresh random data-encryption key
 * (DEK) AES-256-GCM-encrypts it, and Cloud KMS wraps the DEK. Only
 * {wrappedDek, nonce, ciphertext, provider, label, createdAt} is stored,
 * under `users/{uid}/byokCredentials/{id}` — tenant isolation is the path,
 * so one user can never name another user's credential document. Responses
 * carry metadata only (id/provider/label/createdAt); key material never
 * leaves the function except as the upstream Authorization header inside
 * `byokProxy`, and is never logged.
 *
 * KMS keyring/key names are function params (no secret values in code):
 * Sean creates the keyring + key in GCP; the defaults below name them.
 * The functions run as the ledger service account (same identity as the
 * other Provided endpoints), which needs
 * roles/cloudkms.cryptoKeyEncrypterDecrypter on the key (granted in GCP
 * by the owner alongside the key).
 *
 * This module deliberately has NO usage-meter dependency: BYOK spend hits
 * the user's own provider quota, not the Provided allowance pool. Proxy
 * execution lives in byokProxy.ts and is likewise charge-free.
 */

export const byokKmsKeyring = defineString('BYOK_KMS_KEYRING', { default: 'enclave-byok' });
export const byokKmsKey = defineString('BYOK_KMS_KEY', { default: 'byok-credential-key' });

export const BYOK_VAULT_COLLECTION = 'byokCredentials';

export const BYOK_VAULT_ERROR_CODES = [
    'unauthenticated',
    'entitlement_required',
    'rate_limited',
    'invalid_request',
    'credential_not_found',
    'method_not_allowed',
    'internal',
] as const;
export type ByokVaultErrorCode = (typeof BYOK_VAULT_ERROR_CODES)[number];

const MAX_API_KEY_CHARS = 1024;
const MAX_LABEL_CHARS = 80;
const DEK_BYTES = 32;
const GCM_NONCE_BYTES = 12;
const GCM_TAG_BYTES = 16;

/** A stored vault credential: ciphertext envelopes only, never plaintext. */
export interface ByokVaultCredentialRecord {
    id: string;
    provider: ByokProviderId;
    label: string;
    wrappedDekB64: string;
    nonceB64: string;
    ciphertextB64: string;
    createdAtMs: number;
}

/** Metadata-only view safe to return to the device. */
export interface ByokVaultCredentialMetadata {
    id: string;
    provider: ByokProviderId;
    label: string;
    createdAtMs: number;
}

export function toByokVaultMetadata(
    record: ByokVaultCredentialRecord,
): ByokVaultCredentialMetadata {
    return {
        id: record.id,
        provider: record.provider,
        label: record.label,
        createdAtMs: record.createdAtMs,
    };
}

/** Per-user credential document store, keyed by tenant path. */
export interface ByokVaultStore {
    put(uid: string, record: ByokVaultCredentialRecord): Promise<void>;
    get(uid: string, id: string): Promise<ByokVaultCredentialRecord | undefined>;
    delete(uid: string, id: string): Promise<boolean>;
    list(uid: string): Promise<ByokVaultCredentialRecord[]>;
}

export class InMemoryByokVaultStore implements ByokVaultStore {
    private readonly byTenant = new Map<string, Map<string, ByokVaultCredentialRecord>>();

    private tenant(uid: string): Map<string, ByokVaultCredentialRecord> {
        let found = this.byTenant.get(uid);
        if (!found) {
            found = new Map();
            this.byTenant.set(uid, found);
        }
        return found;
    }

    async put(uid: string, record: ByokVaultCredentialRecord): Promise<void> {
        this.tenant(uid).set(record.id, { ...record });
    }

    async get(uid: string, id: string): Promise<ByokVaultCredentialRecord | undefined> {
        const found = this.byTenant.get(uid)?.get(id);
        return found ? { ...found } : undefined;
    }

    async delete(uid: string, id: string): Promise<boolean> {
        return this.byTenant.get(uid)?.delete(id) ?? false;
    }

    async list(uid: string): Promise<ByokVaultCredentialRecord[]> {
        return [...(this.byTenant.get(uid)?.values() ?? [])].map((record) => ({ ...record }));
    }
}

export function createFirestoreByokVaultStore(
    firestore: admin.firestore.Firestore,
): ByokVaultStore {
    const credentialDoc = (uid: string, id: string) =>
        firestore.collection('users').doc(uid).collection(BYOK_VAULT_COLLECTION).doc(id);

    const toRecord = (id: string, data: admin.firestore.DocumentData): ByokVaultCredentialRecord => ({
        id,
        provider: data.provider as ByokProviderId,
        label: typeof data.label === 'string' ? data.label : '',
        wrappedDekB64: String(data.wrappedDekB64 ?? ''),
        nonceB64: String(data.nonceB64 ?? ''),
        ciphertextB64: String(data.ciphertextB64 ?? ''),
        createdAtMs: typeof data.createdAtMs === 'number' ? data.createdAtMs : 0,
    });

    return {
        async put(uid, record) {
            await credentialDoc(uid, record.id).set({
                provider: record.provider,
                label: record.label,
                wrappedDekB64: record.wrappedDekB64,
                nonceB64: record.nonceB64,
                ciphertextB64: record.ciphertextB64,
                createdAtMs: record.createdAtMs,
            });
        },
        async get(uid, id) {
            const snap = await credentialDoc(uid, id).get();
            return snap.exists ? toRecord(id, snap.data() ?? {}) : undefined;
        },
        async delete(uid, id) {
            const ref = credentialDoc(uid, id);
            const snap = await ref.get();
            if (!snap.exists) {
                return false;
            }
            await ref.delete();
            return true;
        },
        async list(uid) {
            const snap = await firestore
                .collection('users')
                .doc(uid)
                .collection(BYOK_VAULT_COLLECTION)
                .get();
            return snap.docs.map((doc) => toRecord(doc.id, doc.data() ?? {}));
        },
    };
}

/**
 * KMS envelope boundary: wraps/unwraps data-encryption keys. Production
 * wraps with Cloud KMS; tests inject a fake with a real AES-GCM roundtrip
 * under a test master key, so the envelope path is exercised honestly.
 */
export interface KmsEnvelopeClient {
    wrapDek(dek: Buffer): Promise<Buffer>;
    unwrapDek(wrappedDek: Buffer): Promise<Buffer>;
}

export function createGcpKmsEnvelopeClient(deps: {
    projectId: string;
    keyring: string;
    key: string;
    client?: KeyManagementServiceClient;
}): KmsEnvelopeClient {
    const client = deps.client ?? new KeyManagementServiceClient();
    const cryptoKeyName =
        `projects/${deps.projectId}/locations/us-central1/` +
        `keyRings/${deps.keyring}/cryptoKeys/${deps.key}`;
    return {
        async wrapDek(dek) {
            const [response] = await client.encrypt({
                name: cryptoKeyName,
                plaintext: dek,
            });
            if (!response.ciphertext) {
                throw new Error('BYOK vault: KMS encrypt returned no ciphertext.');
            }
            return Buffer.from(response.ciphertext);
        },
        async unwrapDek(wrappedDek) {
            const [response] = await client.decrypt({
                name: cryptoKeyName,
                ciphertext: wrappedDek,
            });
            if (!response.plaintext) {
                throw new Error('BYOK vault: KMS decrypt returned no plaintext.');
            }
            return Buffer.from(response.plaintext);
        },
    };
}

/** Test fake: AES-256-GCM wrap under a caller-held master key. */
export function createFakeKmsEnvelopeClient(masterKey: Buffer): KmsEnvelopeClient {
    if (masterKey.length !== 32) {
        throw new Error('BYOK vault fake KMS: master key must be 32 bytes.');
    }
    const wrap = (plaintext: Buffer): Buffer => {
        const nonce = randomBytes(GCM_NONCE_BYTES);
        const cipher = createCipheriv('aes-256-gcm', masterKey, nonce);
        const ciphertext = Buffer.concat([cipher.update(plaintext), cipher.final()]);
        return Buffer.concat([nonce, cipher.getAuthTag(), ciphertext]);
    };
    const unwrap = (wrapped: Buffer): Buffer => {
        const nonce = wrapped.subarray(0, GCM_NONCE_BYTES);
        const tag = wrapped.subarray(GCM_NONCE_BYTES, GCM_NONCE_BYTES + GCM_TAG_BYTES);
        const ciphertext = wrapped.subarray(GCM_NONCE_BYTES + GCM_TAG_BYTES);
        const decipher = createDecipheriv('aes-256-gcm', masterKey, nonce);
        decipher.setAuthTag(tag);
        return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
    };
    return {
        async wrapDek(dek) {
            return wrap(dek);
        },
        async unwrapDek(wrappedDek) {
            return unwrap(wrappedDek);
        },
    };
}

/** AES-256-GCM-encrypts the provider key under a fresh DEK, then KMS-wraps it. */
export async function sealByokApiKey(
    kms: KmsEnvelopeClient,
    apiKey: string,
): Promise<{ wrappedDekB64: string; nonceB64: string; ciphertextB64: string }> {
    const dek = randomBytes(DEK_BYTES);
    const nonce = randomBytes(GCM_NONCE_BYTES);
    const cipher = createCipheriv('aes-256-gcm', dek, nonce);
    const ciphertext = Buffer.concat([
        cipher.update(apiKey, 'utf8'),
        cipher.final(),
        cipher.getAuthTag(),
    ]);
    const wrappedDek = await kms.wrapDek(dek);
    dek.fill(0);
    return {
        wrappedDekB64: wrappedDek.toString('base64'),
        nonceB64: nonce.toString('base64'),
        ciphertextB64: ciphertext.toString('base64'),
    };
}

/** Inverse of {@link sealByokApiKey}; the plaintext exists only in-process. */
export async function openByokApiKey(
    kms: KmsEnvelopeClient,
    record: Pick<ByokVaultCredentialRecord, 'wrappedDekB64' | 'nonceB64' | 'ciphertextB64'>,
): Promise<string> {
    const dek = await kms.unwrapDek(Buffer.from(record.wrappedDekB64, 'base64'));
    try {
        const sealed = Buffer.from(record.ciphertextB64, 'base64');
        const ciphertext = sealed.subarray(0, sealed.length - GCM_TAG_BYTES);
        const tag = sealed.subarray(sealed.length - GCM_TAG_BYTES);
        const decipher = createDecipheriv(
            'aes-256-gcm',
            dek,
            Buffer.from(record.nonceB64, 'base64'),
        );
        decipher.setAuthTag(tag);
        return Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString('utf8');
    } finally {
        dek.fill(0);
    }
}

export interface ByokVaultDeps {
    verifyIdToken: (idToken: string) => Promise<{ uid: string }>;
    assertEntitled: (uid: string) => Promise<void>;
    rateLimiter: CallableRateLimiter;
    store: ByokVaultStore;
    kms: KmsEnvelopeClient;
    nowMs: () => number;
    newId: () => string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRequestJson(
    req: HttpProxyRequestLike,
): Record<string, unknown> | undefined {
    const raw = rawBodyFromRequest(req);
    if (raw.byteLength === 0) {
        return undefined;
    }
    try {
        const parsed: unknown = JSON.parse(raw.toString('utf8'));
        return isRecord(parsed) ? parsed : undefined;
    } catch {
        return undefined;
    }
}

async function runVaultGate(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<string | undefined> {
    const gate = await runHttpProxyGate({
        authorization: req.headers.authorization,
        verifyIdToken: deps.verifyIdToken,
        assertEntitled: deps.assertEntitled,
        rateLimiter: {
            assertAndRecord: (gateUid, nowMs) =>
                deps.rateLimiter.assertAndRecord(gateUid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        nowMs: deps.nowMs,
    });
    if (gate.ok) {
        return gate.uid;
    }
    if (gate.code === 'unauthenticated') {
        sendError(res, 401, 'unauthenticated', 'User must be logged in to use the BYOK vault.');
    } else if (gate.code === 'permission-denied') {
        sendError(res, 403, 'entitlement_required', 'Enclave subscription required.');
    } else {
        sendError(res, 429, 'rate_limited', 'BYOK vault rate limit exceeded. Please try again later.');
    }
    return undefined;
}

/**
 * POST {provider, label?, apiKey} → enrolls the key under a fresh DEK.
 * Response is metadata only; the plaintext key never appears in any
 * response, log line, or stored document.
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
    const uid = await runVaultGate(req, res, deps);
    if (uid === undefined) {
        return;
    }
    const body = parseRequestJson(req);
    const provider = body?.provider;
    const apiKey = body?.apiKey;
    const label = typeof body?.label === 'string' ? body.label : '';
    if (
        typeof provider !== 'string' ||
        !Object.prototype.hasOwnProperty.call(BYOK_PROVIDER_MATRIX, provider) ||
        typeof apiKey !== 'string' ||
        apiKey.trim().length === 0 ||
        apiKey.length > MAX_API_KEY_CHARS ||
        label.length > MAX_LABEL_CHARS
    ) {
        sendError(res, 400, 'invalid_request', 'Invalid BYOK credential enrollment request.');
        return;
    }
    try {
        const sealed = await sealByokApiKey(deps.kms, apiKey);
        const record: ByokVaultCredentialRecord = {
            id: deps.newId(),
            provider: provider as ByokProviderId,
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

/** GET/POST → caller's credential metadata only. */
export async function handleByokCredentialList(
    req: HttpProxyRequestLike,
    res: HttpProxyResponseLike,
    deps: ByokVaultDeps,
): Promise<void> {
    if (req.method !== 'GET' && req.method !== 'POST') {
        sendError(res, 405, 'method_not_allowed', 'Method not allowed.');
        return;
    }
    const uid = await runVaultGate(req, res, deps);
    if (uid === undefined) {
        return;
    }
    try {
        const records = await deps.store.list(uid);
        res.status(200).json({
            credentials: records
                .map(toByokVaultMetadata)
                .sort((a, b) => a.createdAtMs - b.createdAtMs),
        });
    } catch {
        logger.error('byok vault: list failed', { uid });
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
    const uid = await runVaultGate(req, res, deps);
    if (uid === undefined) {
        return;
    }
    const credentialId = parseRequestJson(req)?.credentialId;
    if (typeof credentialId !== 'string' || credentialId.length === 0) {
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

let defaultStore: ByokVaultStore | undefined;
let defaultKms: KmsEnvelopeClient | undefined;

function getDefaultStore(): ByokVaultStore {
    defaultStore ??= createFirestoreByokVaultStore(admin.firestore());
    return defaultStore;
}

function getDefaultKms(): KmsEnvelopeClient {
    const projectId = process.env.GCLOUD_PROJECT;
    if (!projectId) {
        throw new Error('GCLOUD_PROJECT is not set: cannot address the BYOK KMS key.');
    }
    defaultKms ??= createGcpKmsEnvelopeClient({
        projectId,
        keyring: byokKmsKeyring.value(),
        key: byokKmsKey.value(),
    });
    return defaultKms;
}

function defaultByokVaultDeps(): ByokVaultDeps {
    return {
        verifyIdToken: verifyIdTokenRevocationChecked,
        assertEntitled: assertUserEntitled,
        rateLimiter: {
            assertAndRecord: (uid, policy, nowMs) =>
                enforceCallableRateLimit(uid, policy, nowMs),
        },
        store: getDefaultStore(),
        kms: getDefaultKms(),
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

export const byokCredentialList = onRequest(
    VAULT_FUNCTION_OPTIONS,
    async (req, res) => {
        await handleByokCredentialList(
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
