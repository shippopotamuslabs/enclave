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
import type { TtsProvider } from "./ttsTypes";

const SERVABLE_TTS_PROVIDERS: ReadonlySet<string> = new Set<TtsProvider>([
  "xai",
  "openai",
  "google",
]);

/** Vault provider a speech kind expects (for STT only `meta`; TTS resolves via [isServableTtsProvider]). */
export function expectedVaultProvider(kind: SpeechKind): "meta" | "xai" {
  return kind === "stt" ? "meta" : "xai";
}

export function isServableTtsProvider(provider: string): provider is TtsProvider {
  return SERVABLE_TTS_PROVIDERS.has(provider);
}

export type VaultCredentialResult =
  | { ok: true; provider: "meta" | TtsProvider; apiKey: string }
  | { ok: false; reason: "credential_not_found" | "unsupported_provider" };

export type LoadVaultCredential = (
  uid: string,
  credentialId: string,
  kind: SpeechKind,
) => Promise<VaultCredentialResult>;

export type LoadVaultKey = (
  uid: string,
  credentialId: string,
  kind: SpeechKind,
) => Promise<string | undefined>;

export function createVaultCredentialLoader(deps: {
  store: ByokVaultStore;
  kms: KmsEnvelopeClient;
}): LoadVaultCredential {
  return async (uid, credentialId, kind) => {
    let record;
    try {
      record = await deps.store.get(uid, credentialId);
    } catch {
      // e.g. an odd-segment doc id: indistinguishable from a miss.
      return { ok: false, reason: "credential_not_found" };
    }
    if (!record) {
      return { ok: false, reason: "credential_not_found" };
    }
    if (kind === "stt") {
      // STT keeps provider mismatch indistinguishable from a missing credential.
      if (record.provider !== "meta") {
        return { ok: false, reason: "credential_not_found" };
      }
      return {
        ok: true,
        provider: "meta",
        apiKey: await openByokApiKey(deps.kms, record),
      };
    }
    if (!isServableTtsProvider(record.provider)) {
      return { ok: false, reason: "unsupported_provider" };
    }
    return {
      ok: true,
      provider: record.provider,
      apiKey: await openByokApiKey(deps.kms, record),
    };
  };
}

export function createVaultKeyLoader(deps: {
  store: ByokVaultStore;
  kms: KmsEnvelopeClient;
}): LoadVaultKey {
  const load = createVaultCredentialLoader(deps);
  return async (uid, credentialId, kind) => {
    const result = await load(uid, credentialId, kind);
    return result.ok ? result.apiKey : undefined;
  };
}
