import { test } from "node:test";
import assert from "node:assert/strict";
import { createOpenAiTtsSessionAt } from "./openaiTtsClient";
import { until } from "./testUntil";

test("sends Bearer auth and JSON payload, streams MP3 chunks before EOF, and finishes with done", async () => {
  let capturedUrl = "";
  let capturedHeaders: Record<string, string> = {};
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

  let ready = false;
  let done = false;
  let error: string | null = null;
  const chunks: Buffer[] = [];
  const session = sessionFactory(
    { apiKey: "sk-openai-secret", voice: "nova", model: "gpt-4o-mini-tts" },
    {
      onReady: () => {
        ready = true;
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

  await until(() => ready, "ready");
  session.sendText("hello world");
  // First HTTP chunk (6 bytes) arrives split into 4+2 before secondChunkGate opens.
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
  assert.deepEqual(capturedBody, {
    model: "gpt-4o-mini-tts",
    input: "hello world",
    voice: "nova",
    response_format: "mp3",
  });
});

test("defaults model to tts-1 and maps non-2xx to stable reason without leaking body", async () => {
  let capturedBody: Record<string, unknown> = {};
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async (_input, init) => {
      capturedBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return new Response("SECRET-OPENAI-ERROR-BODY", { status: 401 });
    },
  });

  let ready = false;
  let error: string | null = null;
  let done = false;
  const session = sessionFactory(
    { apiKey: "sk-bad", voice: "alloy" },
    {
      onReady: () => {
        ready = true;
      },
      onAudio: () => {},
      onDone: () => {
        done = true;
      },
      onError: (reason) => {
        error = reason;
      },
    },
  );

  await until(() => ready, "ready");
  session.sendText("secret utterance");
  await until(() => error !== null, "error");
  assert.equal(error, "provider-unavailable");
  assert.equal(done, false);
  assert.equal(capturedBody.model, "tts-1");
});

test("empty body or oversized stream fails with provider-unavailable", async () => {
  const emptyFactory = createOpenAiTtsSessionAt({
    fetchImpl: async () => new Response(new Uint8Array(0), { status: 200 }),
  });
  let emptyError: string | null = null;
  const emptySession = emptyFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (emptyError = r) },
  );
  emptySession.sendText("hi");
  await until(() => emptyError !== null, "empty error");
  assert.equal(emptyError, "provider-unavailable");

  const bigFactory = createOpenAiTtsSessionAt({
    maxAudioBytes: 5,
    fetchImpl: async () => new Response(Buffer.from("123456"), { status: 200 }),
  });
  let bigError: string | null = null;
  const bigSession = bigFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (bigError = r) },
  );
  bigSession.sendText("hi");
  await until(() => bigError !== null, "big error");
  assert.equal(bigError, "provider-unavailable");
});

test("abort cancels the request and suppresses callbacks", async () => {
  let aborted = false;
  const sessionFactory = createOpenAiTtsSessionAt({
    fetchImpl: async (_input, init) =>
      new Promise<Response>((_resolve, reject) => {
        init?.signal?.addEventListener("abort", () => {
          aborted = true;
          reject(new DOMException("aborted", "AbortError"));
        });
      }),
  });

  let done = false;
  let error: string | null = null;
  const session = sessionFactory(
    { apiKey: "sk-1", voice: "alloy" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: (r) => (error = r) },
  );
  session.sendText("cancel me");
  await new Promise((r) => setTimeout(r, 15));
  session.abort();
  await until(() => aborted, "fetch aborted");
  await new Promise((r) => setTimeout(r, 15));
  assert.equal(done, false);
  assert.equal(error, null);
});
