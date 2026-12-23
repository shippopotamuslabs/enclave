import { test } from "node:test";
import assert from "node:assert/strict";
import {
  BACKPRESSURE_HIGH_WATER_BYTES,
  exceedsBackpressureHighWater,
} from "./backpressure";

// Helper-level coverage: inflating a real socket's bufferedAmount past
// 4 MiB against a localhost peer is not deterministic, so the guard
// predicate is pinned here and both call sites (metaClient sendAudio,
// session TTS onAudio) share it.
test("backpressure high-water is 4 MiB and the guard triggers strictly above it", () => {
  assert.equal(BACKPRESSURE_HIGH_WATER_BYTES, 4 * 1024 * 1024);
  assert.equal(exceedsBackpressureHighWater(0), false);
  assert.equal(exceedsBackpressureHighWater(BACKPRESSURE_HIGH_WATER_BYTES), false);
  assert.equal(exceedsBackpressureHighWater(BACKPRESSURE_HIGH_WATER_BYTES + 1), true);
});
