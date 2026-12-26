/**
 * Shared provider-agnostic TTS session contract for the speech relay (ENC-1112).
 *
 * `xaiClient`, `openaiTtsClient`, and `googleTtsClient` all implement this
 * interface so `session.ts` routes solely on the server-resolved vault
 * provider without branching on wire behavior per provider.
 */

export type TtsProvider = "xai" | "openai" | "google";

export type TtsSessionEvents = {
  onReady: () => void;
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
