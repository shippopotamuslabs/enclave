import { test } from "node:test";
import assert from "node:assert/strict";
import { createOpenAiTtsSessionAt, DEFAULT_OPENAI_TTS_MODEL } from "./openaiTtsClient";
import type { TtsAudioFormat } from "./ttsTypes";
import { until } from "./testUntil";

test("sends Bearer auth, redirect error policy, and JSON payload while streaming MP3 chunks before EOF", async () => {
  let capturedUrl = "";
  let capturedHeaders: Record<string, string> = {};
  let capturedRedirect: RequestRedirect | undefined;
  let capturedBody: Record<string, unknown> = {};
  let resolveSecondChunk!: () => void;
  const secondChunkGate = new Promise<void>((r) => {
    resolveSecondChunk = r;
  });

  const sessionFactory = createOpenAiTtsSessionAt({
    url: "https://example.test/v1/audio/speech",
    chunkBytes: 4,
    fetchImpl: async (input, init) => {
      capturedUrl = String(input);
      capturedHeaders = init?.headers as Record<string, string>;
      capturedRedirect = init?.redirect;
      capturedBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
      const stream = new ReadableStream<Uint8Array>({
        async start(controller) {
          controller.enqueue(new Uint8Array(Buffer.from("abcdef")));
          await secondChunkGate;
          controller.enqueue(new Uint8Array(Buffer.from("gh")));
          controller.close();
        },
      });
      return new Response(stream, { status: 200, headers: { "content-type": "audio/mpeg" } });
    },
  });

  let readyFormat: TtsAudioFormat | undefined;
  let done = false;
  let error: string | null = null;
  const chunks: Buffer[] = [];
  const session = sessionFactory(
    { apiKey: "sk-openai-secret", voice: "nova", model: "gpt-4o-mini-tts" },
    {
      onReady: (format) => {
        readyFormat = format;
      },
      onAudio: (chunk) => chunks.push(chunk),
      onDone: () => {
        done = true;
      },
      onError: (reason) => {
        error = reason;
      },
    },
  );

  await until(() => readyFormat !== undefined, "ready");
  assert.equal(readyFormat, "mp3");
  session.sendText("hello world");
  await until(() => chunks.length === 2, "initial streamed chunks");
  assert.equal(done, false, "must stream before EOF");
  assert.deepEqual(
    chunks.map((c) => c.toString("utf8")),
    ["abcd", "ef"],
  );

  resolveSecondChunk();
  await until(() => done, "done");
  assert.equal(error, null);
  assert.equal(Buffer.concat(chunks).toString("utf8"), "abcdefgh");
  assert.equal(capturedUrl, "https://example.test/v1/audio/speech");
  assert.equal(capturedHeaders.Authorization, "Bearer sk-openai-secret");
  assert.equal(capturedRedirect, "error");
  assert.deepEqual(capturedBody, {
    model: "gpt-4o-mini-tts",
    input: "hello world",
    voice: "nova",
    response_format: "mp3",
  });
});

test("trims and defaults empty or whitespace model to tts-1", async () => {
  let capturedModel: unknown;
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async (_input, init) => {
      capturedModel = (JSON.parse(String(init?.body)) as Record<string, unknown>).model;
      return new Response(Buffer.from("mp3"), { status: 200 });
    },
  });

  let done = false;
  const session = sessionFactory(
    { apiKey: "sk-1", voice: "alloy", model: "   " },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: () => {} },
  );
  session.sendText("hi");
  await until(() => done, "done");
  assert.equal(capturedModel, DEFAULT_OPENAI_TTS_MODEL);
});

test("maps non-2xx to provider-unavailable without leaking response body", async () => {
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async () => new Response("SECRET-OPENAI-ERROR-BODY", { status: 401 }),
  });

  let error: string | null = null;
  let done = false;
  const session = sessionFactory(
    { apiKey: "sk-bad", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: (r) => (error = r) },
  );
  session.sendText("secret utterance");
  await until(() => error !== null, "error");
  assert.equal(error, "provider-unavailable");
  assert.equal(done, false);
});

test("maps null response body to provider-unavailable", async () => {
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async () => new Response(null, { status: 200 }),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "null body error");
  assert.equal(error, "provider-unavailable");
});

test("maps empty audio stream to provider-unavailable", async () => {
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async () => new Response(new Uint8Array(0), { status: 200 }),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "empty error");
  assert.equal(error, "provider-unavailable");
});

test("rejects oversized audio stream with provider-unavailable", async () => {
  const sessionFactory = createOpenAiTtsSessionAt({
    maxAudioBytes: 5,
    fetchImpl: async () => new Response(Buffer.from("123456"), { status: 200 }),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "big error");
  assert.equal(error, "provider-unavailable");
});

test("maps network rejection to provider-unavailable", async () => {
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async () => {
      throw new TypeError("fetch failed");
    },
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "network error");
  assert.equal(error, "provider-unavailable");
});

test("validates chunkBytes, maxAudioBytes, and timeoutMs at construction", () => {
  assert.throws(() => createOpenAiTtsSessionAt({ chunkBytes: 0 }), RangeError);
  assert.throws(() => createOpenAiTtsSessionAt({ chunkBytes: Number.NaN }), RangeError);
  assert.throws(() => createOpenAiTtsSessionAt({ maxAudioBytes: 0 }), RangeError);
  assert.throws(() => createOpenAiTtsSessionAt({ timeoutMs: -1 }), RangeError);
});

test("abort cancels in-flight fetch and suppresses onAudio, onDone, and onError", async () => {
  let resolveFetchStarted!: () => void;
  const fetchStarted = new Promise<void>((r) => {
    resolveFetchStarted = r;
  });
  let resolveFetchSettled!: () => void;
  const fetchSettled = new Promise<void>((r) => {
    resolveFetchSettled = r;
  });
  let aborted = false;

  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async (_input, init) =>
      new Promise<Response>((_resolve, reject) => {
        resolveFetchStarted();
        init?.signal?.addEventListener("abort", () => {
          aborted = true;
          reject(new DOMException("aborted", "AbortError"));
          resolveFetchSettled();
        });
      }),
  });

  let audioCount = 0;
  let done = false;
  let error: string | null = null;
  const session = sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    {
      onReady: () => {},
      onAudio: () => {
        audioCount += 1;
      },
      onDone: () => {
        done = true;
      },
      onError: (r) => {
        error = r;
      },
    },
  );
  session.sendText("cancel me");
  await fetchStarted;
  session.abort();
  await fetchSettled;
  await Promise.resolve();
  assert.equal(aborted, true);
  assert.equal(audioCount, 0);
  assert.equal(done, false);
  assert.equal(error, null);
});
