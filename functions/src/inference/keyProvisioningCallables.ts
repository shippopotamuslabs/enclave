import * as admin from 'firebase-admin';
import { defineSecret } from 'firebase-functions/params';
import { onCall } from 'firebase-functions/v2/https';
import { randomUUID } from 'node:crypto';
import { getEntitlementDocs } from '../entitlement/assertEntitled';
import {
    KEY_PROVISIONING_RATE_LIMIT,
    requireGuardedCallerV2,
} from '../security/callableGuard';
import {
    createFirestoreKeyProvisioningRepository,
    handleEnsureInferenceKey,
    handleRevokeInferenceKey,
    handleRotateInferenceKey,
    KeyProvisioningDeps,
} from './keyProvisioning';
import { createOpenRouterManagementClient } from './openRouterKeysClient';
import {
    assertSecretManagerProjectId,
    createSecretManagerUserKeyStore,
} from './userKeyStore';

export const PROVISIONER_SERVICE_ACCOUNT =
    'enclave-key-provisioner@enclave-497101.iam.gserviceaccount.com';

export const openRouterManagementKey = defineSecret('OPENROUTER_MANAGEMENT_API_KEY');

const keyProvisioningCallOptions = {
    region: 'us-central1',
    serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
    secrets: [openRouterManagementKey],
};

function defaultKeyProvisioningDeps(): KeyProvisioningDeps {
    return {
        management: createOpenRouterManagementClient({
            managementApiKey: openRouterManagementKey.value(),
        }),
        secretStore: createSecretManagerUserKeyStore({
            projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
        }),
        repo: createFirestoreKeyProvisioningRepository(admin.firestore()),
        getEntitlementDocs,
        nowMs: () => Date.now(),
        newClaimToken: () => randomUUID(),
    };
}

async function runKeyProvisioningCall<T>(
    req: { auth?: { uid: string } | null },
    operation: (uid: string, deps: KeyProvisioningDeps) => Promise<T>,
): Promise<T> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to manage inference keys.',
        rateLimitPolicy: KEY_PROVISIONING_RATE_LIMIT,
    });
    return operation(uid, defaultKeyProvisioningDeps());
}

export const ensureInferenceKey = onCall(keyProvisioningCallOptions, (req) =>
    runKeyProvisioningCall(req, (uid, deps) => handleEnsureInferenceKey(uid, deps)),
);

export const rotateInferenceKey = onCall(keyProvisioningCallOptions, (req) =>
    runKeyProvisioningCall(req, (uid, deps) => handleRotateInferenceKey(uid, deps)),
);

export const revokeInferenceKey = onCall(keyProvisioningCallOptions, (req) =>
    runKeyProvisioningCall(req, (uid, deps) => handleRevokeInferenceKey(uid, deps)),
);
