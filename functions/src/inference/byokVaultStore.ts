import * as admin from 'firebase-admin';
import { ByokVaultProviderId } from './byokProviderMatrix';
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

/** A stored vault credential: ciphertext envelopes only, never plaintext. */
export interface ByokVaultCredentialRecord {
    id: string;
    provider: ByokVaultProviderId;
    label: string;
    wrappedDekB64: string;
    nonceB64: string;
    ciphertextB64: string;
    createdAtMs: number;
}

/** Metadata-only view safe to return to the device. */
export interface ByokVaultCredentialMetadata {
    id: string;
    provider: ByokVaultProviderId;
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
    /**
     * The newest credential enrolled under `provider` (ENC-1100):
     * used only by the CAC backup restore, which addresses the backup
     * by kind rather than by the credential id the enrolling device
     * generated. Undefined when the user has no such credential.
     */
    getByProvider(
        uid: string,
        provider: ByokVaultProviderId,
    ): Promise<ByokVaultCredentialRecord | undefined>;
    delete(uid: string, id: string): Promise<boolean>;
}

export function createFirestoreByokVaultStore(
    firestore: admin.firestore.Firestore,
): ByokVaultStore {
    // Funnel guard (ENC-1020): credentialDoc is the only `.doc(id)`
    // site for vault credentials. Every method below validates the id
    // with isValidCredentialId before calling it, so `.doc()` never
    // receives an invalid id — even from a future caller that skips
    // the handler-level validator.
    const credentialDoc = (uid: string, id: string) =>
        firestore.collection('users').doc(uid).collection(BYOK_VAULT_COLLECTION).doc(id);

    const toRecord = (id: string, data: admin.firestore.DocumentData): ByokVaultCredentialRecord => ({
        id,
        provider: data.provider as ByokVaultProviderId,
        label: typeof data.label === 'string' ? data.label : '',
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
        async getByProvider(uid, provider) {
            const snap = await firestore
                .collection('users')
                .doc(uid)
                .collection(BYOK_VAULT_COLLECTION)
                .where('provider', '==', provider)
                .orderBy('createdAtMs', 'desc')
                .limit(1)
                .get();
            const doc = snap.docs[0];
            return doc ? toRecord(doc.id, doc.data() ?? {}) : undefined;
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
    };
}
