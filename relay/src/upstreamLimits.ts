/**
 * Shared upstream client-socket limits (ENC-1163).
 *
 * All provider clients (Meta STT, xAI TTS, Fish TTS) cap inbound frame
 * size at 1 MiB — near the largest legitimate frame (base64 MP3 delta /
 * transcript JSON) and matching the relay's client-side server cap —
 * instead of ws's 100 MiB default.
 */

/** Max inbound upstream frame payload in bytes for all provider clients. */
export const UPSTREAM_MAX_PAYLOAD_BYTES = 1_048_576;

/** xAI WebSocket handshake timeout in ms (mirrors Meta's ack timeout). */
export const XAI_HANDSHAKE_TIMEOUT_MS = 10_000;

/** Fish WebSocket handshake timeout in ms (mirrors Meta's ack timeout). */
export const FISH_HANDSHAKE_TIMEOUT_MS = 10_000;
