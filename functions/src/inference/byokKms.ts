import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { KeyManagementServiceClient } from '@google-cloud/kms';
import { defineString } from 'firebase-functions/params';
import { ByokVaultCredentialRecord } from './byokVaultStore';

/** BYOK KMS envelope encryption (ENC-1159): DEK wrap/unwrap + seal/open. */

export const byokKmsKeyring = defineString('BYOK_KMS_KEYRING', { default: 'enclave-byok' });
export const byokKmsKey = defineString('BYOK_KMS_KEY', { default: 'byok-credential-key' });

export const DEK_BYTES = 32;
export const GCM_NONCE_BYTES = 12;
export const GCM_TAG_BYTES = 16;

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

/** AES-256-GCM-encrypts the provider key under a fresh DEK, then KMS-wraps it. */
export async function sealByokApiKey(
    kms: KmsEnvelopeClient,
    apiKey: string,
): Promise<{ wrappedDekB64: string; nonceB64: string; ciphertextB64: string }> {
    const dek = randomBytes(DEK_BYTES);
    try {
        const nonce = randomBytes(GCM_NONCE_BYTES);
        const cipher = createCipheriv('aes-256-gcm', dek, nonce);
        const ciphertext = Buffer.concat([
            cipher.update(apiKey, 'utf8'),
            cipher.final(),
            cipher.getAuthTag(),
        ]);
        const wrappedDek = await kms.wrapDek(dek);
        return {
            wrappedDekB64: wrappedDek.toString('base64'),
            nonceB64: nonce.toString('base64'),
            ciphertextB64: ciphertext.toString('base64'),
        };
    } finally {
        dek.fill(0);
    }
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
