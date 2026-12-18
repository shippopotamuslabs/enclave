import * as admin from 'firebase-admin';
import { defineSecret } from 'firebase-functions/params';
import { randomUUID } from 'node:crypto';
import { getEntitlementDocs } from '../entitlement/assertEntitled';
import {
    createFirestoreKeyProvisioningRepository,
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

/**
 * The one construction of the production KeyProvisioningDeps (management
 * client, Secret Manager user-key store, Firestore metadata repository).
 * Every caller — the provisioning callables, the daily reconciler, and
 * deleteUserAccount's inline revoke — goes through here so the wiring
 * cannot drift between copies.
 */
export function createDefaultKeyProvisioningDeps(
    db: admin.firestore.Firestore = admin.firestore(),
): KeyProvisioningDeps {
    return {
        management: createOpenRouterManagementClient({
            managementApiKey: openRouterManagementKey.value(),
        }),
        secretStore: createSecretManagerUserKeyStore({
            projectId: assertSecretManagerProjectId(process.env.GCLOUD_PROJECT),
        }),
        repo: createFirestoreKeyProvisioningRepository(db),
        getEntitlementDocs,
        nowMs: () => Date.now(),
        newClaimToken: () => randomUUID(),
    };
}
