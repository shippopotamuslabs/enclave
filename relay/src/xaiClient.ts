/**
 * xAI streaming TTS client (ENC-1163), speaking the same wire shape as
 * the Enclave Android media seam (`XAiTtsWebSocket.buildUrl` with
 * `XAiTtsCodec.Mp3(128_000)`, used by `XAiMediaStreamService`):
 *
 * - URL: `wss://api.x.ai/v1/tts?language=auto&voice={voice}&codec=mp3
 *   &sample_rate=24000&bit_rate=128000&optimize_streaming_latency=1`,
 *   built server-side from the resolved voice slug.
 * - Auth: `Authorization: Bearer <key>` upgrade header.
 * - Client frames: `{"type":"text.delta","delta":"..."}` then
 *   `{"type":"text.done","delta":null}` (the Android serializer encodes
 *   the null delta default; the shape is pinned by
 *   XAiTtsWebSocketCharacterizationTest).
 * - Server frames: `audio.delta` carries base64 MP3 bytes in `delta`;
 *   `audio.done` ends the utterance; `error` fails the session. Unknown
 *   types are ignored. The provider's `message` text is never
 *   propagated or logged — failures surface as stable reason codes.
 *
 * The MP3 codec matches the client's Media3 seam, which decodes MP3
 * natively without PCM configuration.
 */
import WebSocket from "ws";
import { UPSTREAM_MAX_PAYLOAD_BYTES, XAI_HANDSHAKE_TIMEOUT_MS } from "./upstreamLimits";

export { UPSTREAM_MAX_PAYLOAD_BYTES, XAI_HANDSHAKE_TIMEOUT_MS };

export const XAI_TTS_URL = "wss://api.x.ai/v1/tts";
export const XAI_TTS_BIT_RATE = 128_000;

/**
 * The app's current xAI default voice slug: the first entry of
 * `TtsVoices.xAiVoices` on Android ("eve", labelled "(Default)").
 * `STT_VOICE_MODEL` overrides it at deploy time.
 */
export const DEFAULT_XAI_VOICE = "eve";

export type XaiSessionEvents = {
  onReady: () => void;
  onAudio: (mp3: Buffer) => void;
  onDone: () => void;
  /** Terminal failure; `reason` is a stable client-safe code. */
  onError: (reason: string) => void;
};

export interface XaiSession {
  sendText: (text: string) => void;
  /** Tear the session down immediately; no done frame is produced. */
  abort: () => void;
}

export type XaiSessionFactory = (
  args: { apiKey: string; voice: string },
  events: XaiSessionEvents,
) => XaiSession;

/** Build the upstream URL exactly as `XAiTtsWebSocket.buildUrl(Mp3)` does. */
export function buildXaiTtsUrl(voice: string): string {
  return (
    `${XAI_TTS_URL}?language=auto&voice=${encodeURIComponent(voice)}` +
    `&codec=mp3&sample_rate=24000&bit_rate=${XAI_TTS_BIT_RATE}&optimize_streaming_latency=1`
  );
}

export type XaiSessionOptions = {
  /** Test seam: the production default is XAI_HANDSHAKE_TIMEOUT_MS. */
  handshakeTimeoutMs?: number;
};

export const createXaiSessionAt =
  (urlForVoice: (voice: string) => string, options: XaiSessionOptions = {}): XaiSessionFactory =>
  (args, events) => {
    const socket = new WebSocket(urlForVoice(args.voice), {
      headers: { Authorization: `Bearer ${args.apiKey}` },
      handshakeTimeout: options.handshakeTimeoutMs ?? XAI_HANDSHAKE_TIMEOUT_MS,
      maxPayload: UPSTREAM_MAX_PAYLOAD_BYTES,
    });
    let settled = false;

    const settleError = (reason: string) => {
      if (settled) return;
      settled = true;
      events.onError(reason);
      try {
        socket.close();
      } catch {
        // Already closing.
      }
    };

    socket.on("open", () => {
      events.onReady();
    });

    socket.on("message", (data: WebSocket.RawData) => {
      if (settled) return;
      let frame: Record<string, unknown>;
      try {
        frame = JSON.parse(data.toString()) as Record<string, unknown>;
      } catch {
        return; // Non-JSON frames carry no protocol meaning; ignore.
      }
      switch (frame.type) {
        case "audio.delta": {
          if (typeof frame.delta !== "string" || frame.delta.length === 0) {
            return;
          }
          try {
            events.onAudio(Buffer.from(frame.delta, "base64"));
          } catch {
            settleError("provider-unavailable");
          }
          break;
        }
        case "audio.done":
          if (!settled) {
            settled = true;
            events.onDone();
            try {
              socket.close();
            } catch {
              // Already closing.
            }
          }
          break;
        case "error":
          // The provider message is dropped: stable reason only.
          settleError("provider-unavailable");
          break;
        default:
          break;
      }
    });

    socket.on("close", () => {
      if (!settled) {
        settleError("provider-unavailable");
      }
    });

    socket.on("error", () => {
      // The close event follows and performs settlement.
    });

    return {
      sendText: (text: string) => {
        if (settled || socket.readyState !== WebSocket.OPEN) return;
        socket.send(JSON.stringify({ type: "text.delta", delta: text }));
        socket.send(JSON.stringify({ type: "text.done", delta: null }));
      },
      abort: () => {
        if (settled) return;
        // Suppress settlement: the session owner is gone.
        settled = true;
        try {
          socket.close();
        } catch {
          // Already closing.
        }
      },
    };
  };

export const createXaiSession: XaiSessionFactory = createXaiSessionAt(
  (voice) => buildXaiTtsUrl(voice),
);
