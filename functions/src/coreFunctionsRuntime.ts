/**
 * Dedicated least-privilege identity for the core Gen 2 functions
 * (ENC-1036). This SA holds only roles/datastore.user plus per-secret
 * accessor on the core functions' own secrets; without a pin, Gen 2
 * functions run as the Compute default service account.
 */
export const CORE_FUNCTIONS_SERVICE_ACCOUNT =
    'enclave-functions-core@enclave-497101.iam.gserviceaccount.com';
