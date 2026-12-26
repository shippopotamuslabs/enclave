/**
 * BYOK vault credential loading for the speech relay.
 *
 * `credentialId` names a vault record under `users/{uid}/byokCredentials/{id}`.
 * For STT only `meta` is accepted (mismatch is indistinguishable from missing:
 * `credential_not_found`). For TTS the provider is resolved from the stored
 * record (`xai`, `openai`, or `google`); any other provider returns
 * `unsupported_provider`. Plaintext keys exist only in-process and are never
 * logged.
 */

import {
  openByokApiKey,
  type KmsEnvelopeClient,
} from "../../functions/src/inference/byokKms";
import type { ByokVaultStore } from "../../functions/src/inference/byokVaultStore";
import type { SpeechKind } from "./protocol";
import { TTS_PROVIDERS, type TtsProvider } from "./ttsTypes";

const SERVABLE_TTS_PROVIDERS: ReadonlySet<string> = new Set<string>(TTS_PROVIDERS);

export function isServableTtsProvider(provider: string): provider is TtsProvider {
  return SERVABLE_TTS_PROVIDERS.has(provider);
}

export type VaultCredentialResult =
  | { ok: true; kind: "stt"; provider: "meta"; apiKey: string }
  | { ok: true; kind: "tts"; provider: TtsProvider; apiKey: string }
  | { ok: false; reason: "credential_not_found" | "unsupported_provider" };

export type LoadVaultCredential = (
  uid: string,
  credentialId: string,
  kind: SpeechKind,
) => Promise<VaultCredentialResult>;

export function createVaultCredentialLoader(deps: {
  store: ByokVaultStore;
  kms: KmsEnvelopeClient;
}): LoadVaultCredential {
  return async (uid, credentialId, kind): Promise<VaultCredentialResult> => {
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
      if (record.provider !== "meta") {
        return { ok: false, reason: "credential_not_found" };
      }
      return {
        ok: true,
        kind: "stt",
        provider: "meta",
        apiKey: await openByokApiKey(deps.kms, record),
      };
    }
    if (!isServableTtsProvider(record.provider)) {
      return { ok: false, reason: "unsupported_provider" };
    }
    return {
      ok: true,
      kind: "tts",
      provider: record.provider,
      apiKey: await openByokApiKey(deps.kms, record),
    };
  };
}
