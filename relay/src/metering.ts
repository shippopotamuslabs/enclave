/**
 * Provided-branch metering constants for the speech relay (ENC-1163).
 *
 * The ledger itself is functions' shared reserve/settle/release core
 * (functions/src/inference/usageLedger*.ts + usageMeter.ts), imported
 * by index.ts and driven through the UsageMeter port — this module
 * owns only the relay's prices:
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
 * - Provided TTS (Fish Audio S3 Pro, ENC-1295): the published Fish
 *   rate is $15 per 1M UTF-8 bytes of input text, i.e.
 *   15 micro-USD per UTF-8 byte. Settle is the UTF-8 bytes actually
 *   sent upstream (multibyte characters count by byte, not by
 *   character) times that rate. Reserve is the worst case the
 *   utterance cap allows — MAX_TTS_TEXT_CHARS characters at 4 UTF-8
 *   bytes each — so settle can never exceed the reserve by
 *   construction.
 *
 * The BYOK (vault) branch never touches these: no ledger writes.
 */

import {
  MAX_AUDIO_SECONDS,
  MAX_TTS_TEXT_CHARS,
  PCM16_16KHZ_BYTES_PER_SECOND,
} from "./protocol";

/** Placeholder STT price: 100 micro-USD per second of session audio. */
export const STT_MICRO_USD_PER_SECOND = 100;
/**
 * Placeholder STT reserve: a maximum-length session (MAX_AUDIO_SECONDS,
 * the same constant the session byte cap derives from) at the
 * per-second price. Settle is the actual duration and is therefore
 * always <= this reserve.
 */
export const STT_RESERVE_MICRO_USD = MAX_AUDIO_SECONDS * STT_MICRO_USD_PER_SECOND;

/**
 * Fish Audio S3 Pro published rate: $15 per 1M UTF-8 bytes of input
 * text = 15,000,000 micro-USD per 1,000,000 bytes = 15 micro-USD
 * per UTF-8 byte.
 */
export const FISH_TTS_MICRO_USD_PER_BYTE = 15;

/**
 * Provided TTS reserve: the worst-case utterance the protocol caps
 * allow (MAX_TTS_TEXT_CHARS characters at the 4-byte UTF-8 maximum)
 * at the Fish per-byte rate. Settle is the bytes actually sent and
 * is therefore always <= this reserve.
 */
export const FISH_TTS_RESERVE_MICRO_USD =
  MAX_TTS_TEXT_CHARS * 4 * FISH_TTS_MICRO_USD_PER_BYTE;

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

/**
 * Settle cost for a Provided TTS session from the UTF-8 bytes of text
 * actually sent upstream, at the Fish per-byte rate. Multibyte
 * characters bill by byte, not by character. Zero bytes settle at
 * zero.
 */
export function fishProvidedTtsCostMicroUsd(utf8BytesSent: number): number {
  if (!Number.isFinite(utf8BytesSent) || utf8BytesSent <= 0) {
    return 0;
  }
  return utf8BytesSent * FISH_TTS_MICRO_USD_PER_BYTE;
}
