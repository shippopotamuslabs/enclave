import {
  cancelReader,
  createHttpTtsSessionFactory,
  invokeOnAudioGuarded,
  PayloadTooLargeError,
  UpstreamStreamError,
  type HttpTtsOptions,
} from "./ttsHttp";
import type { TtsSessionFactory } from "./ttsTypes";

export const OPENAI_TTS_URL = "https://api.openai.com/v1/audio/speech";
export const DEFAULT_OPENAI_TTS_MODEL = "tts-1";

export type OpenAiTtsOptions = HttpTtsOptions & {
  url?: string;
};

/** OpenAI TTS adapter returning streamed MP3 chunks. */
export function createOpenAiTtsSessionAt(
  options: OpenAiTtsOptions = {},
): TtsSessionFactory {
  const url = options.url ?? OPENAI_TTS_URL;
  return createHttpTtsSessionFactory(
    {
      format: "mp3",
      buildRequest: (args, text) => ({
        url,
        headers: {
          Authorization: `Bearer ${args.apiKey}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          model: args.model?.trim() || DEFAULT_OPENAI_TTS_MODEL,
          input: text,
          voice: args.voice,
          response_format: "mp3",
        }),
      }),
      handleResponse: async (response, ctx) => {
        if (!response.body) {
          throw new UpstreamStreamError();
        }
        const reader = response.body.getReader();
        let totalBytes = 0;
        while (!ctx.isSettled()) {
          const { done, value } = await reader.read();
          if (done) break;
          if (!value || value.byteLength === 0) continue;
          totalBytes += value.byteLength;
          if (totalBytes > ctx.maxAudioBytes) {
            await cancelReader(reader);
            throw new PayloadTooLargeError();
          }
          invokeOnAudioGuarded(
            Buffer.from(value.buffer, value.byteOffset, value.byteLength),
            ctx.chunkBytes,
            ctx.isSettled,
            ctx.onAudio,
          );
        }
        if (totalBytes === 0) {
          throw new UpstreamStreamError();
        }
      },
    },
    options,
  );
}

export const createOpenAiTtsSession: TtsSessionFactory = createOpenAiTtsSessionAt();
