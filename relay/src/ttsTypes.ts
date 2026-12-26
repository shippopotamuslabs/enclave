export const TTS_PROVIDERS = ["xai", "openai", "google"] as const;

export type TtsProvider = (typeof TTS_PROVIDERS)[number];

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
