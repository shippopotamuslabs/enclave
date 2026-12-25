import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { GCM_NONCE_BYTES, GCM_TAG_BYTES, KmsEnvelopeClient } from './byokKms';
import { BYOK_CAC_BACKUP_PROVIDER_ID } from './byokProviderMatrix';
import { ByokVaultCredentialRecord, ByokVaultStore } from './byokVaultStore';

/** Test-only BYOK fakes (ENC-1159): in-memory store + fake KMS envelope. */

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

    async getNewestCacBackup(
        uid: string,
    ): Promise<ByokVaultCredentialRecord | undefined> {
        // Deleted entries are removed from the tenant map, so they
        // are never considered here. Strict `>` keeps the first
        // record at the maximum timestamp; per the port tie contract,
        // any record at the maximum satisfies the read.
        let newest: ByokVaultCredentialRecord | undefined;
        for (const record of this.byTenant.get(uid)?.values() ?? []) {
            if (record.provider !== BYOK_CAC_BACKUP_PROVIDER_ID) {
                continue;
            }
            if (!newest || record.createdAtMs > newest.createdAtMs) {
                newest = record;
            }
        }
        return newest ? { ...newest } : undefined;
    }

    async delete(uid: string, id: string): Promise<boolean> {
        return this.byTenant.get(uid)?.delete(id) ?? false;
    }
}

/**
 * Delegating partial store (ENC-1100): forwards every
 * [ByokVaultStore] method to `inner` unless the caller overrides it
 * (for example a counting `get`). Test wrappers use this one helper
 * instead of hand-writing a full object literal per site.
 */
export function delegatingByokVaultStore(
    inner: ByokVaultStore,
    overrides: Partial<ByokVaultStore> = {},
): ByokVaultStore {
    return {
        put: overrides.put ?? ((uid, record) => inner.put(uid, record)),
        get: overrides.get ?? ((uid, id) => inner.get(uid, id)),
        getNewestCacBackup:
            overrides.getNewestCacBackup ?? ((uid) => inner.getNewestCacBackup(uid)),
        delete: overrides.delete ?? ((uid, id) => inner.delete(uid, id)),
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
