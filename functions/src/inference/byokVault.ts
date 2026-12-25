/**
 * ENC-1159: BYOK-through-proxy credential vault (barrel).
 *
 * Implementation lives in byokVaultStore.ts (store/types), byokKms.ts
 * (envelope encryption), byokVaultHandlers.ts (handlers/wiring), and
 * byokShared.ts (shared gate/parsing/default wiring). Test fakes live in
 * byokTestFakes.ts. This barrel keeps existing imports stable.
 *
 * A signed-in, entitled user enrolls their own provider API key. The key
 * never rests in plaintext server-side: a fresh random data-encryption key
 * (DEK) AES-256-GCM-encrypts it, and Cloud KMS wraps the DEK. Only
 * {wrappedDek, nonce, ciphertext, provider, label, createdAt} is stored,
 * under `users/{uid}/byokCredentials/{id}` — tenant isolation is the path,
 * so one user can never name another user's credential document. Responses
 * carry metadata only (id/provider/label/createdAt); key material never
 * leaves the function except as the upstream Authorization header inside
 * the `inferenceProxy` BYOK branch, and is never logged. The single
 * exception is ENC-1100: `byokCacCredentialRestore` returns the caller's
 * own CAC backup password (backup kind `cac` only) so a fresh install
 * can restore the device-local copy once; no provider credential can
 * be read back that way.
 *
 * This module deliberately has NO usage-meter dependency: BYOK spend hits
 * the user's own provider quota, not the Provided allowance pool. Proxy
 * execution lives in the `inferenceProxy` BYOK branch (ENC-1161) and is
 * likewise charge-free.
 */

export * from './byokKms';
export * from './byokVaultHandlers';
export * from './byokVaultStore';
