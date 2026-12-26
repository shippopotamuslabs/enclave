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
import { createVaultCredentialLoader } from "./vault";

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

test("STT loader unwraps matching meta credential", async () => {
  const record = await recordFor("meta", "meta-secret-key");
  const load = createVaultCredentialLoader({
    store: await fakeStore("uid-1", [record]),
    kms: fakeKms,
  });
  assert.deepEqual(await load("uid-1", "cred-1", "stt"), {
    ok: true,
    kind: "stt",
    provider: "meta",
    apiKey: "meta-secret-key",
  });
});

test("STT loader returns credential_not_found on provider mismatch and missing credential", async () => {
  const record = await recordFor("xai", "xai-secret-key");
  const load = createVaultCredentialLoader({
    store: await fakeStore("uid-1", [record]),
    kms: fakeKms,
  });
  assert.deepEqual(await load("uid-1", "cred-1", "stt"), {
    ok: false,
    reason: "credential_not_found",
  });
  assert.deepEqual(await load("uid-1", "no-such-id", "stt"), {
    ok: false,
    reason: "credential_not_found",
  });
});

test("TTS loader resolves xai, openai, and google credentials", async () => {
  const xaiRecord = await recordFor("xai", "xai-key");
  const openaiRecord = { ...(await recordFor("openai", "openai-key")), id: "cred-openai" };
  const googleRecord = { ...(await recordFor("google", "google-key")), id: "cred-google" };
  const load = createVaultCredentialLoader({
    store: await fakeStore("uid-1", [xaiRecord, openaiRecord, googleRecord]),
    kms: fakeKms,
  });

  assert.deepEqual(await load("uid-1", xaiRecord.id, "tts"), {
    ok: true,
    kind: "tts",
    provider: "xai",
    apiKey: "xai-key",
  });
  assert.deepEqual(await load("uid-1", openaiRecord.id, "tts"), {
    ok: true,
    kind: "tts",
    provider: "openai",
    apiKey: "openai-key",
  });
  assert.deepEqual(await load("uid-1", googleRecord.id, "tts"), {
    ok: true,
    kind: "tts",
    provider: "google",
    apiKey: "google-key",
  });
});

test("TTS loader returns unsupported_provider for unservable providers and credential_not_found when missing", async () => {
  const anthropicRecord = { ...(await recordFor("anthropic", "anth-key")), id: "cred-anth" };
  const metaRecord = { ...(await recordFor("meta", "meta-key")), id: "cred-meta" };
  const load = createVaultCredentialLoader({
    store: await fakeStore("uid-1", [anthropicRecord, metaRecord]),
    kms: fakeKms,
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
});

test("a throwing store.get maps to credential_not_found instead of throwing", async () => {
  const throwingStore: ByokVaultStore = delegatingByokVaultStore(
    new InMemoryByokVaultStore(),
    {
      async get() {
        throw new Error("Invalid document reference. ...");
      },
    },
  );
  const load = createVaultCredentialLoader({ store: throwingStore, kms: fakeKms });
  assert.deepEqual(await load("uid-1", "../../x", "stt"), {
    ok: false,
    reason: "credential_not_found",
  });
});

test("seal/open roundtrip matches functions' envelope (sanity)", async () => {
  const record = await recordFor("meta", "roundtrip-key");
  assert.equal(await openByokApiKey(fakeKms, record), "roundtrip-key");
});
