/**
 * Enclave speech relay (ENC-1163): a Cloud Run WebSocket service that
 * streams dictation audio to Muse Voice Transcribe realtime (STT)
 * and text to streaming TTS (Fish Audio on the Provided branch, the
 * vault-resolved provider on BYOK), returning verbatim partials/finals
 * (STT) or MP3 chunks (TTS).
 *
 * Deployed `--allow-unauthenticated` at the IAM layer because an app
 * client cannot present a Google identity token from a Firebase
 * session; every session is verified in-band (revocation-checked ID
 * token in the start frame) plus entitlement and the shared
 * `inferenceProxy` rate-limit bucket before any upstream socket
 * opens. The Provided keys (META_API_KEY, FISH_API_KEY) exist
 * only here, mounted from Secret Manager; BYOK vault keys are
 * unwrapped in-process via Cloud KMS and metered never.
 *
 * Environment:
 * - PORT: set by Cloud Run (default 8080).
 * - META_API_KEY / FISH_API_KEY: Provided-branch upstream keys,
 *   mounted from Secret Manager (`--set-secrets`). Absent key =
 *   sessions fail with `cloud-unconfigured`. The Provided TTS voice
 *   is the fixed Fish Sarah reference; there is no env override.
 * - BYOK_KMS_KEYRING / BYOK_KMS_KEY: vault envelope key names
 *   (defaults mirror functions/src/inference/byokKms.ts).
 * - GOOGLE_CLOUD_PROJECT / GCLOUD_PROJECT: Firebase project id
 *   (default enclave-497101).
 */
import { createServer, type IncomingMessage } from "node:http";
import { randomUUID } from "node:crypto";
import { WebSocketServer } from "ws";
import { getApp, getApps, initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import {
  assertUserEntitled,
  getEntitlementDocs,
} from "../../functions/src/entitlement/assertEntitled";
import { createGcpKmsEnvelopeClient } from "../../functions/src/inference/byokKms";
import { createFirestoreByokVaultStore } from "../../functions/src/inference/byokVaultStore";
import { createFirestoreUsageLedgerRepository } from "../../functions/src/inference/usageLedgerFirestore";
import { createUsageMeter } from "../../functions/src/inference/usageMeter";
import {
  createFirestoreCallableRateLimiter,
  INFERENCE_PROXY_RATE_LIMIT,
} from "../../functions/src/security/callableGuard";
import { createFirebaseAuthVerifier } from "./auth";
import { createFishSession } from "./fishClient";
import { createGoogleTtsSession } from "./googleTtsClient";
import { createMetaSession } from "./metaClient";
import { createOpenAiTtsSession } from "./openaiTtsClient";
import { handleClientSocket, type SessionLog } from "./session";
import { createVaultCredentialLoader } from "./vault";
import { createXaiSession, DEFAULT_XAI_VOICE } from "./xaiClient";

const log: SessionLog = (event, fields) => {
  // Relay logs carry reason codes, durations and byte counts only:
  // never tokens, keys, transcript text, TTS text, or audio. Shared
  // functions ledger code imported into this process may additionally
  // log uid/reservation identifiers on its allowance/settle paths —
  // identifiers only, never tokens, transcripts, or keys.
  console.log(JSON.stringify({ event, ...fields }));
};

function main() {
  const projectId =
    process.env.GOOGLE_CLOUD_PROJECT ?? process.env.GCLOUD_PROJECT ?? "enclave-497101";
  if (getApps().length === 0) {
    initializeApp({ projectId });
  }
  const app = getApp();
  const firestore = getFirestore(app);

  const verifyAuth = createFirebaseAuthVerifier(getAuth(app));
  const rateLimiterCore = createFirestoreCallableRateLimiter(firestore);
  const meter = createUsageMeter({
    repo: createFirestoreUsageLedgerRepository(firestore),
    getEntitlementDocs,
    nowMs: () => Date.now(),
    newReservationId: () => randomUUID(),
    // Sessions cap at 11 minutes; holds outlive them with margin.
    holdTtlMs: 30 * 60_000,
  });
  const loadVaultCredential = createVaultCredentialLoader({
    store: createFirestoreByokVaultStore(firestore),
    kms: createGcpKmsEnvelopeClient({
      projectId,
      keyring: process.env.BYOK_KMS_KEYRING ?? "enclave-byok",
      key: process.env.BYOK_KMS_KEY ?? "byok-credential-key",
    }),
  });
  // BYOK xAI fallback voice only; Provided sessions ignore it (Fish Sarah).
  const defaultTtsVoice = DEFAULT_XAI_VOICE;

  const server = createServer((req, res) => {
    if (req.method === "GET" && (req.url === "/" || req.url === "/healthz")) {
      res.writeHead(200, { "content-type": "text/plain" });
      res.end("ok");
      return;
    }
    res.writeHead(404, { "content-type": "text/plain" });
    res.end("not found");
  });

  // maxPayload bounds every frame before any handler sees it: control
  // frames are tiny and mic chunks are a few KB, so 1 MB is generous.
  const wss = new WebSocketServer({ noServer: true, maxPayload: 1_000_000 });
  server.on("upgrade", (req: IncomingMessage, socket, head) => {
    const path = (req.url ?? "").split("?")[0];
    if (path !== "/v1/speech/realtime") {
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      handleClientSocket(ws, {
        verifyAuth,
        assertEntitled: (uid) => assertUserEntitled(uid),
        rateLimiter: {
          assertAndRecord: (uid, nowMs) =>
            rateLimiterCore.assertAndRecord(uid, INFERENCE_PROXY_RATE_LIMIT, nowMs),
        },
        loadVaultCredential,
        meter,
        getProvidedApiKey: (kind) =>
          kind === "stt" ? process.env.META_API_KEY : process.env.FISH_API_KEY,
        metaFactory: createMetaSession,
        ttsFactories: {
          fish: createFishSession,
          xai: createXaiSession,
          openai: createOpenAiTtsSession,
          google: createGoogleTtsSession,
        },
        defaultTtsVoice,
        log,
      });
    });
  });

  const port = Number(process.env.PORT ?? 8080);
  server.listen(port, () => {
    log("relay.listening", { port, projectId });
  });
}

if (require.main === module) {
  main();
}
