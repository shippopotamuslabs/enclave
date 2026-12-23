import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { WebSocketServer, type WebSocket } from "ws";
import {
  buildXaiTtsUrl,
  createXaiSessionAt,
  XAI_HANDSHAKE_TIMEOUT_MS,
  type XaiSessionEvents,
} from "./xaiClient";
import { until } from "./testUntil";

test("buildXaiTtsUrl matches the Android Mp3 media shape", () => {
  assert.equal(
    buildXaiTtsUrl("ara"),
    "wss://api.x.ai/v1/tts?language=auto&voice=ara&codec=mp3" +
      "&sample_rate=24000&bit_rate=128000&optimize_streaming_latency=1",
  );
  assert.match(buildXaiTtsUrl("a b"), /voice=a%20b/);
});

async function fakeXaiServer() {
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  const port = (wss.address() as { port: number }).port;
  const state = {
    socket: null as WebSocket | null,
    url: null as string | null,
    authorization: null as string | null,
    frames: [] as Record<string, unknown>[],
    closed: false,
  };
  wss.on("connection", (socket, req) => {
    state.socket = socket;
    state.url = req.url ?? null;
    const auth = req.headers.authorization;
    state.authorization = typeof auth === "string" ? auth : null;
    socket.on("message", (data) => {
      state.frames.push(JSON.parse(data.toString()) as Record<string, unknown>);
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
  return { state, close, url: `ws://127.0.0.1:${port}/v1/tts` };
}

function collectEvents() {
  const events: string[] = [];
  const audio: Buffer[] = [];
  const sink: XaiSessionEvents = {
    onReady: () => events.push("ready"),
    onAudio: (mp3) => {
      audio.push(mp3);
      events.push(`audio:${mp3.toString("utf8")}`);
    },
    onDone: () => events.push("done"),
    onError: (reason) => events.push(`error:${reason}`),
  };
  return { events, audio, sink };
}

test("sends Bearer auth, text.delta then text.done, forwards audio and done", async () => {
  const { state, close, url } = await fakeXaiServer();
  const { events, sink } = collectEvents();
  try {
    const session = createXaiSessionAt((voice) => `${url}?voice=${voice}&codec=mp3`)(
      { apiKey: "xai-secret", voice: "eve" },
      sink,
    );
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    assert.equal(state.authorization, "Bearer " + "xai-secret");
    assert.match(state.url ?? "", /voice=eve/);
    session.sendText("hello world");
    await until(() => state.frames.length === 2, "text frames");
    assert.deepEqual(state.frames, [
      { type: "text.delta", delta: "hello world" },
      { type: "text.done", delta: null },
    ]);
    state.socket?.send(
      JSON.stringify({
        type: "audio.delta",
        delta: Buffer.from("mp3-chunk-1").toString("base64"),
      }),
    );
    state.socket?.send(
      JSON.stringify({
        type: "audio.delta",
        delta: Buffer.from("mp3-chunk-2").toString("base64"),
      }),
    );
    await until(() => events.length === 3, "audio events");
    state.socket?.send(JSON.stringify({ type: "audio.done", trace_id: "t-1" }));
    await until(() => events.length === 4, "done event");
    assert.deepEqual(events, ["ready", "audio:mp3-chunk-1", "audio:mp3-chunk-2", "done"]);
  } finally {
    close();
  }
});

test("provider error maps to a stable reason without the provider message", async () => {
  const { state, close, url } = await fakeXaiServer();
  const { events, sink } = collectEvents();
  try {
    createXaiSessionAt((voice) => `${url}?voice=${voice}`)(
      { apiKey: "k", voice: "eve" },
      sink,
    );
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    state.socket?.send(
      JSON.stringify({ type: "error", message: "provider-secret-detail" }),
    );
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("handshake timeout constant is 10s and a never-completing handshake errors", async () => {
  assert.equal(XAI_HANDSHAKE_TIMEOUT_MS, 10_000);
  // HTTP server that accepts the TCP/upgrade request but never responds:
  // the ws handshake can never complete.
  const server = createServer(() => {
    // Deliberately never respond.
  });
  await new Promise<void>((resolve) => server.listen(0, resolve));
  const port = (server.address() as { port: number }).port;
  const { events, sink } = collectEvents();
  try {
    createXaiSessionAt((voice) => `ws://127.0.0.1:${port}/v1/tts?voice=${voice}`, {
      handshakeTimeoutMs: 100,
    })({ apiKey: "k", voice: "eve" }, sink);
    await until(() => events.length === 1, "handshake-timeout error");
    assert.deepEqual(events, ["error:provider-unavailable"]);
  } finally {
    server.closeAllConnections?.();
    server.close();
  }
});

test("an upstream frame over the 1 MiB maxPayload fails the session", async () => {
  const { state, close, url } = await fakeXaiServer();
  const { events, sink } = collectEvents();
  try {
    createXaiSessionAt((voice) => `${url}?voice=${voice}`)(
      { apiKey: "k", voice: "eve" },
      sink,
    );
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    state.socket?.send(Buffer.alloc(1_048_576 + 1, 0x61));
    await until(() => events.length === 2, "maxPayload error");
    assert.deepEqual(events, ["ready", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("abort closes the upstream and suppresses settlement", async () => {
  const { state, close, url } = await fakeXaiServer();
  const { events, sink } = collectEvents();
  try {
    const session = createXaiSessionAt((voice) => `${url}?voice=${voice}`)(
      { apiKey: "k", voice: "eve" },
      sink,
    );
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "ready");
    session.abort();
    await until(() => state.closed, "upstream close");
    state.socket?.send(JSON.stringify({ type: "audio.done" }));
    await new Promise((resolve) => setTimeout(resolve, 50));
    assert.deepEqual(events, ["ready"]);
  } finally {
    close();
  }
});
