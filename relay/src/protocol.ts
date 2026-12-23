/**
 * Client-facing speech-relay protocol (ENC-1163).
 *
 * The Android client opens a WebSocket to `/v1/speech/realtime` and the
 * FIRST frame is the session start. The client never names a key
 * source: the relay branches server-side on `credentialId` —
 * present means the user's BYOK vault credential (unmetered, gated by
 * entitlement), absent means the Provided GCP key (META_API_KEY for
 * STT, SPACEXAI_API_KEY for TTS) metered against the shared usage
 * ledger. No key material ever travels client-side in either branch.
 *
 * Frames:
 * - client → relay, text (first frame only):
 *   `{"type":"start","kind":"stt"|"tts","idToken":"...",
 *     "credentialId":"...","voice":"...","keywords":[...]}`
 *   `credentialId`/`voice`/`keywords` are optional; `keywords` is STT
 *   only (personal-dictionary biasing, caps in keywords.ts), `voice`
 *   is TTS only (xAI voice slug; absent = relay default).
 * - relay → client, text: `{"type":"ready","sessionId":"...",
 *   "kind":"stt"|"tts"}` once the upstream session is live.
 * - STT client → relay, binary: raw signed 16-bit LE mono PCM at
 *   16 kHz, streamed as captured.
 * - STT relay → client, text: `{"type":"partial","text":"..."}`
 *   cumulative partials, forwarded verbatim, never stored or logged.
 * - STT client → relay, text: `{"type":"finish"}` ends the turn;
 *   relay replies `{"type":"final","text":"..."}` then closes 1000.
 * - TTS client → relay, text: `{"type":"text","text":"...",
 *   "voice":"..."}` one utterance (voice optional, overrides the
 *   start-frame voice). Relay → client, binary: MP3 audio chunks as
 *   the upstream produces them, then `{"type":"done"}` and close 1000.
 * - either kind, client → relay, text: `{"type":"cancel"}` (or a plain
 *   disconnect) discards the session: the upstream aborts immediately
 *   and no final/done frame is produced.
 * - relay → client, text: `{"type":"error","reason":"<code>"}` on any
 *   failure, then the relay closes with the matching code. Reason
 *   codes are stable kebab-case and carry no provider payloads.
 *
 * Unknown frame keys are rejected: the parser allowlists each frame's
 * keys so a client bug fails loudly instead of being silently ignored.
 */

import { normalizeKeywords } from "./keywords";

export type SpeechKind = "stt" | "tts";

export type ClientFrame =
  | {
      type: "start";
      kind: SpeechKind;
      idToken: string;
      credentialId?: string;
      voice?: string;
      keywords: string[];
    }
  | { type: "text"; text: string; voice?: string }
  | { type: "finish" }
  | { type: "cancel" };

export type RelayFrame =
  | { type: "ready"; sessionId: string; kind: SpeechKind }
  | { type: "partial"; text: string }
  | { type: "final"; text: string }
  | { type: "done" }
  | { type: "error"; reason: string };

/** Audio sample rate the STT upstream consumes, bytes per second of PCM16 mono. */
export const PCM16_16KHZ_BYTES_PER_SECOND = 32_000;
/** TTS utterance cap (mirrors functions providedTts MAX_TEXT_CHARS). */
export const MAX_TTS_TEXT_CHARS = 4096;
/** Voice slug cap; xAI slugs are short lowercase words. */
export const MAX_VOICE_CHARS = 64;
/** ID tokens are JWTs; this bounds a start frame without accepting junk. */
export const MAX_ID_TOKEN_CHARS = 8192;
/** Vault credential ids are Firestore doc ids minted by the vault. */
export const MAX_CREDENTIAL_ID_CHARS = 256;

export const CloseCode = {
  NORMAL: 1000,
  INTERNAL: 1011,
  BAD_REQUEST: 4400,
  UNAUTHENTICATED: 4401,
  ALLOWANCE_EXHAUSTED: 4402,
  ENTITLEMENT_REQUIRED: 4403,
  CREDENTIAL_NOT_FOUND: 4404,
  RATE_LIMITED: 4429,
  UNCONFIGURED: 4503,
} as const;

function isBoundedNonEmptyString(value: unknown, maxChars: number): value is string {
  return (
    typeof value === "string" &&
    value.trim().length > 0 &&
    value.length <= maxChars
  );
}

/** Parse and validate a client text frame; null when malformed. */
export function parseClientFrame(text: string): ClientFrame | null {
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    return null;
  }
  if (typeof raw !== "object" || raw === null) {
    return null;
  }
  const frame = raw as Record<string, unknown>;
  switch (frame.type) {
    case "start": {
      const allowed = new Set(["type", "kind", "idToken", "credentialId", "voice", "keywords"]);
      if (Object.keys(frame).some((k) => !allowed.has(k))) {
        return null;
      }
      if (frame.kind !== "stt" && frame.kind !== "tts") {
        return null;
      }
      if (!isBoundedNonEmptyString(frame.idToken, MAX_ID_TOKEN_CHARS)) {
        return null;
      }
      let credentialId: string | undefined;
      if (frame.credentialId !== undefined) {
        if (!isBoundedNonEmptyString(frame.credentialId, MAX_CREDENTIAL_ID_CHARS)) {
          return null;
        }
        credentialId = frame.credentialId;
      }
      let voice: string | undefined;
      if (frame.voice !== undefined) {
        if (!isBoundedNonEmptyString(frame.voice, MAX_VOICE_CHARS) || frame.voice.trim() !== frame.voice) {
          return null;
        }
        voice = frame.voice;
      }
      let keywords: string[] = [];
      if (frame.keywords !== undefined) {
        if (frame.kind !== "stt" || !Array.isArray(frame.keywords)) {
          return null;
        }
        const normalized = normalizeKeywords(frame.keywords);
        if (!normalized.ok) {
          return null;
        }
        keywords = normalized.keywords;
      }
      if (frame.kind === "stt" && voice !== undefined) {
        return null;
      }
      return {
        type: "start",
        kind: frame.kind,
        idToken: frame.idToken,
        ...(credentialId !== undefined ? { credentialId } : {}),
        ...(voice !== undefined ? { voice } : {}),
        keywords,
      };
    }
    case "text": {
      const allowed = new Set(["type", "text", "voice"]);
      if (Object.keys(frame).some((k) => !allowed.has(k))) {
        return null;
      }
      if (
        typeof frame.text !== "string" ||
        frame.text.trim().length === 0 ||
        frame.text.length > MAX_TTS_TEXT_CHARS
      ) {
        return null;
      }
      let voice: string | undefined;
      if (frame.voice !== undefined) {
        if (!isBoundedNonEmptyString(frame.voice, MAX_VOICE_CHARS) || frame.voice.trim() !== frame.voice) {
          return null;
        }
        voice = frame.voice;
      }
      return { type: "text", text: frame.text, ...(voice !== undefined ? { voice } : {}) };
    }
    case "finish":
    case "cancel":
      return Object.keys(frame).length === 1 ? { type: frame.type } : null;
    default:
      return null;
  }
}

export function encodeRelayFrame(frame: RelayFrame): string {
  return JSON.stringify(frame);
}
