/**
 * Fish Audio streaming TTS client (ENC-1295): the Provided TTS branch.
 *
 * Wire facts from the official Fish Audio docs
 * (https://docs.fish.audio/api-reference/endpoint/websocket/tts-live.md):
 *
 * - Endpoint: `wss://api.fish.audio/v1/tts/live` (the `/v1/tts/live`
 *   path; `/v1/tts` is the HTTP POST endpoint).
 * - Auth: `Authorization: Bearer <FISH_API_KEY>` upgrade header.
 * - Model selection: `model: s3-pro` upgrade header (omitting it falls
 *   back to `s3-pro`; a `?model=` query parameter is the documented
 *   browser alternative — the header form is used here).
 * - Serialization: MessagePack (`application/msgpack`) in both
 *   directions — not JSON text frames.
 * - Client events, in order: `start` (first message, carrying the
 *   `request` config), then `text` per text chunk, then `stop` to end
 *   the text stream. An optional `flush` forces buffered synthesis.
 * - Server events: `audio` (binary `audio` bytes in the requested
 *   format), `finish` with `reason` `stop` (success) or `error`, and
 *   `error` for request-level failures. Unknown events are ignored and
 *   provider error detail is never propagated or logged.
 *
 * The start request pins PCM at 24 kHz: Fish MP3 supports only
 * 32000/44100 Hz (live error), so this branch requests PCM instead.
 * Fish PCM at 24000 is mono s16le, which matches the relay-to-client
 * `pcm16_24k` contract the client already consumes (streaming forwards
 * PCM directly; batch wraps it in a WAV header). Tradeoff: PCM carries
 * more bandwidth than MP3 at the same duration. It also pins
 * `reference_id` to exactly the Sarah voice as a one-element array —
 * on every Provided request, regardless of any
 * voice value the session layer passes in. There is no HTTP one-shot
 * variant of this client: streaming over the WebSocket is the only
 * implementation.
 *
 * The MessagePack codec below is the smallest subset the protocol
 * needs (maps, arrays, strings, non-negative integers, binary,
 * booleans, null) so the relay gains no new dependency.
 */
import WebSocket from "ws";
import type { TtsSession, TtsSessionEvents, TtsSessionFactory } from "./ttsTypes";
import { FISH_HANDSHAKE_TIMEOUT_MS, UPSTREAM_MAX_PAYLOAD_BYTES } from "./upstreamLimits";

export { FISH_HANDSHAKE_TIMEOUT_MS, UPSTREAM_MAX_PAYLOAD_BYTES };

export const FISH_TTS_WS_URL = "wss://api.fish.audio/v1/tts/live";
export const FISH_TTS_MODEL = "s3-pro";
export const FISH_DEFAULT_VOICE_REFERENCE_ID = "933563129e564b19a115bedd57b7406a";
export const FISH_TTS_SAMPLE_RATE = 24_000;

export type FishSessionEvents = TtsSessionEvents;

export type FishSession = TtsSession;

export type FishSessionFactory = TtsSessionFactory;

export type FishSessionOptions = {
  /** Test seam: the production default is FISH_HANDSHAKE_TIMEOUT_MS. */
  handshakeTimeoutMs?: number;
};

// ---- Minimal MessagePack codec (encode maps/arrays/strings/ints/bin) ----

function encodeStringPrefix(len: number, out: Buffer[]): void {
  if (len < 32) {
    out.push(Buffer.from([0xa0 | len]));
  } else if (len < 256) {
    out.push(Buffer.from([0xd9, len]));
  } else if (len < 65_536) {
    out.push(Buffer.from([0xda, len >> 8, len & 0xff]));
  } else {
    out.push(
      Buffer.from([0xdb, (len >>> 24) & 0xff, (len >>> 16) & 0xff, (len >>> 8) & 0xff, len & 0xff]),
    );
  }
}

function encodeBinaryPrefix(len: number, out: Buffer[]): void {
  if (len < 256) {
    out.push(Buffer.from([0xc4, len]));
  } else if (len < 65_536) {
    out.push(Buffer.from([0xc5, len >> 8, len & 0xff]));
  } else {
    out.push(
      Buffer.from([0xc6, (len >>> 24) & 0xff, (len >>> 16) & 0xff, (len >>> 8) & 0xff, len & 0xff]),
    );
  }
}

function encodeInt(value: number, out: Buffer[]): void {
  if (!Number.isInteger(value)) {
    throw new Error("fish msgpack: non-integer numbers unsupported");
  }
  if (value >= 0) {
    if (value < 128) {
      out.push(Buffer.from([value]));
    } else if (value < 256) {
      out.push(Buffer.from([0xcc, value]));
    } else if (value < 65_536) {
      out.push(Buffer.from([0xcd, value >> 8, value & 0xff]));
    } else if (value < 4_294_967_296) {
      out.push(
        Buffer.from([0xce, (value >>> 24) & 0xff, (value >>> 16) & 0xff, (value >>> 8) & 0xff, value & 0xff]),
      );
    } else {
      throw new Error("fish msgpack: integer out of range");
    }
    return;
  }
  if (value >= -32) {
    out.push(Buffer.from([0xe0 | (value & 0x1f)]));
  } else if (value >= -128) {
    out.push(Buffer.from([0xd0, value & 0xff]));
  } else if (value >= -32_768) {
    out.push(Buffer.from([0xd1, (value >> 8) & 0xff, value & 0xff]));
  } else {
    throw new Error("fish msgpack: integer out of range");
  }
}

function encodeValue(value: unknown, out: Buffer[]): void {
  if (value === null || value === undefined) {
    out.push(Buffer.from([0xc0]));
    return;
  }
  if (value === true) {
    out.push(Buffer.from([0xc3]));
    return;
  }
  if (value === false) {
    out.push(Buffer.from([0xc2]));
    return;
  }
  if (typeof value === "number") {
    encodeInt(value, out);
    return;
  }
  if (typeof value === "string") {
    const bytes = Buffer.from(value, "utf8");
    encodeStringPrefix(bytes.length, out);
    out.push(bytes);
    return;
  }
  if (value instanceof Uint8Array) {
    encodeBinaryPrefix(value.byteLength, out);
    out.push(Buffer.from(value.buffer, value.byteOffset, value.byteLength));
    return;
  }
  if (Array.isArray(value)) {
    if (value.length < 16) {
      out.push(Buffer.from([0x90 | value.length]));
    } else if (value.length < 65_536) {
      out.push(Buffer.from([0xdc, value.length >> 8, value.length & 0xff]));
    } else {
      throw new Error("fish msgpack: array out of range");
    }
    for (const item of value) {
      encodeValue(item, out);
    }
    return;
  }
  if (typeof value === "object") {
    const entries = Object.entries(value as Record<string, unknown>);
    if (entries.length < 16) {
      out.push(Buffer.from([0x80 | entries.length]));
    } else if (entries.length < 65_536) {
      out.push(Buffer.from([0xde, entries.length >> 8, entries.length & 0xff]));
    } else {
      throw new Error("fish msgpack: map out of range");
    }
    for (const [key, entryValue] of entries) {
      encodeValue(key, out);
      encodeValue(entryValue, out);
    }
    return;
  }
  throw new Error("fish msgpack: unsupported value type");
}

/** Encode one Fish frame value as a MessagePack payload. */
export function encodeFishFrame(value: unknown): Buffer {
  const out: Buffer[] = [];
  encodeValue(value, out);
  return Buffer.concat(out);
}

function decodeValue(data: Buffer, offset: number): { value: unknown; next: number } {
  const need = (n: number) => {
    if (offset + n > data.length) throw new Error("fish msgpack: truncated");
  };
  need(1);
  const b = data[offset];
  if (b < 0x80) return { value: b, next: offset + 1 };
  if (b >= 0xe0) return { value: b - 256, next: offset + 1 };
  if (b >= 0x80 && b <= 0x8f) return decodeMap(data, offset + 1, b & 0x0f);
  if (b >= 0x90 && b <= 0x9f) return decodeArray(data, offset + 1, b & 0x0f);
  if (b >= 0xa0 && b <= 0xbf) return decodeString(data, offset + 1, b & 0x1f);
  switch (b) {
    case 0xc0:
      return { value: null, next: offset + 1 };
    case 0xc2:
      return { value: false, next: offset + 1 };
    case 0xc3:
      return { value: true, next: offset + 1 };
    case 0xc4: {
      need(2);
      return decodeBinary(data, offset + 2, data[offset + 1]);
    }
    case 0xc5: {
      need(3);
      return decodeBinary(data, offset + 3, data.readUInt16BE(offset + 1));
    }
    case 0xc6: {
      need(5);
      return decodeBinary(data, offset + 5, data.readUInt32BE(offset + 1));
    }
    case 0xca: {
      need(5);
      return { value: data.readFloatBE(offset + 1), next: offset + 5 };
    }
    case 0xcb: {
      need(9);
      return { value: data.readDoubleBE(offset + 1), next: offset + 9 };
    }
    case 0xcc: {
      need(2);
      return { value: data[offset + 1], next: offset + 2 };
    }
    case 0xcd: {
      need(3);
      return { value: data.readUInt16BE(offset + 1), next: offset + 3 };
    }
    case 0xce: {
      need(5);
      return { value: data.readUInt32BE(offset + 1), next: offset + 5 };
    }
    case 0xcf: {
      need(9);
      return { value: Number(data.readBigUInt64BE(offset + 1)), next: offset + 9 };
    }
    case 0xd0: {
      need(2);
      return { value: data.readInt8(offset + 1), next: offset + 2 };
    }
    case 0xd1: {
      need(3);
      return { value: data.readInt16BE(offset + 1), next: offset + 3 };
    }
    case 0xd2: {
      need(5);
      return { value: data.readInt32BE(offset + 1), next: offset + 5 };
    }
    case 0xd3: {
      need(9);
      return { value: Number(data.readBigInt64BE(offset + 1)), next: offset + 9 };
    }
    case 0xd9: {
      need(2);
      return decodeString(data, offset + 2, data[offset + 1]);
    }
    case 0xda: {
      need(3);
      return decodeString(data, offset + 3, data.readUInt16BE(offset + 1));
    }
    case 0xdb: {
      need(5);
      return decodeString(data, offset + 5, data.readUInt32BE(offset + 1));
    }
    case 0xdc: {
      need(3);
      return decodeArray(data, offset + 3, data.readUInt16BE(offset + 1));
    }
    case 0xdd: {
      need(5);
      return decodeArray(data, offset + 5, data.readUInt32BE(offset + 1));
    }
    case 0xde: {
      need(3);
      return decodeMap(data, offset + 3, data.readUInt16BE(offset + 1));
    }
    case 0xdf: {
      need(5);
      return decodeMap(data, offset + 5, data.readUInt32BE(offset + 1));
    }
    default:
      throw new Error("fish msgpack: unsupported type byte");
  }
}

function decodeBinary(data: Buffer, start: number, len: number): { value: unknown; next: number } {
  if (start + len > data.length) throw new Error("fish msgpack: truncated");
  return { value: Buffer.from(data.subarray(start, start + len)), next: start + len };
}

function decodeString(data: Buffer, start: number, len: number): { value: unknown; next: number } {
  if (start + len > data.length) throw new Error("fish msgpack: truncated");
  return { value: data.toString("utf8", start, start + len), next: start + len };
}

function decodeArray(data: Buffer, start: number, len: number): { value: unknown; next: number } {
  const items: unknown[] = [];
  let offset = start;
  for (let i = 0; i < len; i++) {
    const decoded = decodeValue(data, offset);
    items.push(decoded.value);
    offset = decoded.next;
  }
  return { value: items, next: offset };
}

function decodeMap(data: Buffer, start: number, len: number): { value: unknown; next: number } {
  const obj: Record<string, unknown> = {};
  let offset = start;
  for (let i = 0; i < len; i++) {
    const key = decodeValue(data, offset);
    offset = key.next;
    const val = decodeValue(data, offset);
    offset = val.next;
    obj[String(key.value)] = val.value;
  }
  return { value: obj, next: offset };
}

/** Decode one Fish frame payload. Throws on malformed MessagePack. */
export function decodeFishFrame(data: Buffer): unknown {
  return decodeValue(data, 0).value;
}

/** The `start` event sent first on every Fish session. */
export function buildFishStartEvent(): Record<string, unknown> {
  return {
    event: "start",
    request: {
      text: "",
      format: "pcm",
      sample_rate: FISH_TTS_SAMPLE_RATE,
      reference_id: [FISH_DEFAULT_VOICE_REFERENCE_ID],
    },
  };
}

export const createFishSessionAt =
  (url: string, options: FishSessionOptions = {}): FishSessionFactory =>
  (args, events) => {
    // The Provided voice is fixed server-side: whatever voice the
    // session layer passes in, the start event always names exactly
    // the Sarah reference_id. `args.model` is likewise ignored; the
    // model is pinned by the upgrade header below.
    void args.voice;
    void args.model;
    const socket = new WebSocket(url, {
      headers: {
        Authorization: `Bearer ${args.apiKey}`,
        model: FISH_TTS_MODEL,
      },
      handshakeTimeout: options.handshakeTimeoutMs ?? FISH_HANDSHAKE_TIMEOUT_MS,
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
      try {
        socket.send(encodeFishFrame(buildFishStartEvent()));
      } catch {
        settleError("provider-unavailable");
        return;
      }
      events.onReady("pcm16_24k");
    });

    socket.on("message", (data: WebSocket.RawData) => {
      if (settled) return;
      let frame: Record<string, unknown>;
      try {
        const decoded = decodeFishFrame(Buffer.from(data as ArrayBuffer));
        if (typeof decoded !== "object" || decoded === null || Array.isArray(decoded)) {
          return;
        }
        frame = decoded as Record<string, unknown>;
      } catch {
        return; // Non-MessagePack frames carry no protocol meaning; ignore.
      }
      switch (frame.event) {
        case "audio": {
          const audio = frame.audio;
          const chunk =
            audio instanceof Uint8Array ? Buffer.from(audio) : null;
          if (chunk === null || chunk.length === 0) {
            return;
          }
          try {
            events.onAudio(chunk);
          } catch {
            settleError("provider-unavailable");
          }
          break;
        }
        case "finish":
          if (frame.reason === "stop") {
            if (!settled) {
              settled = true;
              events.onDone();
              try {
                socket.close();
              } catch {
                // Already closing.
              }
            }
          } else {
            settleError("provider-unavailable");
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
        socket.send(encodeFishFrame({ event: "text", text }));
        socket.send(encodeFishFrame({ event: "stop" }));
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

export const createFishSession: FishSessionFactory = createFishSessionAt(FISH_TTS_WS_URL);
