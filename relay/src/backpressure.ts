/**
 * Shared backpressure high-water for relay forwarding (ENC-1163).
 *
 * Both forwarding directions check the destination socket's
 * `bufferedAmount` against this bound before sending: STT forwards
 * client PCM to the Meta upstream (metaClient), TTS forwards upstream
 * MP3 to the client socket (session). Exceeding it terminates the
 * session with a stable provider/internal error instead of letting
 * ws queue unbounded sends in memory behind a slow peer.
 */

/** Buffered-bytes high-water (4 MiB) past which forwarding fails the session. */
export const BACKPRESSURE_HIGH_WATER_BYTES = 4 * 1024 * 1024;

/** True when a socket's buffered amount exceeds the high-water mark. */
export function exceedsBackpressureHighWater(bufferedAmount: number): boolean {
  return bufferedAmount > BACKPRESSURE_HIGH_WATER_BYTES;
}
