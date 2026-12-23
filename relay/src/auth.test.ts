import { test } from "node:test";
import assert from "node:assert/strict";
import { AuthError, createFirebaseAuthVerifier } from "./auth";

test("valid token passes and verification is revocation-checked", async () => {
  const seen: Array<{ token: string; checkRevoked?: boolean }> = [];
  const verify = createFirebaseAuthVerifier({
    verifyIdToken: async (token, checkRevoked) => {
      seen.push({ token, checkRevoked });
      return { uid: "uid-1" };
    },
  });
  assert.deepEqual(await verify("good-token"), { uid: "uid-1" });
  assert.deepEqual(seen, [{ token: "good-token", checkRevoked: true }]);
});

test("missing, invalid, or uid-less tokens are rejected", async () => {
  const verify = createFirebaseAuthVerifier({
    verifyIdToken: async (token) => {
      if (token === "good-token") return { uid: "uid-1" };
      if (token === "uid-less") return { uid: "" };
      throw new Error("bad token");
    },
  });
  await assert.rejects(() => verify(""), AuthError);
  await assert.rejects(() => verify("bad-token"), AuthError);
  await assert.rejects(() => verify("uid-less"), AuthError);
});
