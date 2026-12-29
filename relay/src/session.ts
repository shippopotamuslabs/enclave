/**
 * One relayed speech session (ENC-1163): verifies the caller, takes
 * the `start` frame, resolves the key branch, reserves (Provided
 * only), then pipes the client to the kind's upstream.
 *
 * Gate order, all BEFORE any upstream socket opens:
 * revocation-checked ID token → entitlement (functions'
 * assertEntitled semantics) → shared `inferenceProxy` rate-limit
 * bucket → key resolution (vault unwrap for BYOK; server secret
 * presence for Provided) → ledger reserve (Provided only).
 *
 * Guarantees the client contract relies on:
 * - The BYOK branch performs zero ledger writes; the Provided branch
 *   reserves before the provider socket opens, so a rejected reserve
 *   means no provider work happened and no charge accrued.
 * - Partials and TTS text flow through verbatim and are never stored
 *   or logged. Logs carry reason codes, durations and byte counts.
 * - A client cancel/disconnect aborts the upstream immediately and
 *   produces no final/done frame.
 * - Metering settlement (Provided only): success settles; a failure
 *   before the first transcript/audio byte (or, for TTS, before any
 *   text was sent upstream) releases the hold; a failure after bytes
 *   flowed — or after TTS text was sent upstream — settles with
 *   outcome `aborted` — the upstream already metered what was
 *   delivered (the providedTts rule). Settlement happens exactly
 *   once per session.
 * - Every failure reaches the client as one `error` frame with a
 *   stable reason code, followed by a close.
 */
import { randomUUID } from "node:crypto";
import type WebSocket from "ws";
import type { UsageMeter } from "../../functions/src/inference/usageMeter";
import { AuthError, type VerifyAuth } from "./auth";
import { exceedsBackpressureHighWater } from "./backpressure";
import type { MetaSession, MetaSessionFactory } from "./metaClient";
import { FISH_DEFAULT_VOICE_REFERENCE_ID } from "./fishClient";
import {
  FISH_TTS_RESERVE_MICRO_USD,
  STT_LEDGER_NOTE,
  STT_RESERVE_MICRO_USD,
  TTS_LEDGER_NOTE,
  fishProvidedTtsCostMicroUsd,
  sttCostMicroUsd,
} from "./metering";
import {
  CloseCode,
  encodeRelayFrame,
  MAX_AUDIO_BYTES,
  parseClientFrame,
  type ClientFrame,
  type RelayFrame,
  type SpeechKind,
} from "./protocol";
import type { RelayTtsProvider, TtsSession, TtsSessionFactory } from "./ttsTypes";
import type { LoadVaultCredential } from "./vault";

/** The client must send `start` within this window after connecting. */
const START_FRAME_TIMEOUT_MS = 10_000;
/** Hard session cap; force-finishes STT / fails TTS past it. */
const MAX_SESSION_MS = 11 * 60_000;
/** STT audio buffered before the provider session exists (~5s PCM16). */
const MAX_PENDING_AUDIO_BYTES = 160_000;
// STT total budget (MAX_AUDIO_BYTES) lives in protocol.ts, derived from
// MAX_AUDIO_SECONDS at PCM16 bytes-per-second — the same constant the
// STT reserve in metering.ts is computed from.
const HEARTBEAT_INTERVAL_MS = 30_000;

export type SessionLog = (event: string, fields?: Record<string, unknown>) => void;

/** The UsageMeter slice the relay drives (Provided branch only). */
export type RelayMeter = Pick<
  UsageMeter,
  "reserveCompute" | "settleUsage" | "releaseUsage"
>;

export type SessionDeps = {
  verifyAuth: VerifyAuth;
  /** Throws a permission-denied-coded error when not entitled. */
  assertEntitled: (uid: string) => Promise<void>;
  /** Throws a resource-exhausted-coded error at the shared bucket cap. */
  rateLimiter: { assertAndRecord: (uid: string, nowMs: number) => Promise<void> };
  loadVaultCredential: LoadVaultCredential;
  meter: RelayMeter;
  getProvidedApiKey: (kind: SpeechKind) => string | undefined;
  metaFactory: MetaSessionFactory;
  ttsFactories: Record<RelayTtsProvider, TtsSessionFactory>;
  /**
   * BYOK xAI voice when a vault session names none ("eve"). Provided
   * sessions never use it: they always run the fixed Fish voice.
   */
  defaultTtsVoice: string;
  log: SessionLog;
  now?: () => number;
  /** Test seam: the production default is MAX_AUDIO_BYTES. */
  maxAudioBytes?: number;
  /** Test seam: the production default is MAX_SESSION_MS (11 minutes). */
  maxSessionMs?: number;
};

type Phase = "awaiting-start" | "starting" | "streaming" | "finishing" | "closed";

type Reservation = { reservationId: string; periodKey: string };

function errorCode(err: unknown): string | undefined {
  const code = (err as { code?: unknown } | null)?.code;
  return typeof code === "string" ? code : undefined;
}

export function handleClientSocket(socket: WebSocket, deps: SessionDeps): void {
  const now = deps.now ?? Date.now;
  const startedAt = now();
  let phase: Phase = "awaiting-start";
  let kind: SpeechKind | null = null;
  let branch: "byok" | "provided" | null = null;
  let upstream: MetaSession | TtsSession | null = null;
  let pendingAudio: Buffer[] = [];
  let pendingBytes = 0;
  let audioBytes = 0;
  let finishRequested = false;
  let alive = true;
  let reservation: Reservation | null = null;
  let meterClosed = false;
  let transcriptFlowed = false;
  let audioFlowed = false;
  let ttsTextSent = false;
  let providedTtsUtf8Bytes = 0;
  let openedTtsVoice: string | null = null;
  let pendingText: { text: string; voice?: string } | null = null;

  const heartbeat = setInterval(() => {
    if (!alive) {
      terminate(() => {
        upstream?.abort();
        settleMeterOnAbort();
        try {
          socket.terminate();
        } catch {
          // Already gone.
        }
      });
      return;
    }
    alive = false;
    try {
      socket.ping();
    } catch {
      // Socket already closing.
    }
  }, HEARTBEAT_INTERVAL_MS);
  socket.on("pong", () => {
    alive = true;
  });

  const startTimer = setTimeout(() => {
    fail("protocol-timeout", CloseCode.BAD_REQUEST);
  }, START_FRAME_TIMEOUT_MS);

  // Absolute cap in ANY phase (awaiting-start/starting included): a
  // hung gate or upstream handshake must not pin the socket and any
  // ledger hold past MAX_SESSION_MS. Only a live streaming STT turn
  // is force-finished instead of failed.
  const sessionTimer = setTimeout(() => {
    if (phase === "closed") return;
    if (kind === "stt" && phase === "streaming" && upstream) {
      phase = "finishing";
      (upstream as MetaSession).finish();
    } else {
      fail("provider-unavailable", CloseCode.INTERNAL);
    }
  }, deps.maxSessionMs ?? MAX_SESSION_MS);

  const isClosed = () => phase === "closed";

  function cleanup() {
    clearTimeout(startTimer);
    clearTimeout(sessionTimer);
    clearInterval(heartbeat);
  }

  function send(frame: RelayFrame) {
    if (socket.readyState === socket.OPEN) {
      socket.send(encodeRelayFrame(frame));
    }
  }

  function closeSocket(code: number) {
    try {
      socket.close(code);
    } catch {
      // Already closing.
    }
  }

  function terminate(effect: () => void) {
    if (phase === "closed") return;
    phase = "closed";
    cleanup();
    effect();
  }

  function flowed(): boolean {
    // TTS text already sent upstream counts as flowed: the upstream
    // may meter on text receipt, so a cancel after text-sent (before
    // the first audio.delta) settles aborted, never releases.
    return transcriptFlowed || audioFlowed || audioBytes > 0 || ttsTextSent;
  }

  /** Exactly-once Provided settlement; BYOK never reaches the ledger. */
  function settleMeter(
    mode: "completed" | "aborted" | "release",
    actualMicroUsd?: number,
  ): void {
    if (meterClosed || !reservation) {
      meterClosed = true;
      return;
    }
    meterClosed = true;
    const target = reservation;
    const run =
      mode === "release"
        ? deps.meter.releaseUsage({
            uid: meterUid,
            periodKey: target.periodKey,
            reservationId: target.reservationId,
          })
        : deps.meter.settleUsage({
            uid: meterUid,
            periodKey: target.periodKey,
            reservationId: target.reservationId,
            actualMicroUsd,
            outcome: mode,
          });
    void run.catch(() => {
      deps.log("session.meter-error", {
        kind,
        reason: mode === "release" ? "release-failed" : "settle-failed",
      });
    });
  }

  /** Provided TTS settle: UTF-8 bytes actually sent, at the Fish rate. */
  function providedTtsSettleCost(): number {
    return fishProvidedTtsCostMicroUsd(providedTtsUtf8Bytes);
  }

  function settleMeterOnAbort(): void {
    if (!reservation) return;
    if (flowed()) {
      settleMeter("aborted", kind === "stt" ? sttCostMicroUsd(audioBytes) : providedTtsSettleCost());
    } else {
      settleMeter("release");
    }
  }

  let meterUid = "";

  function fail(reason: string, closeCode: number) {
    terminate(() => {
      deps.log("session.error", {
        kind,
        branch,
        reason,
        durationMs: now() - startedAt,
        audioBytes,
      });
      send({ type: "error", reason });
      upstream?.abort();
      // Provider failures settle after flow, release before it; gate
      // failures precede any reservation and settleMeter no-ops.
      settleMeterOnAbort();
      closeSocket(closeCode);
    });
  }

  function completeStt(finalText: string) {
    terminate(() => {
      deps.log("session.final", {
        kind,
        branch,
        durationMs: now() - startedAt,
        audioBytes,
      });
      settleMeter("completed", sttCostMicroUsd(audioBytes));
      send({ type: "final", text: finalText });
      closeSocket(CloseCode.NORMAL);
    });
  }

  function completeTts() {
    terminate(() => {
      deps.log("session.done", {
        kind,
        branch,
        durationMs: now() - startedAt,
        audioBytes,
      });
      settleMeter("completed", providedTtsSettleCost());
      send({ type: "done" });
      closeSocket(CloseCode.NORMAL);
    });
  }

  function discard() {
    terminate(() => {
      deps.log("session.cancelled", {
        kind,
        branch,
        durationMs: now() - startedAt,
        audioBytes,
      });
      upstream?.abort();
      settleMeterOnAbort();
      closeSocket(CloseCode.NORMAL);
    });
  }

  async function onStart(frame: Extract<ClientFrame, { type: "start" }>) {
    phase = "starting";
    kind = frame.kind;
    let uid: string;
    try {
      uid = (await deps.verifyAuth(frame.idToken)).uid;
    } catch (err) {
      if (err instanceof AuthError) {
        fail("unauthenticated", CloseCode.UNAUTHENTICATED);
      } else {
        fail("internal", CloseCode.INTERNAL);
      }
      return;
    }
    if (isClosed()) return;
    try {
      await deps.assertEntitled(uid);
    } catch (err) {
      if (errorCode(err) === "permission-denied") {
        fail("entitlement_required", CloseCode.ENTITLEMENT_REQUIRED);
      } else {
        fail("internal", CloseCode.INTERNAL);
      }
      return;
    }
    if (isClosed()) return;
    try {
      await deps.rateLimiter.assertAndRecord(uid, now());
    } catch (err) {
      if (errorCode(err) === "resource-exhausted") {
        fail("rate_limited", CloseCode.RATE_LIMITED);
      } else {
        fail("internal", CloseCode.INTERNAL);
      }
      return;
    }
    if (isClosed()) return;

    // Key resolution: vault branch loads + unwraps in-process and
    // resolves the provider from the credential record itself; the
    // Provided branch always runs Fish on the server secret (ENC-1295).
    // Neither key is logged.
    let apiKey: string | undefined;
    let resolvedTtsProvider: RelayTtsProvider = "fish";
    if (frame.credentialId !== undefined) {
      branch = "byok";
      try {
        const result = await deps.loadVaultCredential(uid, frame.credentialId, frame.kind);
        if (!result.ok) {
          const closeCode =
            result.reason === "unsupported_provider"
              ? CloseCode.BAD_REQUEST
              : CloseCode.CREDENTIAL_NOT_FOUND;
          fail(result.reason, closeCode);
          return;
        }
        if (result.kind !== frame.kind) {
          fail("credential_not_found", CloseCode.CREDENTIAL_NOT_FOUND);
          return;
        }
        apiKey = result.apiKey;
        if (result.kind === "tts") {
          resolvedTtsProvider = result.provider;
        }
      } catch {
        fail("internal", CloseCode.INTERNAL);
        return;
      }
    } else {
      branch = "provided";
      // Provided TTS is strictly Fish S3 Pro on the fixed Sarah voice.
      // Any client-suggested provider, voice, or model is ignored (never
      // honored, never an error): legacy clients that still send an xAI
      // voice slug keep working, and the relay alone chooses the
      // provider. OpenAI and Google are never provided on Enclave keys.
      resolvedTtsProvider = "fish";
      apiKey = deps.getProvidedApiKey(frame.kind);
      if (!apiKey) {
        fail("cloud-unconfigured", CloseCode.UNCONFIGURED);
        return;
      }
    }
    if (isClosed()) return;

    if (branch === "provided") {
      meterUid = uid;
      let result: Awaited<ReturnType<RelayMeter["reserveCompute"]>>;
      try {
        result = await deps.meter.reserveCompute({
          uid,
          note: frame.kind === "stt" ? STT_LEDGER_NOTE : TTS_LEDGER_NOTE,
          estimatedMicroUsd:
            frame.kind === "stt" ? STT_RESERVE_MICRO_USD : FISH_TTS_RESERVE_MICRO_USD,
        });
      } catch {
        fail("internal", CloseCode.INTERNAL);
        return;
      }
      if (!result.ok) {
        fail("allowance_exhausted", CloseCode.ALLOWANCE_EXHAUSTED);
        return;
      }
      reservation = {
        reservationId: result.reservationId,
        periodKey: result.period.periodKey,
      };
    }
    if (isClosed()) {
      settleMeterOnAbort();
      return;
    }
    deps.log("session.started", { kind, branch });

    if (frame.kind === "stt") {
      openStt(apiKey, frame.keywords);
    } else {
      openTts(resolvedTtsProvider, apiKey, frame.voice, frame.model);
    }
  }

  function openStt(apiKey: string, keywords: string[]) {
    const meta = deps.metaFactory(
      { apiKey, keywords },
      {
        onReady: (sessionId) => {
          if (phase === "closed") return;
          phase = "streaming";
          send({ type: "ready", sessionId, kind: "stt" });
          if (finishRequested) {
            phase = "finishing";
            meta.finish();
          }
        },
        onPartial: (text) => {
          if (phase === "streaming" || phase === "finishing") {
            transcriptFlowed = true;
            send({ type: "partial", text });
          }
        },
        onFinal: (text) => completeStt(text),
        onError: (reason) => fail(reason, CloseCode.INTERNAL),
      },
    );
    upstream = meta;
    const buffered = pendingAudio;
    pendingAudio = [];
    pendingBytes = 0;
    for (const chunk of buffered) {
      meta.sendAudio(chunk);
    }
  }

  function sendTtsText(text: string) {
    const tts = upstream as TtsSession | null;
    if (!tts || ttsTextSent) return;
    ttsTextSent = true;
    if (branch === "provided") {
      // Metering counts UTF-8 bytes actually sent upstream, counted
      // here at the single point text reaches the provider.
      providedTtsUtf8Bytes += Buffer.byteLength(text, "utf8");
    }
    tts.sendText(text);
  }

  function openTts(
    provider: RelayTtsProvider,
    apiKey: string,
    startVoice: string | undefined,
    model: string | undefined,
  ) {
    if (provider === "fish") {
      // Provided sessions ignore the client-suggested voice and model
      // entirely: Fish always runs the fixed Sarah reference voice.
    } else if (provider !== "xai" && startVoice === undefined) {
      // Never fall back to xAI's default voice slug ("eve") for non-xAI providers.
      fail("protocol", CloseCode.BAD_REQUEST);
      return;
    }
    // The upstream fixes the voice at open; a later text frame may
    // repeat it but cannot change it (checked in the message handler).
    const voice =
      provider === "fish"
        ? FISH_DEFAULT_VOICE_REFERENCE_ID
        : (startVoice ?? deps.defaultTtsVoice);
    openedTtsVoice = voice;
    const tts = deps.ttsFactories[provider](
      { apiKey, voice, model: provider === "fish" ? undefined : model },
      {
        onReady: (format = "mp3") => {
          if (phase === "closed") return;
          phase = "streaming";
          send({ type: "ready", sessionId: randomUUID(), kind: "tts", format });
          if (pendingText !== null) {
            const pending = pendingText;
            pendingText = null;
            if (
              branch !== "provided" &&
              pending.voice !== undefined &&
              pending.voice !== voice
            ) {
              fail("protocol", CloseCode.BAD_REQUEST);
              return;
            }
            sendTtsText(pending.text);
          }
        },
        onAudio: (audioChunk) => {
          if (phase === "closed") return;
          if (exceedsBackpressureHighWater(socket.bufferedAmount)) {
            // Client is not draining: fail with a stable error frame
            // (no partial done) instead of queueing unboundedly.
            fail("internal", CloseCode.INTERNAL);
            return;
          }
          audioFlowed = true;
          audioBytes += audioChunk.length;
          if (socket.readyState === socket.OPEN) {
            socket.send(audioChunk);
          }
        },
        onDone: () => completeTts(),
        onError: (reason) => fail(reason, CloseCode.INTERNAL),
      },
    );
    upstream = tts;
  }

  socket.on("message", (data: WebSocket.RawData, isBinary: boolean) => {
    if (phase === "closed") return;
    if (isBinary) {
      if (kind === "tts") {
        fail("protocol", CloseCode.BAD_REQUEST);
        return;
      }
      const chunk = Buffer.isBuffer(data) ? data : Buffer.from(data as ArrayBuffer);
      audioBytes += chunk.length;
      if (audioBytes > (deps.maxAudioBytes ?? MAX_AUDIO_BYTES)) {
        fail("protocol", CloseCode.BAD_REQUEST);
        return;
      }
      const meta = upstream as MetaSession | null;
      if (meta && kind === "stt") {
        meta.sendAudio(chunk);
      } else if (phase === "awaiting-start" || phase === "starting") {
        pendingBytes += chunk.length;
        if (pendingBytes > MAX_PENDING_AUDIO_BYTES) {
          fail("protocol", CloseCode.BAD_REQUEST);
          return;
        }
        pendingAudio.push(chunk);
      }
      return;
    }
    const frame = parseClientFrame(data.toString());
    if (!frame) {
      fail("protocol", CloseCode.BAD_REQUEST);
      return;
    }
    switch (frame.type) {
      case "start":
        if (phase !== "awaiting-start") {
          fail("protocol", CloseCode.BAD_REQUEST);
          return;
        }
        clearTimeout(startTimer);
        void onStart(frame);
        break;
      case "text": {
        if (
          kind !== "tts" ||
          ttsTextSent ||
          pendingText !== null ||
          (branch !== "provided" &&
            frame.voice !== undefined &&
            openedTtsVoice !== null &&
            frame.voice !== openedTtsVoice)
        ) {
          fail("protocol", CloseCode.BAD_REQUEST);
          return;
        }
        if (phase === "starting") {
          pendingText = { text: frame.text, voice: frame.voice };
        } else if (phase === "streaming") {
          sendTtsText(frame.text);
        } else {
          fail("protocol", CloseCode.BAD_REQUEST);
        }
        break;
      }
      case "finish":
        if (kind !== "stt") {
          fail("protocol", CloseCode.BAD_REQUEST);
          return;
        }
        if (phase === "streaming" && upstream) {
          phase = "finishing";
          (upstream as MetaSession).finish();
        } else if (phase === "starting") {
          finishRequested = true;
        } else if (phase === "finishing") {
          // Duplicate finish: the turn is already ending.
        } else {
          fail("protocol", CloseCode.BAD_REQUEST);
        }
        break;
      case "cancel":
        discard();
        break;
    }
  });

  socket.on("close", () => {
    if (phase !== "closed") {
      discard();
    }
  });

  socket.on("error", () => {
    // The close event follows and performs teardown.
  });
}
