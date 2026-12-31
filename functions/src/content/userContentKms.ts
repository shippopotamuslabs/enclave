import { defineString } from 'firebase-functions/params';
import { createGcpKmsEnvelopeClient, KmsEnvelopeClient } from '../inference/byokKms';

/** User-content KMS envelope (ENC-1361): GCP KMS params + default client. */

export const userContentKmsKeyring = defineString('USER_CONTENT_KMS_KEYRING', {
    default: 'enclave-user-data',
});
export const userContentKmsKey = defineString('USER_CONTENT_KMS_KEY', {
    default: 'user-content-key',
});

let defaultKms: KmsEnvelopeClient | undefined;

export function getDefaultUserContentKms(): KmsEnvelopeClient {
    const projectId = process.env.GCLOUD_PROJECT;
    if (!projectId) {
        throw new Error('GCLOUD_PROJECT is not set: cannot address the user-content KMS key.');
    }
    defaultKms ??= createGcpKmsEnvelopeClient({
        projectId,
        keyring: userContentKmsKeyring.value(),
        key: userContentKmsKey.value(),
    });
    return defaultKms;
}
