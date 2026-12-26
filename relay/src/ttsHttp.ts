import type { TtsAudioFormat, TtsSessionEvents, TtsSessionFactory } from "./ttsTypes";

export const TTS_AUDIO_CHUNK_BYTES = 4096;
export const MAX_TTS_AUDIO_BYTES = 25 * 1024 * 1024;
export const DEFAULT_TTS_HTTP_TIMEOUT_MS = 60_000;

export type HttpTtsOptions = {
  fetchImpl?: typeof fetch;
  chunkBytes?: number;
  maxAudioBytes?: number;
  timeoutMs?: number;
};

export type HttpTtsConfig = {
  url: string;
  headers: Record<string, string>;
  body: string;
};

export class PayloadTooLargeError extends Error {
  constructor() {
    super("Upstream TTS response exceeded max byte limit");
  }
}

export class UpstreamStreamError extends Error {
  constructor() {
    super("Upstream TTS stream failed");
  }
}

export type HttpTtsResponseHandler = (
  response: Response,
  ctx: {
    chunkBytes: number;
    maxAudioBytes: number;
    isSettled: () => boolean;
    onAudio: (chunk: Buffer) => void;
  },
) => Promise<void>;

export type HttpTtsAdapterSpec = {
  format: TtsAudioFormat;
  buildRequest: (args: { apiKey: string; voice: string; model?: string }, text: string) => HttpTtsConfig | null;
  handleResponse: HttpTtsResponseHandler;
};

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

export async function readBoundedBytes(
  body: ReadableStream<Uint8Array> | null,
  maxBytes: number,
): Promise<Buffer> {
  if (!body) {
    throw new UpstreamStreamError();
  }
  const reader = body.getReader();
  const chunks: Buffer[] = [];
  let total = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    if (!value || value.byteLength === 0) continue;
    total += value.byteLength;
    if (total > maxBytes) {
      await cancelReader(reader);
      throw new PayloadTooLargeError();
    }
    chunks.push(Buffer.from(value.buffer, value.byteOffset, value.byteLength));
  }
  if (total === 0) {
    throw new UpstreamStreamError();
  }
  return Buffer.concat(chunks, total);
}

export async function cancelBody(body: ReadableStream<Uint8Array> | null): Promise<void> {
  if (!body || body.locked) return;
  try {
    await body.cancel();
  } catch (err) {
    // Teardown cancellation may throw if the peer already dropped the socket.
    if (err instanceof TypeError) return;
    throw err;
  }
}

export async function cancelReader(reader: ReadableStreamDefaultReader<Uint8Array>): Promise<void> {
  try {
    await reader.cancel();
  } catch (err) {
    if (err instanceof TypeError) return;
    throw err;
  }
}

function validatePositiveInt(value: number, name: string): number {
  if (!Number.isInteger(value) || value <= 0) {
    throw new RangeError(`${name} must be a positive integer`);
  }
  return value;
}

function validateTimeoutMs(value: number): number {
  if (!Number.isFinite(value) || value <= 0) {
    throw new RangeError("timeoutMs must be a positive finite number");
  }
  return value;
}

/** Shared HTTP TTS session lifecycle with redirect blocking, timeout, and single settlement. */
export function createHttpTtsSessionFactory(
  spec: HttpTtsAdapterSpec,
  options: HttpTtsOptions = {},
): TtsSessionFactory {
  const fetchImpl = options.fetchImpl ?? fetch;
  const chunkBytes = validatePositiveInt(options.chunkBytes ?? TTS_AUDIO_CHUNK_BYTES, "chunkBytes");
  const maxAudioBytes = validatePositiveInt(options.maxAudioBytes ?? MAX_TTS_AUDIO_BYTES, "maxAudioBytes");
  const timeoutMs = validateTimeoutMs(options.timeoutMs ?? DEFAULT_TTS_HTTP_TIMEOUT_MS);

  return (args, events: TtsSessionEvents) => {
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
      const request = spec.buildRequest(args, text);
      if (!request) {
        fail("provider-unavailable");
        return;
      }

      const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(timeoutMs)]);
      let response: Response;
      try {
        response = await fetchImpl(request.url, {
          method: "POST",
          headers: request.headers,
          body: request.body,
          redirect: "error",
          signal,
        });
      } catch {
        // Provider/network/timeout/abort failure: never leak upstream details.
        if (!settled) fail("provider-unavailable");
        return;
      }

      if (!response.ok || !response.body) {
        await cancelBody(response.body);
        if (!settled) fail("provider-unavailable");
        return;
      }

      try {
        await spec.handleResponse(response, {
          chunkBytes,
          maxAudioBytes,
          isSettled: () => settled,
          onAudio: (chunk) => {
            if (!settled) {
              events.onAudio(chunk);
            }
          },
        });
      } catch (err) {
        if (err instanceof CallerCallbackError) {
          throw err.cause;
        }
        if (!settled) fail("provider-unavailable");
        return;
      }

      if (!settled) {
        settled = true;
        events.onDone();
      }
    };

    queueMicrotask(() => {
      if (!settled) {
        events.onReady(spec.format);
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

/** Distinguishes synchronous caller callback throws from upstream I/O failures. */
export class CallerCallbackError extends Error {
  constructor(cause: unknown) {
    super("TTS caller callback threw", { cause });
  }
}

export function invokeOnAudioGuarded(
  bytes: Buffer,
  chunkBytes: number,
  isSettled: () => boolean,
  onAudio: (chunk: Buffer) => void,
): void {
  emitChunkedAudio(bytes, chunkBytes, isSettled, (chunk) => {
    try {
      onAudio(chunk);
    } catch (err) {
      throw new CallerCallbackError(err);
    }
  });
}
