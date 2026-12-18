import { onCall } from 'firebase-functions/v2/https';
import {
    KEY_PROVISIONING_RATE_LIMIT,
    requireGuardedCallerV2,
} from '../security/callableGuard';
import {
    handleEnsureInferenceKey,
    handleRevokeInferenceKey,
    handleRotateInferenceKey,
    KeyProvisioningDeps,
} from './keyProvisioning';
import {
    createDefaultKeyProvisioningDeps,
    openRouterManagementKey,
    PROVISIONER_SERVICE_ACCOUNT,
} from './keyProvisioningRuntime';

const keyProvisioningCallOptions = {
    region: 'us-central1',
    serviceAccount: PROVISIONER_SERVICE_ACCOUNT,
    secrets: [openRouterManagementKey],
};

async function runKeyProvisioningCall<T>(
    req: { auth?: { uid: string } | null },
    operation: (uid: string, deps: KeyProvisioningDeps) => Promise<T>,
): Promise<T> {
    const uid = await requireGuardedCallerV2(req, {
        unauthenticatedMessage: 'User must be logged in to manage inference keys.',
        rateLimitPolicy: KEY_PROVISIONING_RATE_LIMIT,
    });
    return operation(uid, createDefaultKeyProvisioningDeps());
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
