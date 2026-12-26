import {
  cancelBody,
  createHttpTtsSessionFactory,
  invokeOnAudioGuarded,
  PayloadTooLargeError,
  readBoundedBytes,
  UpstreamStreamError,
  type HttpTtsOptions,
} from "./ttsHttp";
import type { TtsSessionFactory } from "./ttsTypes";

export const GOOGLE_TTS_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
export const DEFAULT_GOOGLE_TTS_MODEL = "gemini-3.1-flash-tts-preview";
const GOOGLE_LEGACY_FALLBACK_VOICE = "Puck";
const GOOGLE_MODEL_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/;
const STRICT_BASE64_PATTERN = /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;
const JSON_OVERHEAD_BYTES = 64 * 1024;

export type GoogleTtsOptions = HttpTtsOptions & {
  baseUrl?: string;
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

function isValidGoogleModel(model: string): boolean {
  return GOOGLE_MODEL_PATTERN.test(model) && !model.includes("..");
}

function resolveGoogleVoice(voice: string): string {
  // Legacy "languageCode:voiceName" Cloud TTS ids are incompatible with Gemini AI Studio keys.
  return voice.includes(":") ? GOOGLE_LEGACY_FALLBACK_VOICE : voice;
}

function extractInlineAudioBase64(payload: GeminiGenerateContentResponse): string | undefined {
  const parts = payload.candidates?.[0]?.content?.parts;
  if (!Array.isArray(parts)) return undefined;
  for (const part of parts) {
    const data = part?.inlineData?.data;
    if (typeof data === "string" && data.length > 0) {
      return data;
    }
  }
  return undefined;
}

function decodeStrictBase64(raw: string, maxAudioBytes: number): Buffer {
  const compact = raw.replace(/\s+/g, "");
  if (compact.length === 0 || !STRICT_BASE64_PATTERN.test(compact)) {
    throw new UpstreamStreamError();
  }
  if (Math.ceil((compact.length * 3) / 4) > maxAudioBytes + 3) {
    throw new PayloadTooLargeError();
  }
  const bytes = Buffer.from(compact, "base64");
  if (bytes.length === 0 || bytes.length > maxAudioBytes) {
    throw new PayloadTooLargeError();
  }
  return bytes;
}

/** Google Gemini TTS adapter emitting chunked 24 kHz PCM16 audio. */
export function createGoogleTtsSessionAt(
  options: GoogleTtsOptions = {},
): TtsSessionFactory {
  const baseUrl = (options.baseUrl ?? GOOGLE_TTS_BASE_URL).replace(/\/+$/, "");
  return createHttpTtsSessionFactory(
    {
      format: "pcm16_24k",
      buildRequest: (args, text) => {
        const model = args.model?.trim() || DEFAULT_GOOGLE_TTS_MODEL;
        if (!isValidGoogleModel(model)) {
          return null;
        }
        return {
          url: `${baseUrl}/models/${encodeURIComponent(model)}:generateContent`,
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
        };
      },
      handleResponse: async (response, ctx) => {
        const maxJsonBytes = Math.ceil((ctx.maxAudioBytes * 4) / 3) + JSON_OVERHEAD_BYTES;
        const contentLength = Number(response.headers.get("content-length"));
        if (Number.isFinite(contentLength) && contentLength > maxJsonBytes) {
          await cancelBody(response.body);
          throw new PayloadTooLargeError();
        }
        const rawBytes = await readBoundedBytes(response.body, maxJsonBytes);
        const payload = JSON.parse(rawBytes.toString("utf8")) as GeminiGenerateContentResponse;
        const base64Data = extractInlineAudioBase64(payload);
        if (!base64Data) {
          throw new UpstreamStreamError();
        }
        const pcmBytes = decodeStrictBase64(base64Data, ctx.maxAudioBytes);
        invokeOnAudioGuarded(pcmBytes, ctx.chunkBytes, ctx.isSettled, ctx.onAudio);
      },
    },
    options,
  );
}

export const createGoogleTtsSession: TtsSessionFactory = createGoogleTtsSessionAt();
