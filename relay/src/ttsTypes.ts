/**
 * BYOK-servable TTS providers, resolved from the vault credential
 * record (see vault.ts). `fish` is deliberately NOT here: Fish Audio
 * serves only the Provided branch, chosen server-side, and a vault
 * credential must never resolve to it.
 */
export const TTS_PROVIDERS = ["xai", "openai", "google"] as const;

export type TtsProvider = (typeof TTS_PROVIDERS)[number];

/** Provided-branch TTS provider (ENC-1295): server-side dispatch only. */
export const PROVIDED_TTS_PROVIDERS = ["fish"] as const;

export type ProvidedTtsProvider = (typeof PROVIDED_TTS_PROVIDERS)[number];

/** Every provider the relay session layer can dispatch to. */
export type RelayTtsProvider = TtsProvider | ProvidedTtsProvider;

export type TtsAudioFormat = "mp3" | "pcm16_24k";

export type TtsSessionEvents = {
  onReady: (format?: TtsAudioFormat) => void;
  onAudio: (chunk: Buffer) => void;
  onDone: () => void;
  /** Terminal failure; `reason` is a stable client-safe code. */
  onError: (reason: string) => void;
};

export interface TtsSession {
  sendText: (text: string) => void;
  /** Tear the session down immediately; no done frame is produced. */
  abort: () => void;
}

export type TtsSessionFactory = (
  args: { apiKey: string; voice: string; model?: string },
  events: TtsSessionEvents,
) => TtsSession;
