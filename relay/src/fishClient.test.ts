import { test } from "node:test";
import assert from "node:assert/strict";
import { WebSocketServer, type WebSocket } from "ws";
import {
  buildFishStartEvent,
  createFishSessionAt,
  decodeFishFrame,
  encodeFishFrame,
  FISH_DEFAULT_VOICE_REFERENCE_ID,
  FISH_HANDSHAKE_TIMEOUT_MS,
  FISH_TTS_MODEL,
  FISH_TTS_SAMPLE_RATE,
  FISH_TTS_WS_URL,
  type FishSessionEvents,
} from "./fishClient";
import { until } from "./testUntil";

test("Fish wire constants pin endpoint, model, and the Sarah reference voice", () => {
  assert.equal(FISH_TTS_WS_URL, "wss://api.fish.audio/v1/tts/live");
  assert.equal(FISH_TTS_MODEL, "s3-pro");
  assert.equal(FISH_DEFAULT_VOICE_REFERENCE_ID, "933563129e564b19a115bedd57b7406a");
  assert.equal(FISH_TTS_SAMPLE_RATE, 24_000);
  assert.equal(FISH_HANDSHAKE_TIMEOUT_MS, 10_000);
  assert.deepEqual(buildFishStartEvent(), {
    event: "start",
    request: {
      text: "",
      format: "mp3",
      sample_rate: 24_000,
      mp3_bitrate: 128,
      reference_id: ["933563129e564b19a115bedd57b7406a"],
    },
  });
});

test("msgpack codec round-trips the frame shapes Fish uses", () => {
  const frame = {
    event: "start",
    request: {
      text: "",
      format: "mp3",
      sample_rate: 24_000,
      reference_id: ["933563129e564b19a115bedd57b7406a"],
    },
  };
  assert.deepEqual(decodeFishFrame(encodeFishFrame(frame)), frame);
  const audio = decodeFishFrame(
    encodeFishFrame({ event: "audio", audio: Buffer.from("mp3-bytes") }),
  ) as Record<string, unknown>;
  assert.equal(audio.event, "audio");
  assert.deepEqual(audio.audio, Buffer.from("mp3-bytes"));
  assert.deepEqual(decodeFishFrame(encodeFishFrame({ event: "stop" })), { event: "stop" });
});

async function fakeFishServer() {
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  const port = (wss.address() as { port: number }).port;
  const state = {
    socket: null as WebSocket | null,
    url: null as string | null,
    authorization: null as string | null,
    model: null as string | null,
    frames: [] as Record<string, unknown>[],
    closed: false,
  };
  wss.on("connection", (socket, req) => {
    state.socket = socket;
    state.url = req.url ?? null;
    const auth = req.headers.authorization;
    state.authorization = typeof auth === "string" ? auth : null;
    const model = req.headers.model;
    state.model = typeof model === "string" ? model : null;
    socket.on("message", (data) => {
      state.frames.push(decodeFishFrame(Buffer.from(data as Buffer)) as Record<string, unknown>);
    });
    socket.on("close", () => {
      state.closed = true;
    });
  });
  const close = () => {
    for (const client of wss.clients) {
      client.terminate();
    }
    wss.close();
  };
  return { state, close, url: `ws://127.0.0.1:${port}/v1/tts/live` };
}

function collectEvents() {
  const events: string[] = [];
  const audio: Buffer[] = [];
  const sink: FishSessionEvents = {
    onReady: (format) => events.push(`ready:${format ?? "mp3"}`),
    onAudio: (mp3) => {
      audio.push(mp3);
      events.push(`audio:${mp3.toString("utf8")}`);
    },
    onDone: () => events.push("done"),
    onError: (reason) => events.push(`error:${reason}`),
  };
  return { events, audio, sink };
}

test("sends Bearer auth, model header, start with Sarah reference_id, text then stop; forwards audio and finish", async () => {
  const { state, close, url } = await fakeFishServer();
  const { events, sink } = collectEvents();
  try {
    // A legacy voice/model passed in by the caller must not leak upstream.
    const session = createFishSessionAt(url)({ apiKey: "fish-secret", voice: "eve" }, sink);
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    assert.equal(state.authorization, "Bearer " + "fish-secret");
    assert.equal(state.model, "s3-pro");
    assert.equal(state.url, "/v1/tts/live");
    await until(() => state.frames.length === 1, "start frame");
    assert.deepEqual(state.frames[0], {
      event: "start",
      request: {
        text: "",
        format: "mp3",
        sample_rate: 24_000,
        mp3_bitrate: 128,
        reference_id: ["933563129e564b19a115bedd57b7406a"],
      },
    });
    session.sendText("hello world");
    await until(() => state.frames.length === 3, "text and stop frames");
    assert.deepEqual(state.frames[1], { event: "text", text: "hello world" });
    assert.deepEqual(state.frames[2], { event: "stop" });
    state.socket?.send(encodeFishFrame({ event: "audio", audio: Buffer.from("mp3-chunk-1") }));
    state.socket?.send(encodeFishFrame({ event: "audio", audio: Buffer.from("mp3-chunk-2") }));
    await until(() => events.length === 3, "audio events");
    state.socket?.send(encodeFishFrame({ event: "finish", reason: "stop" }));
    await until(() => events.length === 4, "done event");
    assert.deepEqual(events, ["ready:mp3", "audio:mp3-chunk-1", "audio:mp3-chunk-2", "done"]);
  } finally {
    close();
  }
});

test("provider error event maps to a stable reason without the provider message", async () => {
  const { state, close, url } = await fakeFishServer();
  const { events, sink } = collectEvents();
  try {
    createFishSessionAt(url)({ apiKey: "k", voice: "eve" }, sink);
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    state.socket?.send(encodeFishFrame({ event: "error", error: "provider-secret-detail" }));
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready:mp3", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("finish with reason error maps to a stable reason", async () => {
  const { state, close, url } = await fakeFishServer();
  const { events, sink } = collectEvents();
  try {
    createFishSessionAt(url)({ apiKey: "k", voice: "eve" }, sink);
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    state.socket?.send(encodeFishFrame({ event: "finish", reason: "error" }));
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready:mp3", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("abort closes the upstream and suppresses settlement", async () => {
  const { state, close, url } = await fakeFishServer();
  const { events, sink } = collectEvents();
  try {
    const session = createFishSessionAt(url)({ apiKey: "k", voice: "eve" }, sink);
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    session.abort();
    await until(() => state.closed, "upstream close");
    state.socket?.send(encodeFishFrame({ event: "finish", reason: "stop" }));
    await new Promise((resolve) => setTimeout(resolve, 50));
    assert.deepEqual(events, ["ready:mp3"]);
  } finally {
    close();
  }
});
