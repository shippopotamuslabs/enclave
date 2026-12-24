/**
 * ENC-1020: the single authority for BYOK vault credential id validity.
 *
 * A credential id names one Firestore document under
 * `users/{uid}/byokCredentials/{id}`: it must be a single path segment.
 * The charset below makes traversal impossible by construction — no
 * `/`, `\`, or `.` can appear, so an id can never name a sibling
 * collection or escape the credential's own document. Length caps at
 * 256 (Firestore's document-id limit), and the reserved `__.*__`
 * shape Firestore itself rejects is refused here too. Vault-issued
 * ids are `randomUUID()` values, which pass this check.
 */
export function isValidCredentialId(value: unknown): value is string {
    return (
        typeof value === 'string' &&
        /^[A-Za-z0-9_-]{1,256}$/.test(value) &&
        !/^__.*__$/.test(value)
    );
}
