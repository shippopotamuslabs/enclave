/**
 * BYOK vault key loading for the relay (ENC-1163).
 *
 * `credentialId` in the start frame names a vault credential under
 * `users/{uid}/byokCredentials/{id}` (functions' byokVaultStore). The
 * loader reads the record, checks the provider matches the session
 * kind (`meta` for STT, `xai` for TTS), and KMS-unwraps the key
 * in-process (functions' byokKms `openByokApiKey`). The plaintext key
 * exists only in this process, only for the session, and is never
 * logged.
 *
 * Any miss — no such credential, or a provider mismatch — returns
 * `undefined`, so the session layer answers every miss with the same
 * indistinguishable `credential_not_found` error frame: the relay
 * never leaks whether an id exists under a different provider. A
 * store read that throws (e.g. an odd-segment doc id the Firestore
 * SDK rejects) is likewise mapped to `undefined` rather than
 * propagating as an internal error.
 */

import {
  openByokApiKey,
  type KmsEnvelopeClient,
} from "../../functions/src/inference/byokKms";
import type { ByokVaultStore } from "../../functions/src/inference/byokVaultStore";
import type { SpeechKind } from "./protocol";

/** Vault provider a speech kind must match. */
export function expectedVaultProvider(kind: SpeechKind): "meta" | "xai" {
  return kind === "stt" ? "meta" : "xai";
}

export type LoadVaultKey = (
  uid: string,
  credentialId: string,
  kind: SpeechKind,
) => Promise<string | undefined>;

export function createVaultKeyLoader(deps: {
  store: ByokVaultStore;
  kms: KmsEnvelopeClient;
}): LoadVaultKey {
  return async (uid, credentialId, kind) => {
    let record;
    try {
      record = await deps.store.get(uid, credentialId);
    } catch {
      // e.g. an odd-segment doc id: indistinguishable from a miss.
      return undefined;
    }
    if (!record || record.provider !== expectedVaultProvider(kind)) {
      return undefined;
    }
    return openByokApiKey(deps.kms, record);
  };
}
