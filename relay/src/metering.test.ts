import { test } from "node:test";
import assert from "node:assert/strict";
import {
  FISH_TTS_MICRO_USD_PER_BYTE,
  FISH_TTS_RESERVE_MICRO_USD,
  fishProvidedTtsCostMicroUsd,
} from "./metering";
import { MAX_TTS_TEXT_CHARS } from "./protocol";

test("Fish rate is 15 micro-USD per UTF-8 byte ($15 per 1M bytes)", () => {
  assert.equal(FISH_TTS_MICRO_USD_PER_BYTE, 15);
  assert.equal(FISH_TTS_RESERVE_MICRO_USD, MAX_TTS_TEXT_CHARS * 4 * 15);
  assert.equal(FISH_TTS_RESERVE_MICRO_USD, 245_760);
});

test("Fish settle bills UTF-8 bytes, not characters, for multibyte text", () => {
  // "é" is 2 UTF-8 bytes; "😀" is 4. Characters: 3, bytes: 8.
  const text = "éé😀";
  assert.equal(text.length, 4);
  assert.equal(Buffer.byteLength(text, "utf8"), 8);
  assert.equal(fishProvidedTtsCostMicroUsd(Buffer.byteLength(text, "utf8")), 8 * 15);
  assert.equal(fishProvidedTtsCostMicroUsd(8), 120);
  assert.equal(fishProvidedTtsCostMicroUsd(1), 15);
  assert.equal(fishProvidedTtsCostMicroUsd(1_000_000), 15_000_000);
});

test("Fish settle at zero bytes is zero", () => {
  assert.equal(fishProvidedTtsCostMicroUsd(0), 0);
});
