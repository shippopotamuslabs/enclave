import { defineSecret } from 'firebase-functions/params';

export const PROVISIONER_SERVICE_ACCOUNT =
    'enclave-key-provisioner@enclave-497101.iam.gserviceaccount.com';

export const openRouterManagementKey = defineSecret('OPENROUTER_MANAGEMENT_API_KEY');
