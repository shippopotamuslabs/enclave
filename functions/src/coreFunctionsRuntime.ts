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

/**
 * Dedicated least-privilege identity for deleteUserAccount (ENC-1036
 * slice 9): Firestore + Storage + Auth account deletion only. It holds
 * no OpenRouter management secret and no Secret Manager access; key
 * revocation is delegated to the key provisioner over a private
 * SA-to-SA endpoint (see inference/accountDeletionRevocation.ts).
 */
export const ACCOUNT_DELETION_SERVICE_ACCOUNT =
    'enclave-account-deletion@enclave-497101.iam.gserviceaccount.com';

/**
 * Dedicated least-privilege identity for the user-content functions
 * (ENC-1382): Firestore + Auth token checks plus the KMS
 * encrypterDecrypter grant on the user-content key only. The grant
 * moves off the shared core SA so compromise of one function class
 * does not expose the user-data key to every core function.
 */
export const USER_CONTENT_SERVICE_ACCOUNT =
    'enclave-user-content@enclave-497101.iam.gserviceaccount.com';
