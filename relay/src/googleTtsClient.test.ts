import { test } from "node:test";
import assert from "node:assert/strict";
import { createGoogleTtsSessionAt, DEFAULT_GOOGLE_TTS_MODEL } from "./googleTtsClient";
import type { TtsAudioFormat } from "./ttsTypes";
import { until } from "./testUntil";

function geminiAudioResponse(base64Data: string, extraParts: Array<Record<string, unknown>> = []) {
  return new Response(
    JSON.stringify({
      candidates: [
        {
          content: {
            parts: [...extraParts, { inlineData: { data: base64Data } }],
          },
        },
      ],
    }),
    { status: 200, headers: { "content-type": "application/json" } },
  );
}

test("sends x-goog-api-key, redirect error policy, model in URL, and emits chunked PCM16", async () => {
  let capturedUrl = "";
  let capturedHeaders: Record<string, string> = {};
  let capturedRedirect: RequestRedirect | undefined;
  let capturedBody: Record<string, unknown> = {};
  const rawPcm = Buffer.from("0123456789");

  const sessionFactory = createGoogleTtsSessionAt({
    baseUrl: "https://example.test/v1beta",
    chunkBytes: 4,
    fetchImpl: async (input, init) => {
      capturedUrl = String(input);
      capturedHeaders = init?.headers as Record<string, string>;
      capturedRedirect = init?.redirect;
      capturedBody = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return geminiAudioResponse(rawPcm.toString("base64"), [{ text: "ignored leading part" }]);
    },
  });

  let readyFormat: TtsAudioFormat | undefined;
  let done = false;
  let error: string | null = null;
  const chunks: Buffer[] = [];
  const session = sessionFactory(
    { apiKey: "AIza-secret", voice: "Kore", model: "gemini-2.5-flash-tts" },
    {
      onReady: (format) => (readyFormat = format),
      onAudio: (c) => chunks.push(c),
      onDone: () => (done = true),
      onError: (r) => (error = r),
    },
  );

  await until(() => readyFormat !== undefined, "ready");
  assert.equal(readyFormat, "pcm16_24k");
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
  assert.equal(capturedRedirect, "error");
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

test("defaults blank or whitespace model to gemini-3.1-flash-tts-preview", async () => {
  let capturedUrl = "";
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async (input) => {
      capturedUrl = String(input);
      return geminiAudioResponse(Buffer.from("pcm").toString("base64"));
    },
  });

  let done = false;
  sessionFactory(
    { apiKey: "AIza-1", voice: "Puck", model: "   " },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: () => {} },
  ).sendText("hi");
  await until(() => done, "done");
  assert.ok(capturedUrl.endsWith(`/models/${DEFAULT_GOOGLE_TTS_MODEL}:generateContent`));
});

test("falls back legacy languageCode:voiceName to Puck", async () => {
  let capturedVoice = "";
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async (_input, init) => {
      const body = JSON.parse(String(init?.body)) as {
        generationConfig: { speechConfig: { voiceConfig: { prebuiltVoiceConfig: { voiceName: string } } } };
      };
      capturedVoice = body.generationConfig.speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName;
      return geminiAudioResponse(Buffer.from("pcm").toString("base64"));
    },
  });

  let done = false;
  sessionFactory(
    { apiKey: "AIza-1", voice: "en-US:en-US-Neural2-D" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => (done = true), onError: () => {} },
  ).sendText("legacy voice");
  await until(() => done, "done");
  assert.equal(capturedVoice, "Puck");
});

test("rejects invalid model path segments before fetch", async () => {
  let fetched = false;
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => {
      fetched = true;
      return geminiAudioResponse(Buffer.from("pcm").toString("base64"));
    },
  });

  let error: string | null = null;
  sessionFactory(
    { apiKey: "k", voice: "Puck", model: "../secret" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "invalid model error");
  assert.equal(error, "provider-unavailable");
  assert.equal(fetched, false);
});

test("maps non-2xx to provider-unavailable without leaking response body", async () => {
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => new Response("SECRET-GOOGLE-BODY", { status: 500 }),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "http error");
  assert.equal(error, "provider-unavailable");
});

test("maps missing inlineData to provider-unavailable", async () => {
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => new Response(JSON.stringify({ candidates: [] }), { status: 200 }),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "missing inlineData error");
  assert.equal(error, "provider-unavailable");
});

test("rejects invalid base64 payload with provider-unavailable", async () => {
  const sessionFactory = createGoogleTtsSessionAt({
    fetchImpl: async () => geminiAudioResponse("not!valid@base64"),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "invalid base64 error");
  assert.equal(error, "provider-unavailable");
});

test("rejects oversized base64 payload with provider-unavailable", async () => {
  const sessionFactory = createGoogleTtsSessionAt({
    maxAudioBytes: 4,
    fetchImpl: async () => geminiAudioResponse(Buffer.from("12345678").toString("base64")),
  });
  let error: string | null = null;
  sessionFactory(
    { apiKey: "k", voice: "Puck" },
    { onReady: () => {}, onAudio: () => {}, onDone: () => {}, onError: (r) => (error = r) },
  ).sendText("hi");
  await until(() => error !== null, "oversized error");
  assert.equal(error, "provider-unavailable");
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

  const sessionFactory = createGoogleTtsSessionAt({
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
    { apiKey: "k", voice: "Puck" },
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
  session.sendText("stop");
  await fetchStarted;
  session.abort();
  await fetchSettled;
  await Promise.resolve();
  assert.equal(aborted, true);
  assert.equal(audioCount, 0);
  assert.equal(done, false);
  assert.equal(error, null);
});
