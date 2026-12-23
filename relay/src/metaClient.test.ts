import { test } from "node:test";
import assert from "node:assert/strict";
import { WebSocketServer, type WebSocket } from "ws";
import {
  createMetaSessionAt,
  UPSTREAM_MAX_PAYLOAD_BYTES,
  type MetaSessionEvents,
} from "./metaClient";
// Ported from the Bloviate ASR relay suite (BLO-235) for ENC-1163:
// the Meta wire handling is unchanged, including Bloviate test data.
import { until } from "./testUntil";

/**
 * A scripted fake Meta realtime server: captures the handshake and
 * audio, and lets each test drive the event sequence.
 */
async function fakeMetaServer() {
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  const port = (wss.address() as { port: number }).port;
  const state = {
    socket: null as WebSocket | null,
    handshake: null as Record<string, unknown> | null,
    audioBytes: 0,
    gotEndStream: false,
  };
  wss.on("connection", (socket) => {
    state.socket = socket;
    socket.on("message", (data, isBinary) => {
      if (isBinary) {
        state.audioBytes += (data as Buffer).length;
        return;
      }
      const frame = JSON.parse(data.toString()) as Record<string, unknown>;
      if (frame.type === "endStream") {
        state.gotEndStream = true;
      } else if (state.handshake === null) {
        state.handshake = frame;
      }
    });
  });
  const close = () => {
    for (const client of wss.clients) {
      client.terminate();
    }
    wss.close();
  };
  return { state, close, url: `ws://127.0.0.1:${port}` };
}

function collectEvents() {
  const events: string[] = [];
  const sink: MetaSessionEvents = {
    onReady: (sessionId) => events.push(`ready:${sessionId}`),
    onPartial: (text) => events.push(`partial:${text}`),
    onFinal: (text) => events.push(`final:${text}`),
    onError: (reason) => events.push(`error:${reason}`),
  };
  return { events, sink };
}

test("handshake shape, pre-ack buffering, speechComplete final", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    const session = createMetaSessionAt(url)(
      { apiKey: "secret-key", keywords: ["Bloviate"] },
      sink,
    );
    session.sendAudio(Buffer.alloc(320)); // before ack: buffered
    await until(() => state.handshake !== null, "handshake");
    const handshake = state.handshake as Record<string, unknown>;
    assert.equal(
      (handshake.authorization as Record<string, unknown>).accessToken,
      "Bearer secret-key",
    );
    assert.equal(handshake.audioEncoding, "PCM_16KHZ");
    assert.equal(handshake.model, "muse-voice-transcribe-1.0");
    assert.equal(handshake.mode, "PUSH_TO_TALK");
    assert.deepEqual(handshake.keywords, ["Bloviate"]);
    assert.equal(state.audioBytes, 0); // nothing before the ack

    state.socket?.send(JSON.stringify({ sessionId: "sess-1" }));
    await until(() => events.length === 1, "ready event");
    assert.equal(state.audioBytes, 320); // flushed after the ack
    assert.deepEqual(events, ["ready:sess-1"]);

    state.socket?.send(
      JSON.stringify({ type: "transcript", transcript: "hello", final: false, audioProcessedMs: 100 }),
    );
    await until(() => events.length === 2, "partial event");
    session.sendAudio(Buffer.alloc(160));
    session.finish();
    await until(() => state.gotEndStream, "endStream");
    state.socket?.send(
      JSON.stringify({
        type: "speechComplete",
        transcript: "hello world",
        audioProcessedMs: 500,
        turnId: "t1",
      }),
    );
    await until(() => events.length === 3, "final event");
    state.socket?.close(1000);
    assert.deepEqual(events, ["ready:sess-1", "partial:hello", "final:hello world"]);
  } finally {
    close();
  }
});

test("policy close before any final maps to provider-invalid", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    createMetaSessionAt(url)({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    state.socket?.send(JSON.stringify({ sessionId: "sess-2" }));
    await until(() => events.length === 1, "ready event");
    state.socket?.close(1008);
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready:sess-2", "error:provider-invalid"]);
  } finally {
    close();
  }
});

test("clean close with no words is the empty-transcript outcome", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    const session = createMetaSessionAt(url)({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    state.socket?.send(JSON.stringify({ sessionId: "sess-3" }));
    await until(() => events.length === 1, "ready event");
    session.finish();
    await until(() => state.gotEndStream, "endStream");
    state.socket?.close(1000);
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready:sess-3", "error:empty-transcript"]);
  } finally {
    close();
  }
});

test("a partial is never promoted to the final when no completed transcript arrives", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    const session = createMetaSessionAt(url)({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    state.socket?.send(JSON.stringify({ sessionId: "sess-4" }));
    await until(() => events.length === 1, "ready event");
    state.socket?.send(
      JSON.stringify({ type: "transcript", transcript: "partial words", final: false, audioProcessedMs: 10 }),
    );
    await until(() => events.length === 2, "partial event");
    session.finish();
    await until(() => state.gotEndStream, "endStream");
    state.socket?.close(1000);
    await until(() => events.length === 3, "error event");
    // Partials are display-only (§6): speech that never completed is a
    // provider failure and the client falls back — the partial text is
    // not delivered as the transcript.
    assert.deepEqual(events, ["ready:sess-4", "partial:partial words", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("a provider that never acks fails the session at the ack timeout", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    createMetaSessionAt(url, { ackTimeoutMs: 100 })({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    await until(() => events.length === 1, "error event");
    assert.deepEqual(events, ["error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("upstream maxPayload is 1 MiB and an oversized frame fails the session", async () => {
  assert.equal(UPSTREAM_MAX_PAYLOAD_BYTES, 1_048_576);
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  try {
    createMetaSessionAt(url)({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    state.socket?.send(JSON.stringify({ sessionId: "sess-big" }));
    await until(() => events.length === 1, "ready event");
    state.socket?.send(Buffer.alloc(UPSTREAM_MAX_PAYLOAD_BYTES + 1, 0x61));
    await until(() => events.length === 2, "error event");
    assert.deepEqual(events, ["ready:sess-big", "error:provider-unavailable"]);
  } finally {
    close();
  }
});

test("settling a final closes the provider socket", async () => {
  const { state, close, url } = await fakeMetaServer();
  const { events, sink } = collectEvents();
  let serverSawClose = false;
  try {
    const session = createMetaSessionAt(url)({ apiKey: "k", keywords: [] }, sink);
    await until(() => state.socket !== null, "connection");
    state.socket?.on("close", () => {
      serverSawClose = true;
    });
    state.socket?.send(JSON.stringify({ sessionId: "sess-5" }));
    await until(() => events.length === 1, "ready event");
    session.finish();
    await until(() => state.gotEndStream, "endStream");
    state.socket?.send(
      JSON.stringify({ type: "speechComplete", transcript: "done", audioProcessedMs: 5, turnId: "t" }),
    );
    await until(() => events.length === 2, "final event");
    await until(() => serverSawClose, "provider socket close");
    assert.deepEqual(events, ["ready:sess-5", "final:done"]);
  } finally {
    close();
  }
});
