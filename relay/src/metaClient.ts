/**
 * Muse Voice Transcribe realtime client (ENC-1163), ported from the
 * Bloviate ASR relay (BLO-235) — same wire handling, Enclave naming.
 * It keeps Meta's documented protocol at
 * `wss://api.meta.ai/v1/asr/realtime`:
 *
 * - The session configuration is the first JSON text frame, sent within
 *   10s of connect, and carries the API key in its `authorization`
 *   object (the HTTP Authorization header is ignored). The server's ack
 *   is the only frame with no `type` field; no audio may be sent before
 *   it, so early audio is buffered here.
 * - Audio is binary frames of raw signed 16-bit LE mono PCM. Meta
 *   enforces realtime pacing (at most ~5s ahead of processing); the
 *   relay's source is a live microphone, so pacing holds by construction.
 * - Input ends with a `{"type":"endStream"}` text frame; the server
 *   flushes pending results and closes 1000.
 * - Final-text strategy: prefer a `speechComplete` event's transcript
 *   (the completed, post-processed turn), then a `transcript` event with
 *   `final: true`. Partials are display-only and are NEVER promoted to
 *   the final: a stream that ends without a completed transcript fails
 *   with `empty-transcript`/`provider-unavailable` instead of promoting
 *   a partial.
 *
 * Events with unknown `type` values are ignored, per the API contract.
 * Nothing about transcripts or keys is logged here.
 */
import WebSocket from "ws";
import { exceedsBackpressureHighWater } from "./backpressure";
import { UPSTREAM_MAX_PAYLOAD_BYTES } from "./upstreamLimits";

export { UPSTREAM_MAX_PAYLOAD_BYTES };

export const META_REALTIME_URL = "wss://api.meta.ai/v1/asr/realtime";
export const META_MODEL = "muse-voice-transcribe-1.0";

/** How long to wait for the server's close after `endStream`. */
const FINISH_WATCHDOG_MS = 15_000;
/** How long to wait for the handshake ack before failing the session. */
const ACK_TIMEOUT_MS = 10_000;
/** Cap on audio buffered while waiting for the handshake ack (~10s). */
const MAX_PRE_ACK_BYTES = 320_000;

export type MetaSessionEvents = {
  onReady: (sessionId: string) => void;
  onPartial: (text: string) => void;
  onFinal: (text: string) => void;
  /** Terminal failure; `reason` is a stable client-safe code. */
  onError: (reason: string) => void;
};

export interface MetaSession {
  sendAudio: (pcm: Buffer) => void;
  /** Half-close input and resolve the final transcript via events. */
  finish: () => void;
  /** Tear the session down immediately; no final is produced. */
  abort: () => void;
}

export type MetaSessionFactory = (
  args: { apiKey: string; keywords: string[] },
  events: MetaSessionEvents,
) => MetaSession;

/** Map a Meta close to the relay's stable reason codes. */
export function metaCloseReason(code: number): string {
  switch (code) {
    case 1008:
      // Invalid request or streaming-policy failure; retrying the same
      // request would fail again.
      return "provider-invalid";
    case 1013:
      return "provider-rate-limited";
    default:
      return "provider-unavailable";
  }
}

export type MetaSessionOptions = {
  /** Test seam: the production default is ACK_TIMEOUT_MS. */
  ackTimeoutMs?: number;
};

export const createMetaSessionAt =
  (url: string, options: MetaSessionOptions = {}): MetaSessionFactory =>
  (args, events) => {
    const socket = new WebSocket(url, { maxPayload: UPSTREAM_MAX_PAYLOAD_BYTES });
    let acked = false;
    let settled = false;
    let finishing = false;
    let endStreamDeferred = false;
    let lastPartial = "";
    let finalCandidate: string | null = null;
    let preAckAudio: Buffer[] = [];
    let preAckBytes = 0;
    let watchdog: NodeJS.Timeout | null = null;

    const clearTimers = () => {
      if (watchdog) {
        clearTimeout(watchdog);
        watchdog = null;
      }
      clearTimeout(ackTimer);
    };

    const closeSocket = () => {
      try {
        socket.close();
      } catch {
        // Already closing.
      }
    };

    const settleFinal = (text: string) => {
      if (settled) return;
      settled = true;
      clearTimers();
      events.onFinal(text);
      // The provider socket's work is done; close it here instead of
      // lingering until the provider's own close arrives.
      closeSocket();
    };

    const settleError = (reason: string) => {
      if (settled) return;
      settled = true;
      clearTimers();
      events.onError(reason);
      closeSocket();
    };

    /**
     * The provider accepted the socket but never acknowledged the
     * session: without the ack no audio may flow, so the session is
     * unusable — fail it rather than hang until the relay's own cap.
     */
    const ackTimer = setTimeout(() => {
      settleError("provider-unavailable");
    }, options.ackTimeoutMs ?? ACK_TIMEOUT_MS);

    /** Resolve once the stream ends, from the completed candidate only. */
    const resolveAtClose = (closeCode: number) => {
      if (settled) return;
      if (finalCandidate !== null && finalCandidate.trim().length > 0) {
        settleFinal(finalCandidate);
      } else if (finishing || closeCode === 1000) {
        // The turn ended without a completed transcript. Speech that
        // never completed is a provider failure; silence is the empty
        // outcome. Either way the client falls back — a partial is
        // never promoted into the inserted text.
        settleError(
          lastPartial.trim().length > 0 ? "provider-unavailable" : "empty-transcript",
        );
      } else {
        settleError(metaCloseReason(closeCode));
      }
    };

    socket.on("open", () => {
      const handshake: Record<string, unknown> = {
        authorization: { accessToken: `Bearer ${args.apiKey}` },
        audioEncoding: "PCM_16KHZ",
        model: META_MODEL,
        mode: "PUSH_TO_TALK",
        partialMode: "CUMULATIVE",
        emitAudioProgress: false,
        languageBias: ["English"],
      };
      if (args.keywords.length > 0) {
        handshake.keywords = args.keywords;
      }
      socket.send(JSON.stringify(handshake));
    });

    socket.on("message", (data: WebSocket.RawData) => {
      let frame: Record<string, unknown>;
      try {
        frame = JSON.parse(data.toString()) as Record<string, unknown>;
      } catch {
        return; // Non-JSON frames carry no protocol meaning; ignore.
      }
      const type = frame.type;
      if (type === undefined) {
        // The handshake ack: the only frame without a `type`.
        if (!acked && typeof frame.sessionId === "string") {
          acked = true;
          if (ackTimer) {
            clearTimeout(ackTimer);
          }
          const buffered = preAckAudio;
          preAckAudio = [];
          preAckBytes = 0;
          for (const chunk of buffered) {
            if (exceedsBackpressureHighWater(socket.bufferedAmount)) {
              settleError("provider-unavailable");
              return;
            }
            socket.send(chunk);
          }
          if (endStreamDeferred) {
            // finish() arrived before the ack; the end of input goes
            // out only now, behind the audio it terminates.
            endStreamDeferred = false;
            socket.send(JSON.stringify({ type: "endStream" }));
          }
          events.onReady(frame.sessionId);
        }
        return;
      }
      switch (type) {
        case "transcript": {
          const text = typeof frame.transcript === "string" ? frame.transcript : "";
          if (frame.final === true) {
            if (text.trim().length > 0) {
              finalCandidate = text;
            }
            if (finishing) {
              resolveAtClose(1000);
            }
          } else if (text.length > 0) {
            lastPartial = text;
            events.onPartial(text);
          }
          break;
        }
        case "speechComplete": {
          const text = typeof frame.transcript === "string" ? frame.transcript : "";
          if (text.trim().length > 0) {
            finalCandidate = text;
          }
          if (finishing) {
            resolveAtClose(1000);
          }
          break;
        }
        case "error": {
          // The provider sends this just before closing; the error frame
          // is authoritative over the close code that follows.
          settleError("provider-unavailable");
          break;
        }
        default:
          // speechStart / speechEnd / audioProgress / speaker and any
          // future event types: no relay action.
          break;
      }
    });

    socket.on("close", (code: number) => {
      resolveAtClose(code);
    });

    socket.on("error", () => {
      // The close event follows and performs settlement.
    });

    return {
      sendAudio: (pcm: Buffer) => {
        if (settled) return;
        if (!acked) {
          preAckBytes += pcm.length;
          if (preAckBytes > MAX_PRE_ACK_BYTES) {
            settleError("provider-unavailable");
            return;
          }
          preAckAudio.push(pcm);
          return;
        }
        if (exceedsBackpressureHighWater(socket.bufferedAmount)) {
          // Upstream is not draining: fail rather than queue unboundedly.
          settleError("provider-unavailable");
          return;
        }
        if (socket.readyState === WebSocket.OPEN) {
          socket.send(pcm);
        }
      },
      finish: () => {
        if (settled || finishing) return;
        finishing = true;
        if (!acked) {
          endStreamDeferred = true;
        } else if (socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({ type: "endStream" }));
        }
        watchdog = setTimeout(() => {
          // The provider is expected to close after flushing; if it does
          // not, resolve from whatever candidate exists and move on.
          resolveAtClose(1000);
          closeSocket();
        }, FINISH_WATCHDOG_MS);
      },
      abort: () => {
        if (settled) return;
        // Suppress settlement: the session owner is gone and no final
        // may be produced for a cancelled dictation.
        settled = true;
        clearTimers();
        closeSocket();
      },
    };
  };

export const createMetaSession: MetaSessionFactory = createMetaSessionAt(META_REALTIME_URL);
