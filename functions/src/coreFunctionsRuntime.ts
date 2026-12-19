/**
 * Dedicated least-privilege identity for the core Gen 2 functions
 * (ENC-1036). This SA holds only roles/datastore.user plus per-secret
 * accessor on the core functions' own secrets; without a pin, Gen 2
 * functions run as the Compute default service account.
 */
export const CORE_FUNCTIONS_SERVICE_ACCOUNT =
    'enclave-functions-core@enclave-497101.iam.gserviceaccount.com';

/**
 * Dedicated least-privilege identity for the scheduled cleanup function
 * (ENC-1036 slice 8): expired-share/orphan sweep plus the ENC-741 usage-hold
 * reaper. Distinct from the core SA so the hourly sweep's storage deletes
 * stay off the core functions' identity.
 */
export const CLEANUP_FUNCTIONS_SERVICE_ACCOUNT =
    'enclave-cleanup@enclave-497101.iam.gserviceaccount.com';
