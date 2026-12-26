import { test } from "node:test";
import assert from "node:assert/strict";
import {
  openByokApiKey,
  sealByokApiKey,
} from "../../functions/src/inference/byokKms";
import type {
  ByokVaultCredentialRecord,
  ByokVaultStore,
} from "../../functions/src/inference/byokVaultStore";
import {
  InMemoryByokVaultStore,
  createFakeKmsEnvelopeClient,
  delegatingByokVaultStore,
} from "../../functions/src/inference/byokTestFakes";
import {
  createVaultCredentialLoader,
  createVaultKeyLoader,
  expectedVaultProvider,
} from "./vault";

/** Functions' own fake KMS: real AES-GCM roundtrip under a test master key. */
const fakeKms = createFakeKmsEnvelopeClient(Buffer.alloc(32, 7));

async function fakeStore(
  uid: string,
  records: ByokVaultCredentialRecord[],
): Promise<ByokVaultStore> {
  const store = new InMemoryByokVaultStore();
  for (const record of records) {
    await store.put(uid, record);
  }
  return store;
}

async function recordFor(provider: ByokVaultCredentialRecord["provider"], apiKey: string) {
  const sealed = await sealByokApiKey(fakeKms, apiKey);
  return {
    id: "cred-1",
    provider,
    label: "test",
    ...sealed,
    createdAtMs: 1,
  } satisfies ByokVaultCredentialRecord;
}

test("expectedVaultProvider maps kinds to vault providers", () => {
  assert.equal(expectedVaultProvider("stt"), "meta");
  assert.equal(expectedVaultProvider("tts"), "xai");
});

test("matching provider unwraps the key in-process", async () => {
  const record = await recordFor("meta", "meta-secret-key");
  const load = createVaultKeyLoader({
    store: await fakeStore("uid-1", [record]),
    kms: fakeKms,
  });
  assert.equal(await load("uid-1", "cred-1", "stt"), "meta-secret-key");
});

test("provider mismatch and missing credential both return undefined", async () => {
  const record = await recordFor("xai", "xai-secret-key");
  const load = createVaultKeyLoader({
    store: await fakeStore("uid-1", [record]),
    kms: fakeKms,
  });
  // xai credential presented for STT: indistinguishable from missing.
  assert.equal(await load("uid-1", "cred-1", "stt"), undefined);
  assert.equal(await load("uid-1", "no-such-id", "tts"), undefined);
  assert.equal(await load("uid-1", "cred-1", "tts"), "xai-secret-key");
});

test("a throwing store.get maps to undefined (credential_not_found path), not a throw", async () => {
  const throwingStore: ByokVaultStore = delegatingByokVaultStore(
    new InMemoryByokVaultStore(),
    {
      async get() {
        // e.g. the Firestore SDK rejecting an odd-segment doc id.
        throw new Error("Invalid document reference. ...");
      },
    },
  );
  const load = createVaultKeyLoader({ store: throwingStore, kms: fakeKms });
  assert.equal(await load("uid-1", "../../x", "stt"), undefined);
});

test("TTS credential loader resolves xai, openai, and google and fails closed on unservable providers", async () => {
  const xaiRecord = await recordFor("xai", "xai-key");
  const openaiRecord = { ...(await recordFor("openai", "openai-key")), id: "cred-openai" };
  const googleRecord = { ...(await recordFor("google", "google-key")), id: "cred-google" };
  const anthropicRecord = { ...(await recordFor("anthropic", "anth-key")), id: "cred-anth" };
  const metaRecord = { ...(await recordFor("meta", "meta-key")), id: "cred-meta" };

  const load = createVaultCredentialLoader({
    store: await fakeStore("uid-1", [
      xaiRecord,
      openaiRecord,
      googleRecord,
      anthropicRecord,
      metaRecord,
    ]),
    kms: fakeKms,
  });

  assert.deepEqual(await load("uid-1", xaiRecord.id, "tts"), {
    ok: true,
    provider: "xai",
    apiKey: "xai-key",
  });
  assert.deepEqual(await load("uid-1", openaiRecord.id, "tts"), {
    ok: true,
    provider: "openai",
    apiKey: "openai-key",
  });
  assert.deepEqual(await load("uid-1", googleRecord.id, "tts"), {
    ok: true,
    provider: "google",
    apiKey: "google-key",
  });
  assert.deepEqual(await load("uid-1", anthropicRecord.id, "tts"), {
    ok: false,
    reason: "unsupported_provider",
  });
  assert.deepEqual(await load("uid-1", metaRecord.id, "tts"), {
    ok: false,
    reason: "unsupported_provider",
  });
  assert.deepEqual(await load("uid-1", "missing-id", "tts"), {
    ok: false,
    reason: "credential_not_found",
  });
  // STT keeps provider mismatch indistinguishable from missing.
  assert.deepEqual(await load("uid-1", xaiRecord.id, "stt"), {
    ok: false,
    reason: "credential_not_found",
  });
  assert.deepEqual(await load("uid-1", metaRecord.id, "stt"), {
    ok: true,
    provider: "meta",
    apiKey: "meta-key",
  });
});

test("seal/open roundtrip matches functions' envelope (sanity)", async () => {
  const record = await recordFor("meta", "roundtrip-key");
  assert.equal(await openByokApiKey(fakeKms, record), "roundtrip-key");
});
