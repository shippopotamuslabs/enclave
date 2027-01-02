import * as admin from 'firebase-admin';
import { validateCustomBaseUrl } from './customBaseUrl';
import {
    BYOK_CAC_BACKUP_PROVIDER_ID,
    ByokVaultProviderId,
    isOpenAiApiMode,
    OpenAiApiMode,
} from './byokProviderMatrix';
import { isValidCredentialId } from './credentialId';

/** BYOK vault credential store (ENC-1159): record types + Firestore impl. */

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

/**
 * A stored vault credential: ciphertext envelopes only, never plaintext.
 * `baseUrl` (ENC-1499) is the normalized custom upstream origin, absent
 * meaning the provider's canonical base URL. `openaiApiMode` is stored
 * only when explicitly set; absent means `DEFAULT_OPENAI_API_MODE`.
 */
export interface ByokVaultCredentialRecord {
    id: string;
    provider: ByokVaultProviderId;
    label: string;
    baseUrl?: string;
    openaiApiMode?: OpenAiApiMode;
    wrappedDekB64: string;
    nonceB64: string;
    ciphertextB64: string;
    createdAtMs: number;
}

/**
 * Metadata-only view safe to return to the device. Mirrors the stored
 * custom fields exactly: `baseUrl`/`openaiApiMode` appear only when set
 * on the record. An absent mode means the routing default
 * (`DEFAULT_OPENAI_API_MODE`); the record never gains a stored default.
 */
export interface ByokVaultCredentialMetadata {
    id: string;
    provider: ByokVaultProviderId;
    label: string;
    baseUrl?: string;
    openaiApiMode?: OpenAiApiMode;
    createdAtMs: number;
}

export function toByokVaultMetadata(
    record: ByokVaultCredentialRecord,
): ByokVaultCredentialMetadata {
    return {
        id: record.id,
        provider: record.provider,
        label: record.label,
        ...(record.baseUrl !== undefined ? { baseUrl: record.baseUrl } : {}),
        ...(record.openaiApiMode !== undefined
            ? { openaiApiMode: record.openaiApiMode }
            : {}),
        createdAtMs: record.createdAtMs,
    };
}

/** Per-user credential document store, keyed by tenant path. */
export interface ByokVaultStore {
    put(uid: string, record: ByokVaultCredentialRecord): Promise<void>;
    get(uid: string, id: string): Promise<ByokVaultCredentialRecord | undefined>;
    listByProvider(
        uid: string,
        provider: ByokVaultProviderId,
    ): Promise<ByokVaultCredentialRecord[]>;
    /**
     * Newest `cac` record by `createdAtMs`; ties at the maximum may
     * return any such record. Deleted records are absent, never
     * selected. Undefined when the user has no `cac` record.
     */
    getNewestCacBackup(uid: string): Promise<ByokVaultCredentialRecord | undefined>;
    delete(uid: string, id: string): Promise<boolean>;
    /**
     * Deletes every `cac` record except `exceptCredentialId` when
     * given; other kinds untouched. Returns the deletion count.
     */
    deleteCacBackups(
        uid: string,
        exceptCredentialId?: string,
    ): Promise<number>;
}

export function createFirestoreByokVaultStore(
    firestore: admin.firestore.Firestore,
): ByokVaultStore {
    // credentialDoc is the only `.doc(id)` site; id-taking methods
    // validate with isValidCredentialId first, so `.doc()` never
    // receives an invalid id from any caller.
    const credentialCollection = (uid: string) =>
        firestore.collection('users').doc(uid).collection(BYOK_VAULT_COLLECTION);
    const credentialDoc = (uid: string, id: string) => credentialCollection(uid).doc(id);

    const toRecord = (id: string, data: admin.firestore.DocumentData): ByokVaultCredentialRecord => ({
        id,
        provider: data.provider as ByokVaultProviderId,
        label: typeof data.label === 'string' ? data.label : '',
        // Legacy documents predate ENC-1499, and a malformed stored value
        // must read as unset (canonical upstream), never flow downstream:
        // only a structurally valid custom base URL survives the read.
        ...(typeof data.baseUrl === 'string' && validateCustomBaseUrl(data.baseUrl).ok
            ? { baseUrl: data.baseUrl }
            : {}),
        ...(isOpenAiApiMode(data.openaiApiMode)
            ? { openaiApiMode: data.openaiApiMode }
            : {}),
        wrappedDekB64: String(data.wrappedDekB64 ?? ''),
        nonceB64: String(data.nonceB64 ?? ''),
        ciphertextB64: String(data.ciphertextB64 ?? ''),
        createdAtMs: typeof data.createdAtMs === 'number' ? data.createdAtMs : 0,
    });

    return {
        async put(uid, record) {
            // Put ids are server-generated UUIDs; an invalid one here
            // is a programming error, never caller input to sanitize.
            if (!isValidCredentialId(record.id)) {
                throw new Error(
                    'byokVaultStore.put: invalid credential id (ids are server-generated and must satisfy isValidCredentialId).',
                );
            }
            await credentialDoc(uid, record.id).set({
                provider: record.provider,
                label: record.label,
                // Custom fields are written only when set, so clearing one
                // removes the key from the document entirely (ENC-1499).
                ...(record.baseUrl !== undefined ? { baseUrl: record.baseUrl } : {}),
                ...(record.openaiApiMode !== undefined
                    ? { openaiApiMode: record.openaiApiMode }
                    : {}),
                wrappedDekB64: record.wrappedDekB64,
                nonceB64: record.nonceB64,
                ciphertextB64: record.ciphertextB64,
                createdAtMs: record.createdAtMs,
            });
        },
        async get(uid, id) {
            if (!isValidCredentialId(id)) {
                return undefined;
            }
            const snap = await credentialDoc(uid, id).get();
            return snap.exists ? toRecord(id, snap.data() ?? {}) : undefined;
        },
        async listByProvider(uid, provider) {
            // Equality-only query: a composite index cannot be assumed.
            const snap = await credentialCollection(uid)
                .where('provider', '==', provider)
                .get();
            const records: ByokVaultCredentialRecord[] = [];
            for (const doc of snap.docs) {
                const record = toRecord(doc.id, doc.data() ?? {});
                if (record.provider === provider) {
                    records.push(record);
                }
            }
            return records;
        },
        async getNewestCacBackup(uid) {
            // Equality-only query: a composite index cannot be assumed.
            const snap = await credentialCollection(uid)
                .where('provider', '==', BYOK_CAC_BACKUP_PROVIDER_ID)
                .get();
            let newest: ByokVaultCredentialRecord | undefined;
            for (const doc of snap.docs) {
                const record = toRecord(doc.id, doc.data() ?? {});
                if (record.provider !== BYOK_CAC_BACKUP_PROVIDER_ID) {
                    continue;
                }
                if (!newest || record.createdAtMs > newest.createdAtMs) {
                    newest = record;
                }
            }
            return newest;
        },
        async delete(uid, id) {
            if (!isValidCredentialId(id)) {
                return false;
            }
            const ref = credentialDoc(uid, id);
            const snap = await ref.get();
            if (!snap.exists) {
                return false;
            }
            await ref.delete();
            return true;
        },
        async deleteCacBackups(uid, exceptCredentialId) {
            const snap = await credentialCollection(uid)
                .where('provider', '==', BYOK_CAC_BACKUP_PROVIDER_ID)
                .get();
            const refs = snap.docs
                .filter((doc) => doc.id !== exceptCredentialId)
                .map((doc) => doc.ref);
            if (refs.length === 0) {
                return 0;
            }
            const batch = firestore.batch();
            for (const ref of refs) {
                batch.delete(ref);
            }
            await batch.commit();
            return refs.length;
        },
    };
}
