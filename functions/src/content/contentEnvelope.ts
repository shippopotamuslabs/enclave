import { createCipheriv, createDecipheriv, createHash, randomBytes } from 'node:crypto';
import {
    DEK_BYTES,
    GCM_NONCE_BYTES,
    GCM_TAG_BYTES,
    KmsEnvelopeClient,
} from '../inference/byokKms';

/** User-content envelope v2 (ENC-1361): KMS-wrapped DEK + AES-256-GCM content seal. */

export const ENVELOPE_V2_PREFIX = 'PCENC:v2:kms:';

export interface AadParts {
    uid: string;
    collection: string;
    field: string;
    entityId: string;
}

const AAD_SEPARATOR = '|';

export function aadFor(parts: AadParts): Buffer {
    const values: Array<[string, string]> = [
        ['uid', parts.uid],
        ['collection', parts.collection],
        ['field', parts.field],
        ['entityId', parts.entityId],
    ];
    for (const [name, value] of values) {
        if (typeof value !== 'string' || value.length === 0) {
            throw new Error(`contentEnvelope.aadFor: ${name} must be a non-empty string.`);
        }
        if (value.includes(AAD_SEPARATOR)) {
            throw new Error(
                `contentEnvelope.aadFor: ${name} must not contain '${AAD_SEPARATOR}'.`,
            );
        }
    }
    return Buffer.from(values.map(([, value]) => value).join(AAD_SEPARATOR), 'utf8');
}

export function sha3_256Hex(data: Buffer | string): string {
    return createHash('sha3-256').update(data).digest('hex');
}

/**
 * Generates a fresh random DEK and KMS-wraps it. The caller owns
 * zeroing the returned plaintext DEK after use.
 */
export async function generateWrappedUserDek(
    kms: KmsEnvelopeClient,
): Promise<{ dek: Buffer; wrappedDekB64: string }> {
    const dek = randomBytes(DEK_BYTES);
    let wrapped: Buffer;
    try {
        wrapped = await kms.wrapDek(dek);
    } catch (error) {
        dek.fill(0);
        throw error;
    }
    return { dek, wrappedDekB64: wrapped.toString('base64') };
}

export function encryptUserContent(
    dek: Buffer,
    aad: AadParts,
    plaintext: Buffer | string,
): { envelope: string; contentHashSha3Hex: string } {
    const plainBytes = typeof plaintext === 'string' ? Buffer.from(plaintext, 'utf8') : plaintext;
    const nonce = randomBytes(GCM_NONCE_BYTES);
    const cipher = createCipheriv('aes-256-gcm', dek, nonce);
    cipher.setAAD(aadFor(aad));
    const ciphertext = Buffer.concat([cipher.update(plainBytes), cipher.final()]);
    const packed = Buffer.concat([nonce, ciphertext, cipher.getAuthTag()]);
    return {
        envelope: `${ENVELOPE_V2_PREFIX}${packed.toString('base64')}`,
        contentHashSha3Hex: sha3_256Hex(plainBytes),
    };
}

export function decryptUserContent(dek: Buffer, aad: AadParts, envelope: string): Buffer {
    if (!envelope.startsWith(ENVELOPE_V2_PREFIX)) {
        throw new Error(
            `contentEnvelope.decryptUserContent: envelope must start with '${ENVELOPE_V2_PREFIX}'.`,
        );
    }
    const packed = Buffer.from(envelope.slice(ENVELOPE_V2_PREFIX.length), 'base64');
    if (packed.length < GCM_NONCE_BYTES + GCM_TAG_BYTES) {
        throw new Error('contentEnvelope.decryptUserContent: envelope payload is too short.');
    }
    const nonce = packed.subarray(0, GCM_NONCE_BYTES);
    const tag = packed.subarray(packed.length - GCM_TAG_BYTES);
    const ciphertext = packed.subarray(GCM_NONCE_BYTES, packed.length - GCM_TAG_BYTES);
    const decipher = createDecipheriv('aes-256-gcm', dek, nonce);
    decipher.setAAD(aadFor(aad));
    decipher.setAuthTag(tag);
    return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
}

export function isEnvelopeV2(value: string): boolean {
    return typeof value === 'string' && value.startsWith(ENVELOPE_V2_PREFIX);
}

/**
 * Unwraps the DEK, runs fn, and zeroes the DEK buffer in finally.
 * This is the only sanctioned way slice 2 decrypts user content.
 */
export async function withUserDek<T>(
    kms: KmsEnvelopeClient,
    wrappedDekB64: string,
    fn: (dek: Buffer) => Promise<T> | T,
): Promise<T> {
    const dek = await kms.unwrapDek(Buffer.from(wrappedDekB64, 'base64'));
    try {
        return await fn(dek);
    } finally {
        dek.fill(0);
    }
}
