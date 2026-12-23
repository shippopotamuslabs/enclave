/**
 * Provided-branch metering constants for the speech relay (ENC-1163).
 *
 * The ledger itself is functions' shared reserve/settle/release core
 * (functions/src/inference/usageLedger*.ts + usageMeter.ts), imported
 * by index.ts and driven through the UsageMeter port — this module
 * owns only the relay's placeholder prices:
 *
 * - STT: 100 micro-USD per audio second, aligned with the one-shot
 *   broker's whisper placeholder (functions/src/inference/
 *   providedTranscription.ts TRANSCRIPTION_MICRO_USD_PER_SECOND = 100,
 *   "$0.006/minute"). Reserve is the cost of a maximum-length
 *   session (MAX_AUDIO_SECONDS × 100 = 60,000), settled down to the
 *   actual session audio duration. The session byte cap
 *   (protocol.ts MAX_AUDIO_BYTES, derived from the same
 *   MAX_AUDIO_SECONDS) enforces that maximum, so settle can never
 *   exceed the reserve by construction. Placeholder — retune when
 *   real Meta pricing is confirmed.
 * - TTS: a fixed 15,000 micro-USD per session, aligned with the
 *   legacy Provided TTS charge (functions/src/inference/providedTts.ts
 *   PROVIDED_TTS_COST_MICRO_USD = 15_000). Reserve == settle.
 *
 * The BYOK (vault) branch never touches these: no ledger writes.
 */

import { MAX_AUDIO_SECONDS, PCM16_16KHZ_BYTES_PER_SECOND } from "./protocol";

/** Placeholder STT price: 100 micro-USD per second of session audio. */
export const STT_MICRO_USD_PER_SECOND = 100;
/**
 * Placeholder STT reserve: a maximum-length session (MAX_AUDIO_SECONDS,
 * the same constant the session byte cap derives from) at the
 * per-second price. Settle is the actual duration and is therefore
 * always <= this reserve.
 */
export const STT_RESERVE_MICRO_USD = MAX_AUDIO_SECONDS * STT_MICRO_USD_PER_SECOND;
/** Fixed placeholder TTS charge per session (legacy providedTts value). */
export const TTS_COST_MICRO_USD = 15_000;

/** Ledger note labels so relay rows are attributable in the shared pool. */
export const STT_LEDGER_NOTE = "relay-stt";
export const TTS_LEDGER_NOTE = "relay-tts";

/**
 * Settle cost for a streamed STT session from its received PCM bytes:
 * whole seconds of 16 kHz PCM16 mono, rounded up, at the placeholder
 * per-second price. Zero bytes settle at zero.
 */
export function sttCostMicroUsd(audioBytes: number): number {
  if (!Number.isFinite(audioBytes) || audioBytes <= 0) {
    return 0;
  }
  const seconds = Math.ceil(audioBytes / PCM16_16KHZ_BYTES_PER_SECOND);
  return seconds * STT_MICRO_USD_PER_SECOND;
}
