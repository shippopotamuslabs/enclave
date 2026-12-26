/**
 * Google Gemini TTS adapter for the speech relay (ENC-1112).
 *
 * Calls `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
 * with the user's vault-decrypted `x-goog-api-key` header. Gemini TTS
 * returns base64 raw PCM 16-bit 24 kHz mono audio; the relay emits it
 * in bounded binary chunks and signals `format: "pcm16_24k"` on the
 * `ready` frame so the client plays it directly (or wraps it in WAV
 * for Media3/batch) without ever knowing which provider ran.
 *
 * Provider error bodies, API keys, and utterance text are never
 * propagated or logged — failures surface as stable reason codes.
 */
import {
  emitChunkedAudio,
  MAX_TTS_AUDIO_BYTES,
  TTS_AUDIO_CHUNK_BYTES,
} from "./openaiTtsClient";
import type { TtsSessionFactory } from "./ttsTypes";

export const GOOGLE_TTS_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
/** Existing default matching Android `TtsProviderPolicy.defaultModelId(GOOGLE)`. */
export const DEFAULT_GOOGLE_TTS_MODEL = "gemini-3.1-flash-tts-preview";
/** Existing legacy fallback voice matching Android `GoogleTtsService`. */
const GOOGLE_LEGACY_FALLBACK_VOICE = "Puck";

export type GoogleTtsOptions = {
  baseUrl?: string;
  fetchImpl?: typeof fetch;
  chunkBytes?: number;
  maxAudioBytes?: number;
};

type GeminiGenerateContentResponse = {
  candidates?: Array<{
    content?: {
      parts?: Array<{
        inlineData?: {
          data?: string;
        };
      }>;
    };
  }>;
};

function resolveGoogleVoice(voice: string): string {
  // Mirrors Android GoogleTtsService: legacy "languageCode:voiceName"
  // Cloud TTS format falls back to the Gemini default voice.
  return voice.includes(":") ? GOOGLE_LEGACY_FALLBACK_VOICE : voice;
}

export function createGoogleTtsSessionAt(
  options: GoogleTtsOptions = {},
): TtsSessionFactory {
  const baseUrl = (options.baseUrl ?? GOOGLE_TTS_BASE_URL).replace(/\/+$/, "");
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
        const model = (args.model?.trim() || DEFAULT_GOOGLE_TTS_MODEL);
        const url = `${baseUrl}/models/${encodeURIComponent(model)}:generateContent`;
        const response = await fetchImpl(url, {
          method: "POST",
          headers: {
            "x-goog-api-key": args.apiKey,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            contents: [{ parts: [{ text }] }],
            generationConfig: {
              responseModalities: ["AUDIO"],
              speechConfig: {
                voiceConfig: {
                  prebuiltVoiceConfig: {
                    voiceName: resolveGoogleVoice(args.voice),
                  },
                },
              },
            },
          }),
          signal: controller.signal,
        });
        if (!response.ok) {
          void response.body?.cancel().catch(() => {});
          fail("provider-unavailable");
          return;
        }
        const payload = (await response.json()) as GeminiGenerateContentResponse;
        const base64Data = payload.candidates?.[0]?.content?.parts?.[0]?.inlineData?.data;
        if (typeof base64Data !== "string" || base64Data.length === 0) {
          fail("provider-unavailable");
          return;
        }
        // Reject oversized payloads before decoding the base64 buffer.
        if (Math.ceil((base64Data.length * 3) / 4) > maxAudioBytes + 3) {
          fail("provider-unavailable");
          return;
        }
        const pcmBytes = Buffer.from(base64Data, "base64");
        if (pcmBytes.length === 0 || pcmBytes.length > maxAudioBytes) {
          fail("provider-unavailable");
          return;
        }
        emitChunkedAudio(pcmBytes, chunkBytes, () => settled, events.onAudio);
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

export const createGoogleTtsSession: TtsSessionFactory = createGoogleTtsSessionAt();
