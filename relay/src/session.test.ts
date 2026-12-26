import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import WebSocket, { WebSocketServer } from "ws";
import { AuthError } from "./auth";
import { createMetaSessionAt } from "./metaClient";
import { handleClientSocket, type RelayMeter, type SessionDeps } from "./session";
import { until } from "./testUntil";
import type { TtsSessionFactory } from "./ttsTypes";
import {
  createInMemoryUsageLedgerRepository,
  type UsageLedgerRepository,
} from "../../functions/src/inference/usageLedger";
import { createUsageMeter } from "../../functions/src/inference/usageMeter";
import { buildXaiTtsUrl, createXaiSessionAt } from "./xaiClient";

const UID = "uid-1";
const SECRET_TRANSCRIPT = "SECRET-TRANSCRIPT-TEXT";

function periodKeyNow(): string {
  const d = new Date();
  return `m_${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

type MeterCall = { op: string; input: Record<string, unknown> };

function realMeter(repo: UsageLedgerRepository): RelayMeter {
  let seq = 0;
  return createUsageMeter({
    repo,
    getEntitlementDocs: async () => ({ override: { freeAccess: true } }),
    nowMs: () => Date.now(),
    newReservationId: () => `res-${++seq}`,
  });
}

function spyMeter(inner: RelayMeter, calls: MeterCall[]): RelayMeter {
  return {
    reserveCompute: async (input) => {
      calls.push({ op: "reserve", input: { ...input } });
      return inner.reserveCompute(input);
    },
    settleUsage: async (input) => {
      calls.push({ op: "settle", input: { ...(input as object) } });
      return inner.settleUsage(input);
    },
    releaseUsage: async (input) => {
      calls.push({ op: "release", input: { ...input } });
      return inner.releaseUsage(input);
    },
  };
}

// ---- Fake Meta upstream -------------------------------------------------

type MetaScript = "happy" | "failBeforeAck" | "failMidstream";

async function fakeMetaUpstream(opts: {
  script: MetaScript;
  probeReservedAtConnect?: () => Promise<number | null>;
}) {
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  const port = (wss.address() as { port: number }).port;
  const state = {
    connections: 0,
    handshake: null as Record<string, unknown> | null,
    audioBytes: 0,
    gotEndStream: false,
    closed: false,
    reservedAtConnect: null as number | null,
  };
  wss.on("connection", (socket) => {
    state.connections++;
    socket.on("close", () => {
      state.closed = true;
    });
    if (opts.script === "failBeforeAck") {
      socket.close(1011);
      return;
    }
    if (opts.probeReservedAtConnect) {
      void opts.probeReservedAtConnect().then((v) => {
        state.reservedAtConnect = v;
      });
    }
    let sentPartial = false;
    socket.on("message", (data, isBinary) => {
      if (isBinary) {
        state.audioBytes += (data as Buffer).length;
        if (!sentPartial) {
          sentPartial = true;
          socket.send(
            JSON.stringify({ type: "transcript", transcript: "hello par", final: false }),
          );
          if (opts.script === "failMidstream") {
            socket.close(1011);
          }
        }
        return;
      }
      const frame = JSON.parse(data.toString()) as Record<string, unknown>;
      if (frame.type === "endStream") {
        state.gotEndStream = true;
        socket.send(
          JSON.stringify({ type: "transcript", transcript: "hello final", final: true }),
        );
        socket.close(1000);
      } else if (state.handshake === null) {
        state.handshake = frame;
        socket.send(JSON.stringify({ sessionId: "up-stt-1" }));
      }
    });
  });
  const close = () => {
    for (const client of wss.clients) client.terminate();
    wss.close();
  };
  return { state, close, url: `ws://127.0.0.1:${port}` };
}

// ---- Fake xAI upstream --------------------------------------------------

type XaiScript = "happy" | "failBeforeAudio" | "stallAfterAudio" | "stallBeforeAudio";

async function fakeXaiUpstream(script: XaiScript) {
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  const port = (wss.address() as { port: number }).port;
  const state = {
    connections: 0,
    url: null as string | null,
    authorization: null as string | null,
    frames: [] as Record<string, unknown>[],
    closed: false,
  };
  const delta = (text: string) =>
    JSON.stringify({ type: "audio.delta", delta: Buffer.from(text).toString("base64") });
  wss.on("connection", (socket, req) => {
    state.connections++;
    state.url = req.url ?? null;
    const auth = req.headers.authorization;
    state.authorization = typeof auth === "string" ? auth : null;
    socket.on("close", () => {
      state.closed = true;
    });
    socket.on("message", (data) => {
      const frame = JSON.parse(data.toString()) as Record<string, unknown>;
      state.frames.push(frame);
      if (frame.type === "text.done") {
        if (script === "happy") {
          socket.send(delta("mp3-chunk-1"));
          socket.send(delta("mp3-chunk-2"));
          socket.send(JSON.stringify({ type: "audio.done", trace_id: "t-1" }));
        } else if (script === "failBeforeAudio") {
          socket.send(JSON.stringify({ type: "error", message: "SECRET-DETAIL" }));
        } else if (script === "stallBeforeAudio") {
          // Accept the text, send nothing back.
        } else {
          socket.send(delta("mp3-chunk-1"));
        }
      }
    });
  });
  const close = () => {
    for (const client of wss.clients) client.terminate();
    wss.close();
  };
  return { state, close, url: `ws://127.0.0.1:${port}` };
}

// ---- Relay harness ------------------------------------------------------

type RelayHarness = {
  url: string;
  logs: string[];
  meterCalls: MeterCall[];
  repo: UsageLedgerRepository;
  close: () => void;
};

async function startRelay(opts: {
  metaUrl: string;
  xaiUrl: string;
  repo?: UsageLedgerRepository;
  verifyAuth?: SessionDeps["verifyAuth"];
  assertEntitled?: SessionDeps["assertEntitled"];
  rateLimiter?: SessionDeps["rateLimiter"];
  loadVaultCredential?: SessionDeps["loadVaultCredential"];
  xaiFactory?: TtsSessionFactory;
  openaiTtsFactory?: TtsSessionFactory;
  googleTtsFactory?: TtsSessionFactory;
  maxSessionMs?: number;
}): Promise<RelayHarness> {
  const repo = opts.repo ?? createInMemoryUsageLedgerRepository();
  const meterCalls: MeterCall[] = [];
  const logs: string[] = [];
  const unusedTtsFactory: TtsSessionFactory = () => {
    throw new Error("unexpected TTS factory call in test");
  };
  const deps: SessionDeps = {
    verifyAuth:
      opts.verifyAuth ??
      (async (token) => {
        if (token !== "good-token") throw new AuthError("invalid-id-token");
        return { uid: UID };
      }),
    assertEntitled: opts.assertEntitled ?? (async () => {}),
    rateLimiter: opts.rateLimiter ?? { assertAndRecord: async () => {} },
    loadVaultCredential:
      opts.loadVaultCredential ?? (async () => ({ ok: false, reason: "credential_not_found" })),
    meter: spyMeter(realMeter(repo), meterCalls),
    getProvidedApiKey: (kind) =>
      kind === "stt" ? "provided-meta-key" : "provided-xai-key",
    metaFactory: createMetaSessionAt(opts.metaUrl),
    ttsFactories: {
      xai:
        opts.xaiFactory ??
        createXaiSessionAt((voice) =>
          buildXaiTtsUrl(voice).replace("wss://api.x.ai", opts.xaiUrl),
        ),
      openai: opts.openaiTtsFactory ?? unusedTtsFactory,
      google: opts.googleTtsFactory ?? unusedTtsFactory,
    },
    maxSessionMs: opts.maxSessionMs,
    defaultTtsVoice: "eve",
    log: (event, fields) => logs.push(JSON.stringify({ event, ...fields })),
  };
  const wss = new WebSocketServer({ port: 0 });
  await new Promise<void>((resolve) => wss.on("listening", resolve));
  wss.on("connection", (socket) => handleClientSocket(socket, deps));
  const port = (wss.address() as { port: number }).port;
  return {
    url: `ws://127.0.0.1:${port}`,
    logs,
    meterCalls,
    repo,
    close: () => {
      for (const client of wss.clients) client.terminate();
      wss.close();
    },
  };
}

function connectClient(url: string) {
  const socket = new WebSocket(url);
  const frames: Record<string, unknown>[] = [];
  const binary: Buffer[] = [];
  let closeCode: number | null = null;
  socket.on("message", (data, isBinary) => {
    if (isBinary) {
      binary.push(Buffer.from(data as Buffer));
    } else {
      frames.push(JSON.parse(data.toString()) as Record<string, unknown>);
    }
  });
  const closed = new Promise<void>((resolve) =>
    socket.on("close", (code) => {
      closeCode = code;
      resolve();
    }),
  );
  const opened = new Promise<void>((resolve) => socket.on("open", resolve));
  return {
    socket,
    frames,
    binary,
    opened,
    closed,
    get closeCode() {
      return closeCode;
    },
    sendJson: (value: unknown) => socket.send(JSON.stringify(value)),
    frameOfType: (type: string) => frames.find((f) => f.type === type),
  };
}

async function summaryOf(repo: UsageLedgerRepository) {
  return repo.getSummary(UID, periodKeyNow());
}

async function untilSummary(
  repo: UsageLedgerRepository,
  predicate: (s: Awaited<ReturnType<typeof summaryOf>>) => boolean,
  description: string,
) {
  let current = await summaryOf(repo);
  const deadline = Date.now() + 5_000;
  while (!predicate(current)) {
    if (Date.now() > deadline) throw new Error(`timed out waiting for: ${description}`);
    await new Promise((resolve) => setTimeout(resolve, 10));
    current = await summaryOf(repo);
  }
  return current;
}

// ---- Gate tests ---------------------------------------------------------

test("bad token: unauthenticated, no upstream connect, no ledger writes", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "stt", idToken: "bad-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), { type: "error", reason: "unauthenticated" });
    assert.equal(client.closeCode, 4401);
    assert.equal(meta.state.connections, 0);
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("entitlement denied: entitlement_required before upstream", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    assertEntitled: async () => {
      throw Object.assign(new Error("denied"), { code: "permission-denied" });
    },
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "entitlement_required",
    });
    assert.equal(client.closeCode, 4403);
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("rate limited at the shared bucket: rate_limited before upstream", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    rateLimiter: {
      assertAndRecord: async () => {
        throw Object.assign(new Error("slow down"), { code: "resource-exhausted" });
      },
    },
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "stt", idToken: "good-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), { type: "error", reason: "rate_limited" });
    assert.equal(client.closeCode, 4429);
    assert.equal(meta.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("vault miss (incl. provider mismatch): credential_not_found, no upstream, no ledger", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const seen: unknown[] = [];
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async (uid, credentialId, kind) => {
      seen.push([uid, credentialId, kind]);
      return { ok: false, reason: "credential_not_found" };
    },
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "stt",
      idToken: "good-token",
      credentialId: "cred-xai-under-stt",
    });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "credential_not_found",
    });
    assert.equal(client.closeCode, 4404);
    assert.deepEqual(seen, [[UID, "cred-xai-under-stt", "stt"]]);
    assert.equal(meta.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

// ---- STT tests ----------------------------------------------------------

test("BYOK STT: vault key at upstream, partial/final verbatim, zero ledger writes, no secrets in logs", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async () => ({
      ok: true,
      kind: "stt",
      provider: "meta",
      apiKey: "vault-meta-SECRET-KEY",
    }),
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "stt",
      idToken: "good-token",
      credentialId: "cred-1",
      keywords: ["Enclave"],
    });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    assert.equal(client.frameOfType("ready")?.kind, "stt");
    client.socket.send(Buffer.alloc(64_000));
    await until(() => client.frameOfType("partial") !== undefined, "partial frame");
    assert.deepEqual(client.frameOfType("partial"), { type: "partial", text: "hello par" });
    client.sendJson({ type: "finish" });
    await client.closed;
    assert.deepEqual(client.frameOfType("final"), { type: "final", text: "hello final" });
    assert.equal(client.closeCode, 1000);
    const handshake = meta.state.handshake as Record<string, unknown>;
    assert.equal(
      (handshake.authorization as Record<string, unknown>).accessToken,
      "Bearer " + "vault-meta-SECRET-KEY",
    );
    assert.deepEqual(handshake.keywords, ["Enclave"]);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
    const joinedLogs = relay.logs.join("\n");
    assert.ok(!joinedLogs.includes("vault-meta-SECRET-KEY"), "vault key leaked to logs");
    assert.ok(!joinedLogs.includes("hello par"), "transcript leaked to logs");
    assert.ok(!joinedLogs.includes("hello final"), "transcript leaked to logs");
    assert.ok(!joinedLogs.includes(SECRET_TRANSCRIPT));
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("Provided STT: reserve lands before upstream connect, settles by audio duration", async () => {
  const repo = createInMemoryUsageLedgerRepository();
  const meta = await fakeMetaUpstream({
    script: "happy",
    probeReservedAtConnect: async () =>
      (await summaryOf(repo))?.reservedComputeMicroUsd ?? null,
  });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url, repo });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "stt", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    await until(() => meta.state.reservedAtConnect !== null, "connect probe");
    assert.equal(meta.state.reservedAtConnect, 60_000);
    client.socket.send(Buffer.alloc(96_000)); // 3s of PCM16/16kHz
    await until(() => client.frameOfType("partial") !== undefined, "partial frame");
    client.sendJson({ type: "finish" });
    await client.closed;
    assert.deepEqual(client.frameOfType("final"), { type: "final", text: "hello final" });
    const summary = await untilSummary(
      repo,
      (s) => s?.settledComputeMicroUsd === 300 && s?.reservedComputeMicroUsd === 0,
      "settled summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 300);
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "settle"],
    );
    const entry = await repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.costMicroUsd, 300);
    assert.equal(entry?.status, "completed");
    assert.equal(entry?.note, "relay-stt");
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("Provided STT upstream failure before first byte: distinct error, hold released", async () => {
  const meta = await fakeMetaUpstream({ script: "failBeforeAck" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "stt", idToken: "good-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "provider-unavailable",
    });
    const summary = await untilSummary(
      relay.repo,
      (s) => s !== undefined && s.reservedComputeMicroUsd === 0,
      "released summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 0);
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "release"],
    );
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("Provided STT mid-session failure after partial: settles aborted by duration", async () => {
  const meta = await fakeMetaUpstream({ script: "failMidstream" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "stt", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    client.socket.send(Buffer.alloc(64_000)); // 2s
    await client.closed;
    assert.deepEqual(client.frameOfType("partial"), { type: "partial", text: "hello par" });
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "provider-unavailable",
    });
    await untilSummary(
      relay.repo,
      (s) => s?.settledComputeMicroUsd === 200 && s?.reservedComputeMicroUsd === 0,
      "aborted settle",
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.status, "aborted");
    assert.equal(entry?.costMicroUsd, 200);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

// ---- TTS tests ----------------------------------------------------------

test("Provided TTS: default voice URL, text frames upstream, MP3 chunks + done, fixed settle", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    assert.equal(client.frameOfType("ready")?.kind, "tts");
    assert.equal(client.frameOfType("ready")?.format, "mp3");
    assert.match(xai.state.url ?? "", /voice=eve/);
    assert.match(xai.state.url ?? "", /codec=mp3/);
    assert.match(xai.state.url ?? "", /bit_rate=128000/);
    assert.equal(xai.state.authorization, "Bearer " + "provided-xai-key");
    client.sendJson({ type: "text", text: "speak this aloud" });
    await client.closed;
    assert.equal(Buffer.concat(client.binary).toString("utf8"), "mp3-chunk-1mp3-chunk-2");
    assert.deepEqual(client.frameOfType("done"), { type: "done" });
    assert.equal(client.closeCode, 1000);
    assert.deepEqual(xai.state.frames, [
      { type: "text.delta", delta: "speak this aloud" },
      { type: "text.done", delta: null },
    ]);
    await untilSummary(
      relay.repo,
      (s) => s?.settledComputeMicroUsd === 15_000 && s?.reservedComputeMicroUsd === 0,
      "tts settle",
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.costMicroUsd, 15_000);
    assert.equal(entry?.status, "completed");
    assert.equal(entry?.note, "relay-tts");
    assert.ok(!relay.logs.join("\n").includes("speak this aloud"), "TTS text leaked to logs");
    assert.ok(!relay.logs.join("\n").includes("provided-xai-key"), "key leaked to logs");
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("BYOK TTS: vault xai key at upstream, requested voice, zero ledger writes", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const seen: unknown[] = [];
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async (uid, credentialId, kind) => {
      seen.push([uid, credentialId, kind]);
      return { ok: true, kind: "tts", provider: "xai", apiKey: "vault-xai-SECRET-KEY" };
    },
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "tts",
      idToken: "good-token",
      credentialId: "cred-9",
      voice: "ara",
    });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    assert.match(xai.state.url ?? "", /voice=ara/);
    assert.equal(xai.state.authorization, "Bearer " + "vault-xai-SECRET-KEY");
    client.sendJson({ type: "text", text: "hello", voice: "ara" });
    await client.closed;
    assert.deepEqual(client.frameOfType("done"), { type: "done" });
    assert.deepEqual(seen, [[UID, "cred-9", "tts"]]);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
    assert.ok(!relay.logs.join("\n").includes("vault-xai-SECRET-KEY"));
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("Provided TTS failure after text sent, before first audio byte: settles aborted (text counts as flowed), provider detail not leaked", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("failBeforeAudio");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    client.sendJson({ type: "text", text: "never heard" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "provider-unavailable",
    });
    assert.equal(client.binary.length, 0);
    const summary = await untilSummary(
      relay.repo,
      (s) => s?.settledComputeMicroUsd === 15_000 && s?.reservedComputeMicroUsd === 0,
      "aborted summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 15_000);
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "settle"],
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.status, "aborted");
    assert.equal(entry?.costMicroUsd, 15_000);
    assert.ok(!relay.logs.join("\n").includes("SECRET-DETAIL"));
    assert.ok(!relay.logs.join("\n").includes("never heard"));
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("TTS cancel after ready aborts upstream immediately, no done, hold released", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("stallAfterAudio");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    client.sendJson({ type: "cancel" });
    await client.closed;
    await until(() => xai.state.closed, "upstream abort");
    assert.equal(client.frameOfType("done"), undefined);
    const summary = await untilSummary(
      relay.repo,
      (s) => s !== undefined && s.reservedComputeMicroUsd === 0,
      "released summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 0);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("TTS cancel after audio flowed settles aborted at the fixed charge", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("stallAfterAudio");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    client.sendJson({ type: "text", text: "partial speech" });
    await until(() => client.binary.length === 1, "first audio chunk");
    client.sendJson({ type: "cancel" });
    await client.closed;
    await until(() => xai.state.closed, "upstream abort");
    assert.equal(client.frameOfType("done"), undefined);
    await untilSummary(
      relay.repo,
      (s) => s?.settledComputeMicroUsd === 15_000 && s?.reservedComputeMicroUsd === 0,
      "aborted settle",
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.status, "aborted");
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("TTS cancel after text sent upstream, before first audio: settles aborted at fixed charge, not release", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("stallBeforeAudio");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await until(() => client.frameOfType("ready") !== undefined, "ready frame");
    client.sendJson({ type: "text", text: "cancel after this is sent" });
    // Wait until the text actually reached the upstream (text.sent),
    // while it has produced no audio yet.
    await until(() => xai.state.frames.length === 2, "text frames upstream");
    client.sendJson({ type: "cancel" });
    await client.closed;
    await until(() => xai.state.closed, "upstream abort");
    assert.equal(client.frameOfType("done"), undefined);
    assert.equal(client.binary.length, 0);
    await untilSummary(
      relay.repo,
      (s) => s?.settledComputeMicroUsd === 15_000 && s?.reservedComputeMicroUsd === 0,
      "aborted settle 15000",
    );
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "settle"],
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry?.status, "aborted");
    assert.equal(entry?.costMicroUsd, 15_000);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

// ---- Absolute session cap / handshake-timeout tests ---------------------

test("starting-phase session hits the absolute session cap: error frame, hold released", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: "ws://127.0.0.1:1",
    maxSessionMs: 75,
    // Upstream factory that never becomes ready: session stays in
    // "starting" phase, where the old streaming-only cap never fired.
    xaiFactory: () => ({ sendText: () => {}, abort: () => {} }),
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "provider-unavailable",
    });
    assert.equal(client.frameOfType("ready"), undefined);
    const summary = await untilSummary(
      relay.repo,
      (s) => s !== undefined && s.reservedComputeMicroUsd === 0,
      "released summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 0);
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "release"],
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry, undefined);
  } finally {
    relay.close();
    meta.close();
  }
});

test("xAI handshake that never completes errors within timeout and releases the Provided hold", async () => {
  // HTTP server that never answers the upgrade: handshake never completes.
  const hang = createServer(() => {});
  await new Promise<void>((resolve) => hang.listen(0, resolve));
  const hangPort = (hang.address() as { port: number }).port;
  const meta = await fakeMetaUpstream({ script: "happy" });
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: "ws://127.0.0.1:1",
    xaiFactory: createXaiSessionAt(() => `ws://127.0.0.1:${hangPort}/v1/tts`, {
      handshakeTimeoutMs: 100,
    }),
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({ type: "start", kind: "tts", idToken: "good-token" });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "provider-unavailable",
    });
    assert.equal(client.closeCode, 1011);
    const summary = await untilSummary(
      relay.repo,
      (s) => s !== undefined && s.reservedComputeMicroUsd === 0,
      "released summary",
    );
    assert.equal(summary?.settledComputeMicroUsd, 0);
    assert.deepEqual(
      relay.meterCalls.map((c) => c.op),
      ["reserve", "release"],
    );
    const entry = await relay.repo.getEntry(UID, periodKeyNow(), "res-1");
    assert.equal(entry, undefined);
  } finally {
    relay.close();
    meta.close();
    hang.closeAllConnections?.();
    hang.close();
  }
});

test("BYOK TTS routes OpenAI from vault credential with mp3 format and zero ledger writes", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  let openAiArgs: { apiKey: string; voice: string; model?: string } | null = null;

  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async () => ({
      ok: true,
      kind: "tts",
      provider: "openai",
      apiKey: "vault-openai-SECRET",
    }),
    openaiTtsFactory: (args, events) => {
      openAiArgs = args;
      queueMicrotask(() => events.onReady("mp3"));
      return {
        sendText: () => {
          events.onAudio(Buffer.from("openai-mp3-1"));
          events.onAudio(Buffer.from("openai-mp3-2"));
          events.onDone();
        },
        abort: () => {},
      };
    },
  });

  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "tts",
      idToken: "good-token",
      credentialId: "cred-openai",
      voice: "nova",
      model: "gpt-4o-mini-tts",
    });
    await until(() => client.frameOfType("ready") !== undefined, "openai ready");
    assert.equal(client.frameOfType("ready")?.format, "mp3");
    client.sendJson({ type: "text", text: "speak openai" });
    await client.closed;
    assert.deepEqual(client.frameOfType("done"), { type: "done" });
    assert.equal(Buffer.concat(client.binary).toString("utf8"), "openai-mp3-1openai-mp3-2");
    assert.deepEqual(openAiArgs, {
      apiKey: "vault-openai-SECRET",
      voice: "nova",
      model: "gpt-4o-mini-tts",
    });
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
    assert.ok(!relay.logs.join("\n").includes("vault-openai-SECRET"));
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("BYOK TTS routes Google from vault credential with pcm16_24k format and zero ledger writes", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  let googleArgs: { apiKey: string; voice: string; model?: string } | null = null;

  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async () => ({
      ok: true,
      kind: "tts",
      provider: "google",
      apiKey: "vault-google-SECRET",
    }),
    googleTtsFactory: (args, events) => {
      googleArgs = args;
      queueMicrotask(() => events.onReady("pcm16_24k"));
      return {
        sendText: () => {
          events.onAudio(Buffer.from("google-pcm-1"));
          events.onAudio(Buffer.from("google-pcm-2"));
          events.onDone();
        },
        abort: () => {},
      };
    },
  });

  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "tts",
      idToken: "good-token",
      credentialId: "cred-google",
      voice: "Kore",
      model: "gemini-3.1-flash-tts-preview",
    });
    await until(() => client.frameOfType("ready") !== undefined, "google ready");
    assert.equal(client.frameOfType("ready")?.format, "pcm16_24k");
    client.sendJson({ type: "text", text: "speak google" });
    await client.closed;
    assert.deepEqual(client.frameOfType("done"), { type: "done" });
    assert.equal(Buffer.concat(client.binary).toString("utf8"), "google-pcm-1google-pcm-2");
    assert.deepEqual(googleArgs, {
      apiKey: "vault-google-SECRET",
      voice: "Kore",
      model: "gemini-3.1-flash-tts-preview",
    });
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
    assert.ok(!relay.logs.join("\n").includes("vault-google-SECRET"));
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("BYOK OpenAI and Google TTS fail closed when voice is omitted instead of sending xAI default", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async (_uid, id) =>
      id === "cred-openai"
        ? { ok: true, kind: "tts", provider: "openai", apiKey: "vault-openai-SECRET" }
        : { ok: true, kind: "tts", provider: "google", apiKey: "vault-google-SECRET" },
  });
  try {
    for (const credentialId of ["cred-openai", "cred-google"]) {
      const client = connectClient(relay.url);
      await client.opened;
      client.sendJson({
        type: "start",
        kind: "tts",
        idToken: "good-token",
        credentialId,
      });
      await client.closed;
      assert.deepEqual(client.frameOfType("error"), { type: "error", reason: "protocol" });
      assert.equal(client.closeCode, 4400);
    }
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("Provided TTS refuses requests carrying model or non-default voice (no OpenAI/Google on Enclave keys)", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({ metaUrl: meta.url, xaiUrl: xai.url });
  try {
    for (const payload of [
      { type: "start", kind: "tts", idToken: "good-token", voice: "alloy" },
      { type: "start", kind: "tts", idToken: "good-token", voice: "Puck" },
      { type: "start", kind: "tts", idToken: "good-token", model: "tts-1" },
      { type: "start", kind: "tts", idToken: "good-token", model: "gemini-3.1-flash-tts-preview" },
    ]) {
      const client = connectClient(relay.url);
      await client.opened;
      client.sendJson(payload);
      await client.closed;
      assert.deepEqual(client.frameOfType("error"), {
        type: "error",
        reason: "provider-not-provided",
      });
      assert.equal(client.closeCode, 4403);
    }
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});

test("BYOK TTS fails closed with unsupported_provider on unservable credential", async () => {
  const meta = await fakeMetaUpstream({ script: "happy" });
  const xai = await fakeXaiUpstream("happy");
  const relay = await startRelay({
    metaUrl: meta.url,
    xaiUrl: xai.url,
    loadVaultCredential: async () => ({ ok: false, reason: "unsupported_provider" }),
  });
  try {
    const client = connectClient(relay.url);
    await client.opened;
    client.sendJson({
      type: "start",
      kind: "tts",
      idToken: "good-token",
      credentialId: "cred-anthropic",
    });
    await client.closed;
    assert.deepEqual(client.frameOfType("error"), {
      type: "error",
      reason: "unsupported_provider",
    });
    assert.equal(client.closeCode, 4400);
    assert.equal(xai.state.connections, 0);
    assert.deepEqual(relay.meterCalls, []);
    assert.equal(await summaryOf(relay.repo), undefined);
  } finally {
    relay.close();
    meta.close();
    xai.close();
  }
});
