/**
 * Caller verification for the relay (ENC-1163), mirroring the Enclave
 * HTTP proxies' posture (functions/src/security/httpProxyGuard.ts):
 *
 * - The Firebase ID token rides in the `start` frame and is verified
 *   revocation-checked (`verifyIdToken(token, true)`), the same single
 *   policy every proxy uses — a revoked token is refused here too.
 * - No App Check gate: Enclave ships by sideload only, so Play
 *   Integrity attestation cannot be required (see callableGuard.ts);
 *   the revocation-checked token + entitlement + shared rate-limit
 *   bucket are the abuse controls.
 * - No anonymous-user rejection: the functions proxies accept any
 *   verified uid and key entitlement/rate-limit/ledger state by uid;
 *   the relay keeps that exact posture rather than Bloviate's.
 *
 * Nothing about the token is logged.
 */

export class AuthError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "AuthError";
  }
}

export type VerifyAuth = (idToken: string) => Promise<{ uid: string }>;

/** The slice of firebase-admin auth this module needs (fakeable in tests). */
export interface FirebaseAuthSurface {
  verifyIdToken: (
    token: string,
    checkRevoked?: boolean,
  ) => Promise<{ uid: string; firebase?: { sign_in_provider?: string } }>;
}

export function createFirebaseAuthVerifier(auth: FirebaseAuthSurface): VerifyAuth {
  return async (idToken) => {
    if (!idToken) {
      throw new AuthError("missing-id-token");
    }
    let decoded: { uid: string };
    try {
      // Revocation-checked: the `true` argument is the policy, matching
      // verifyIdTokenRevocationChecked in httpProxyGuard.ts.
      decoded = await auth.verifyIdToken(idToken, true);
    } catch {
      throw new AuthError("invalid-id-token");
    }
    if (!decoded.uid) {
      throw new AuthError("missing-uid");
    }
    return { uid: decoded.uid };
  };
}
