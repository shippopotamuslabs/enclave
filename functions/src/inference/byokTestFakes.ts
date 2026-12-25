import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { GCM_NONCE_BYTES, GCM_TAG_BYTES, KmsEnvelopeClient } from './byokKms';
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

    async getByProvider(
        uid: string,
        provider: ByokVaultCredentialRecord['provider'],
    ): Promise<ByokVaultCredentialRecord | undefined> {
        let newest: ByokVaultCredentialRecord | undefined;
        for (const record of this.byTenant.get(uid)?.values() ?? []) {
            if (record.provider !== provider) {
                continue;
            }
            // `>=` so a later enrollment wins an equal-timestamp tie,
            // mirroring "newest backup" for same-millisecond saves.
            if (!newest || record.createdAtMs >= newest.createdAtMs) {
                newest = record;
            }
        }
        return newest ? { ...newest } : undefined;
    }

    async delete(uid: string, id: string): Promise<boolean> {
        return this.byTenant.get(uid)?.delete(id) ?? false;
    }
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
