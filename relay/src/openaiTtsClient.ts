/**
 * OpenAI TTS adapter for the speech relay (ENC-1112).
 *
 * Calls `POST https://api.openai.com/v1/audio/speech` with the user's
 * vault-decrypted Bearer key and streams the MP3 response body in
 * bounded chunks so playback starts before EOF. The client never
 * names a provider or holds a key.
 *
 * Provider error bodies, API keys, and utterance text are never
 * propagated or logged — failures surface as stable reason codes.
 */
import type { TtsSessionFactory } from "./ttsTypes";

export const OPENAI_TTS_URL = "https://api.openai.com/v1/audio/speech";
/** Existing default matching Android `OpenAiTtsService` (`SpeechModel.TTS_1`). */
export const DEFAULT_OPENAI_TTS_MODEL = "tts-1";
export const TTS_AUDIO_CHUNK_BYTES = 4096;
/** Hard upper bound on streamed audio bytes per utterance (~25 MiB). */
export const MAX_TTS_AUDIO_BYTES = 25 * 1024 * 1024;

export type OpenAiTtsOptions = {
  url?: string;
  fetchImpl?: typeof fetch;
  chunkBytes?: number;
  maxAudioBytes?: number;
};

/** Emit `bytes` to `onAudio` in slices of at most `chunkBytes`, stopping if aborted. */
export function emitChunkedAudio(
  bytes: Buffer,
  chunkBytes: number,
  isSettled: () => boolean,
  onAudio: (chunk: Buffer) => void,
): void {
  let offset = 0;
  while (offset < bytes.length && !isSettled()) {
    const end = Math.min(offset + chunkBytes, bytes.length);
    onAudio(bytes.subarray(offset, end));
    offset = end;
  }
}

export function createOpenAiTtsSessionAt(
  options: OpenAiTtsOptions = {},
): TtsSessionFactory {
  const url = options.url ?? OPENAI_TTS_URL;
  const fetchImpl = options.fetchImpl ?? fetch;
  const chunkBytes = options.chunkBytes ?? TTS_AUDIO_CHUNK_BYTES;
  const maxAudioBytes = options.maxAudioBytes ?? MAX_TTS_AUDIO_BYTES;

  return (args, events) => {
    const controller = new AbortController();
    let settled = false;
    let started = false;

    const fail = (reason: string) => {
      if (settled) return;
      settled = true;
      controller.abort();
      events.onError(reason);
    };

    const run = async (text: string) => {
      try {
        const response = await fetchImpl(url, {
          method: "POST",
          headers: {
            Authorization: `Bearer ${args.apiKey}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            model: args.model ?? DEFAULT_OPENAI_TTS_MODEL,
            input: text,
            voice: args.voice,
            response_format: "mp3",
          }),
          signal: controller.signal,
        });
        if (!response.ok || !response.body) {
          void response.body?.cancel().catch(() => {});
          fail("provider-unavailable");
          return;
        }
        const reader = response.body.getReader();
        let totalBytes = 0;
        while (!settled) {
          const { done, value } = await reader.read();
          if (done) break;
          if (!value || value.byteLength === 0) continue;
          totalBytes += value.byteLength;
          if (totalBytes > maxAudioBytes) {
            void reader.cancel().catch(() => {});
            fail("provider-unavailable");
            return;
          }
          emitChunkedAudio(
            Buffer.from(value.buffer, value.byteOffset, value.byteLength),
            chunkBytes,
            () => settled,
            events.onAudio,
          );
        }
        if (totalBytes === 0) {
          fail("provider-unavailable");
          return;
        }
        if (!settled) {
          settled = true;
          events.onDone();
        }
      } catch {
        fail("provider-unavailable");
      }
    };

    queueMicrotask(() => {
      if (!settled) {
        events.onReady();
      }
    });

    return {
      sendText: (text: string) => {
        if (settled || started) return;
        started = true;
        void run(text);
      },
      abort: () => {
        if (settled) return;
        settled = true;
        controller.abort();
      },
    };
  };
}

export const createOpenAiTtsSession: TtsSessionFactory = createOpenAiTtsSessionAt();
