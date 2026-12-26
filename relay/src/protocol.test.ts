import { test } from "node:test";
import assert from "node:assert/strict";
import { parseClientFrame } from "./protocol";

test("stt start frame trims and dedupes keywords", () => {
  const frame = parseClientFrame(
    JSON.stringify({
      type: "start",
      kind: "stt",
      idToken: "tok",
      keywords: [" Enclave ", "", "Enclave", "relay"],
    }),
  );
  assert.deepEqual(frame, {
    type: "start",
    kind: "stt",
    idToken: "tok",
    keywords: ["Enclave", "relay"],
  });
});

test("tts start frame carries credentialId, voice, and optional model, no keywords", () => {
  const frame = parseClientFrame(
    JSON.stringify({
      type: "start",
      kind: "tts",
      idToken: "tok",
      credentialId: "cred-1",
      voice: "ara",
      model: "tts-1",
    }),
  );
  assert.deepEqual(frame, {
    type: "start",
    kind: "tts",
    idToken: "tok",
    credentialId: "cred-1",
    voice: "ara",
    model: "tts-1",
    keywords: [],
  });
});

test("start frame rejects bad kind, blank token, extra keys, stt voice, stt model, tts keywords, bad model", () => {
  assert.equal(
    parseClientFrame(JSON.stringify({ type: "start", kind: "both", idToken: "tok" })),
    null,
  );
  assert.equal(
    parseClientFrame(JSON.stringify({ type: "start", kind: "stt", idToken: "  " })),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "stt", idToken: "tok", apiKey: "nope" }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "stt", idToken: "tok", voice: "ara" }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "stt", idToken: "tok", model: "whisper-1" }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", model: "  " }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", model: "x".repeat(129) }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", model: "../secret" }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", model: "tts-1?x=1" }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", keywords: ["x"] }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "tts", idToken: "tok", provider: "openai" }),
    ),
    null,
  );
});

test("start frame rejects over-limit keywords (cap after trim/dedupe)", () => {
  const padded = `  ${"x".repeat(63)}  `;
  assert.deepEqual(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "stt", idToken: "t", keywords: [padded] }),
    ),
    { type: "start", kind: "stt", idToken: "t", keywords: ["x".repeat(63)] },
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({
        type: "start",
        kind: "stt",
        idToken: "t",
        keywords: Array.from({ length: 101 }, (_, i) => `k${i}`),
      }),
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      JSON.stringify({ type: "start", kind: "stt", idToken: "t", keywords: ["x".repeat(65)] }),
    ),
    null,
  );
});

test("text frame validates utterance and voice", () => {
  assert.deepEqual(parseClientFrame('{"type":"text","text":"hello"}'), {
    type: "text",
    text: "hello",
  });
  assert.deepEqual(parseClientFrame('{"type":"text","text":"hello","voice":"eve"}'), {
    type: "text",
    text: "hello",
    voice: "eve",
  });
  assert.equal(parseClientFrame('{"type":"text","text":"  "}'), null);
  assert.equal(parseClientFrame('{"type":"text","text":""}'), null);
  assert.equal(
    parseClientFrame(JSON.stringify({ type: "text", text: "x".repeat(4097) })),
    null,
  );
  assert.equal(parseClientFrame('{"type":"text","text":"hi","extra":1}'), null);
});

test("finish and cancel frames carry no payload", () => {
  assert.deepEqual(parseClientFrame('{"type":"finish"}'), { type: "finish" });
  assert.deepEqual(parseClientFrame('{"type":"cancel"}'), { type: "cancel" });
  assert.equal(parseClientFrame('{"type":"finish","extra":1}'), null);
});

test("credentialId must match the vault-minted charset (no slashes, dots, %, whitespace)", () => {
  for (const bad of ["../../x", "a/b", "..", "%2e%2e", "has space", "a.b", "a%20b", ""]) {
    assert.equal(
      parseClientFrame(
        JSON.stringify({ type: "start", kind: "stt", idToken: "tok", credentialId: bad }),
      ),
      null,
      `credentialId ${JSON.stringify(bad)} must be rejected`,
    );
  }
  // randomUUID-shaped ids (the only legitimate wire values) pass.
  assert.notEqual(
    parseClientFrame(
      JSON.stringify({
        type: "start",
        kind: "stt",
        idToken: "tok",
        credentialId: "3f8a2c1e-9b4d-4e5f-a6b7-c8d9e0f1a2b3",
      }),
    ),
    null,
  );
});

test("duplicate allowlisted keys in the raw frame are rejected", () => {
  assert.equal(
    parseClientFrame(
      '{"type":"start","kind":"stt","idToken":"tok","credentialId":"a","credentialId":"b"}',
    ),
    null,
  );
  assert.equal(
    parseClientFrame(
      '{"type":"start","kind":"tts","idToken":"tok","model":"a","model":"b"}',
    ),
    null,
  );
  assert.equal(
    parseClientFrame('{"type":"text","text":"one","text":"two"}'),
    null,
  );
  // Key-like text inside a string value is not a duplicate key.
  assert.deepEqual(
    parseClientFrame('{"type":"text","text":"say \\"credentialId\\": \\"x\\" twice"}'),
    { type: "text", text: 'say "credentialId": "x" twice' },
  );
  // Keywords array strings are values at depth 2, not top-level keys.
  assert.notEqual(
    parseClientFrame(
      '{"type":"start","kind":"stt","idToken":"tok","keywords":["\\"type\\":\\"x\\""]}',
    ),
    null,
  );
});

test("malformed frames are rejected", () => {
  assert.equal(parseClientFrame("not json"), null);
  assert.equal(parseClientFrame('{"type":"bogus"}'), null);
  assert.equal(parseClientFrame("[]"), null);
  assert.equal(parseClientFrame("null"), null);
});
