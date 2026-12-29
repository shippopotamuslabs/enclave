/**
 * Client-facing speech-relay protocol (ENC-1163).
 *
 * The Android client opens a WebSocket to `/v1/speech/realtime` and the
 * FIRST frame is the session start. The client never names a key
 * source: the relay branches server-side on `credentialId` —
 * present means the user's BYOK vault credential (unmetered, gated by
 * entitlement), absent means the Provided GCP key (META_API_KEY for
 * STT, FISH_API_KEY for TTS) metered against the shared usage
 * ledger. No key material ever travels client-side in either branch.
 *
 * Frames:
 * - client → relay, text (first frame only):
 *   `{"type":"start","kind":"stt"|"tts","idToken":"...",
 *     "credentialId":"...","voice":"...","keywords":[...]}`
 *   `credentialId`/`voice`/`keywords` are optional; `keywords` is STT
 *   only (personal-dictionary biasing, caps in keywords.ts), `voice`
 *   is TTS only (BYOK voice slug; absent = relay default. Provided
 *   sessions ignore it — the relay fixes the Fish voice server-side).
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
import type { TtsAudioFormat } from "./ttsTypes";

export type { TtsAudioFormat };

export type SpeechKind = "stt" | "tts";

export type ClientFrame =
  | {
      type: "start";
      kind: SpeechKind;
      idToken: string;
      credentialId?: string;
      voice?: string;
      model?: string;
      keywords: string[];
    }
  | { type: "text"; text: string; voice?: string }
  | { type: "finish" }
  | { type: "cancel" };

export type RelayFrame =
  | { type: "ready"; sessionId: string; kind: SpeechKind; format?: TtsAudioFormat }
  | { type: "partial"; text: string }
  | { type: "final"; text: string }
  | { type: "done" }
  | { type: "error"; reason: string };

/** Audio sample rate the STT upstream consumes, bytes per second of PCM16 mono. */
export const PCM16_16KHZ_BYTES_PER_SECOND = 32_000;
/** Longest STT session the relay accepts, in seconds (10 minutes). */
export const MAX_AUDIO_SECONDS = 600;
/** STT total byte budget derived from MAX_AUDIO_SECONDS at PCM16/16kHz. */
export const MAX_AUDIO_BYTES = MAX_AUDIO_SECONDS * PCM16_16KHZ_BYTES_PER_SECOND;
/** TTS utterance cap (mirrors functions providedTts MAX_TEXT_CHARS). */
export const MAX_TTS_TEXT_CHARS = 4096;
/** Voice slug cap; xAI/OpenAI/Google voice slugs are short identifiers. */
export const MAX_VOICE_CHARS = 64;
/** Catalog model id cap for optional TTS model selection. */
export const MAX_MODEL_CHARS = 128;
/** Model id charset: rejects control chars, whitespace, query/fragment, and traversal. */
export const MODEL_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}$/;
/** ID tokens are JWTs; this bounds a start frame without accepting junk. */
export const MAX_ID_TOKEN_CHARS = 8192;
/** Vault credential ids are Firestore doc ids minted by the vault. */
export const MAX_CREDENTIAL_ID_CHARS = 256;
/**
 * Vault-minted credential ids are server-generated randomUUIDs, so the
 * wire charset is alphanumerics plus `-`/`_` only. Anything else (`/`,
 * `..`, `%`, whitespace, ...) is rejected at the protocol layer rather
 * than reaching the vault store's Firestore doc-id path.
 */
export const CREDENTIAL_ID_PATTERN = /^[A-Za-z0-9_-]{1,256}$/;

/** Allowlisted top-level keys across client frames (duplicate-scan set). */
const DUPLICATE_SCAN_KEYS = new Set([
  "type",
  "kind",
  "idToken",
  "credentialId",
  "voice",
  "model",
  "keywords",
  "text",
]);

function isCredentialId(value: unknown): value is string {
  return typeof value === "string" && CREDENTIAL_ID_PATTERN.test(value);
}

/**
 * Scan the RAW frame text for duplicate occurrences of allowlisted
 * top-level keys. JSON.parse is last-wins on duplicates, so this runs
 * before parse semantics are trusted: a frame repeating an allowlisted
 * key is rejected outright, making the wire contract exact for clients
 * on lenient JSON stacks. Only strings at object depth 1 followed by
 * `:` count as keys, so key-like text inside string values (and inside
 * the nested keywords array) never false-positives.
 */
function hasDuplicateAllowlistedKey(text: string): boolean {
  const seen = new Set<string>();
  let braceDepth = 0;
  let bracketDepth = 0;
  let i = 0;
  while (i < text.length) {
    const ch = text[i];
    if (ch === '"') {
      // Capture the string token, decoding escapes for the key compare.
      let decoded = "";
      i++;
      while (i < text.length && text[i] !== '"') {
        if (text[i] === "\\" && i + 1 < text.length) {
          const esc = text[i + 1];
          if (esc === "u" && /^[0-9a-fA-F]{4}$/.test(text.slice(i + 2, i + 6))) {
            decoded += String.fromCharCode(parseInt(text.slice(i + 2, i + 6), 16));
            i += 6;
          } else {
            decoded += esc === "n" ? "\n" : esc === "t" ? "\t" : esc === "r" ? "\r" : esc;
            i += 2;
          }
        } else {
          decoded += text[i];
          i++;
        }
      }
      i++; // closing quote (or end of input on malformed frames)
      // A string at top-object level followed by `:` is a key.
      let j = i;
      while (j < text.length && (text[j] === " " || text[j] === "\t" || text[j] === "\n" || text[j] === "\r")) {
        j++;
      }
      if (braceDepth === 1 && bracketDepth === 0 && text[j] === ":" && DUPLICATE_SCAN_KEYS.has(decoded)) {
        if (seen.has(decoded)) {
          return true;
        }
        seen.add(decoded);
      }
      continue;
    }
    if (ch === "{") braceDepth++;
    else if (ch === "}") braceDepth--;
    else if (ch === "[") bracketDepth++;
    else if (ch === "]") bracketDepth--;
    i++;
  }
  return false;
}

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
  if (hasDuplicateAllowlistedKey(text)) {
    return null;
  }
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
      const allowed = new Set(["type", "kind", "idToken", "credentialId", "voice", "model", "keywords"]);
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
        if (!isCredentialId(frame.credentialId)) {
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
      let model: string | undefined;
      if (frame.model !== undefined) {
        if (
          !isBoundedNonEmptyString(frame.model, MAX_MODEL_CHARS) ||
          frame.model.trim() !== frame.model ||
          !MODEL_ID_PATTERN.test(frame.model) ||
          frame.model.includes("..")
        ) {
          return null;
        }
        model = frame.model;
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
      if (frame.kind === "stt" && (voice !== undefined || model !== undefined)) {
        return null;
      }
      return {
        type: "start",
        kind: frame.kind,
        idToken: frame.idToken,
        ...(credentialId !== undefined ? { credentialId } : {}),
        ...(voice !== undefined ? { voice } : {}),
        ...(model !== undefined ? { model } : {}),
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
