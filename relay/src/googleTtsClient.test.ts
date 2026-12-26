import { test } from "node:test";
import assert from "node:assert/strict";
import { createGoogleTtsSessionAt, DEFAULT_GOOGLE_TTS_MODEL } from "./googleTtsClient";
import { until } from "./testUntil";

test("sends x-goog-api-key header, model in URL, and emits chunked PCM16 bytes", async () => {
  let capturedUrl = "";
  let capturedHeaders: Record<string, string> = {};
  let capturedBody: Record<string, unknown> = {};
  const rawPcm = Buffer.from("0123456789");

  const sessionFactory = createGoogleTtsSessionAt({
    baseUrl: "https://example.test/v1beta",
    chunkBytes: 4,
    fetchImpl: async (input, init) => {
      capturedUrl = String(input);
      capturedHeaders = init?.headers as Record<string, string>;
      capturedBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return new Response(
        JSON.stringify({
          candidates: [
            {
              content: {
                parts: [{ inlineData: { data: rawPcm.toString("base64") } }],
              },
            },
          ],
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    },
  });

  let ready = false;
  let done = false;
  let error: string | null = null;
  const chunks: Buffer[] = [];
  const session = sessionFactory(
    { apiKey: "AIza-secret", voice: "Kore", model: "gemini-2.5-flash-tts" },
    {
      onReady: () => (ready = true),
      onAudio: (c) => chunks.push(c),
      onDone: () => (done = true),
      onError: (r) => (error = r),
    },
  );

  await until(() => ready, "ready");
  session.sendText("hello gemini");
  await until(() => done, "done");
  assert.equal(error, null);
  assert.deepEqual(
    chunks.map((c) => c.toString("utf8")),
    ["0123", "4567", "89"],
  );
  assert.equal(
    capturedUrl,
    "https://example.test/v1beta/models/gemini-2.5-flash-tts:generateContent",
  );
  assert.equal(capturedHeaders["x-goog-api-key"], "AIza-secret");
  assert.deepEqual(capturedBody, {
    contents: [{ parts: [{ text: "hello gemini" }] }],
    generationConfig: {
      responseModalities: ["AUDIO"],
      speechConfig: {
        voiceConfig: {
          prebuiltVoiceConfig: { voiceName: "Kore" },
        },
      },
    },
  });
});

test("defaults model and falls back legacy languageCode:voiceName to Puck", async () => {
  let capturedUrl = "";
  let capturedVoice = "";
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async (input, init) => {
      capturedUrl = String(input);
      const body = JSON.parse(String(init?.body)) as {
        generationConfig: { speechConfig: { voiceConfig: { prebuiltVoiceConfig: { voiceName: string } } } };
      };
      capturedVoice = body.generationConfig.speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName;
      return new Response(
        JSON.stringify({
          candidates: [
            { content: { parts: [{ inlineData: { data: Buffer.from("pcm").toString("base64") } }] } },
          ],
        }),
        { status: 200 },
      );
    },
  });

  let done = false;
  const session = sessionFactory(
    { apiKey: "AIza-1", voice: "en-US:en-US-Neural2-D" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: () => {} },
  );
  session.sendText("legacy voice");
  await until(() => done, "done");
  assert.ok(capturedUrl.endsWith(`/models/${DEFAULT_GOOGLE_TTS_MODEL}:generateContent`));
  assert.equal(capturedVoice, "Puck");
});

test("non-2xx and missing inlineData map to stable provider-unavailable without leaking detail", async () => {
  const errFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => new Response("SECRET-GOOGLE-BODY", { status: 500 }),
  });
  let err1: string | null = null;
  errFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (err1 = r) },
  ).sendText("hi");
  await until(() => err1 !== null, "err1");
  assert.equal(err1, "provider-unavailable");

  const emptyFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => new Response(JSON.stringify({ candidates: [] }), { status: 200 }),
  });
  let err2: string | null = null;
  emptyFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (err2 = r) },
  ).sendText("hi");
  await until(() => err2 !== null, "err2");
  assert.equal(err2, "provider-unavailable");
});

test("abort cancels the request and suppresses callbacks", async () => {
  let aborted = false;
  const sessionFactory = createGoogleTtsSessionAt({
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
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: (r) => (error = r) },
  );
  session.sendText("stop");
  await new Promise((r) => setTimeout(r, 15));
  session.abort();
  await until(() => aborted, "aborted");
  await new Promise((r) => setTimeout(r, 15));
  assert.equal(done, false);
  assert.equal(error, null);
});
