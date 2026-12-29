# Enclave speech relay (ENC-1163)

Cloud Run WebSocket service that streams live dictation audio from the
Enclave app to Muse Voice Transcribe realtime (STT) and app text to
streaming TTS (Fish Audio S3 Pro on the Provided branch; the
vault-resolved provider on BYOK), returning verbatim partials/finals
(STT) or MP3 chunks (TTS). Streaming only — there is no one-shot
variant here; the one-shot functions (`providedTranscription`,
`providedTts`) keep their own lanes.

The client-facing protocol is documented in `src/protocol.ts`; the
Meta realtime handling in `src/metaClient.ts` (ported from the
Bloviate relay, BLO-235); the Fish handling in `src/fishClient.ts`
(Provided branch); the xAI handling in `src/xaiClient.ts` (BYOK,
mirroring Android `XAiTtsWebSocket.buildUrl`, MP3 variant).

## How a session picks its key

The client just opens a relay session. The server decides:

- `credentialId` present in the start frame → **BYOK vault branch**:
  the credential at `users/{uid}/byokCredentials/{id}` is loaded
  and its key unwrapped in-process via Cloud KMS. For STT the
  provider must be `meta` (mismatch answers `credential_not_found`,
  indistinguishable from a missing credential). For TTS the relay
  resolves the provider directly from the vault record (`xai`,
  `openai`, or `google`); any other provider fails closed with
  `unsupported_provider`. Unmetered — no ledger writes at all.
- `credentialId` absent → **Provided branch**: the GCP-held key
  (`META_API_KEY` for STT, `FISH_API_KEY` for TTS, mounted from
  Secret Manager) is used and the session is metered against the
  shared usage ledger (see Metering). For TTS, Provided always runs
  Fish Audio S3 Pro on the fixed Sarah reference voice; any
  client-suggested provider, `voice`, or `model` is ignored (legacy
  clients sending an xAI voice slug keep working).

The TTS `ready` frame carries `format`: `"mp3"` for Fish, xAI, and
OpenAI (streamed chunks), or `"pcm16_24k"` for Google Gemini (chunked
24 kHz PCM16 absorbed server-side behind the same binary frame
stream). The client never names a provider or holds a key.

Every session is gated identically before any upstream socket opens:
revocation-checked Firebase ID token (in the start frame) →
entitlement (`assertEntitled` override-doc semantics, imported from
functions) → the shared `inferenceProxy` rate-limit bucket →
key resolution → ledger reserve (Provided only).

## Metering (Provided branch only)

Uses functions' shared ledger core (`usageLedger`/`usageMeter`,
imported — one pool, one implementation):

- **STT**: reserve 60,000 micro-USD (a maximum-length session: the
  600-second session byte cap × the placeholder 100 micro-USD/second,
  from `src/metering.ts`, aligned with the one-shot broker's whisper
  placeholder); settle by actual session audio duration
  (seconds × 100), always ≤ the reserve by construction. Placeholder
  — retune when real Meta pricing is confirmed.
- **TTS (Provided/Fish)**: 15 micro-USD per UTF-8 byte actually sent
  upstream (the published Fish S3 Pro rate: $15 per 1M UTF-8 bytes;
  multibyte characters bill by byte). Reserve is the worst case the
  utterance cap allows (4,096 chars × 4 bytes × 15 = 245,760), so
  settle never exceeds the reserve.
- Failure before the first transcript/audio byte releases the hold;
  failure (or cancel) after bytes flowed settles with outcome
  `aborted` — the upstream already metered what was delivered.

## Guarantees

- No upstream key ever reaches the APK. Provided keys exist only in
  this service's Secret Manager mounts; vault keys exist only
  unwrapped in-process for the life of one session.
- Partials and TTS text are forwarded verbatim, never stored or
  logged. Relay logs carry reason codes, kind/branch, durations and
  byte counts only — never tokens, keys, transcript text, TTS text,
  or audio, and never provider error payloads. (Shared functions
  ledger code imported into this process may additionally log
  uid/reservation identifiers on its allowance/settle paths —
  identifiers only, never tokens, transcripts, or keys.)
- Cancel or disconnect aborts the upstream immediately and produces
  no final/done frame.
- Vault enrollment accepts provider `meta` (functions
  `byokProviderMatrix` row with an empty chat allowlist — chat proxy
  semantics unchanged; Android enrollment UI lands in ENC-1166).

## Deploy

The relay compiles shared cores from `../functions/src`, so the image
builds from the **repo root** context, not from `relay/`:

```sh
# from the repo root
gcloud builds submit --config relay/cloudbuild.yaml .
gcloud run deploy enclave-speech-relay \
  --image us-central1-docker.pkg.dev/enclave-497101/cloud-run-source-deploy/enclave-speech-relay:latest \
  --project enclave-497101 \
  --region us-central1 \
  --allow-unauthenticated \
  --service-account enclave-speech-relay@enclave-497101.iam.gserviceaccount.com \
  --set-secrets META_API_KEY=META_API_KEY:latest,FISH_API_KEY=FISH_API_KEY:latest \
  --min-instances 0 --max-instances 2 \
  --concurrency 20 --timeout 3600 \
  --cpu 1 --memory 512Mi
```

Notes for the deployer:

- The Provided TTS voice is the fixed Fish Sarah reference
  (`src/fishClient.ts`); there is no env override. The BYOK xAI
  fallback voice remains the app's xAI default (`eve`).
- The service runs as the dedicated
  `enclave-speech-relay@enclave-497101.iam.gserviceaccount.com`
  identity (not the shared functions ledger SA). Before first deploy,
  grant that service account:
  - `roles/datastore.user` (Firestore ledger/vault access),
  - `roles/firebaseauth.viewer` (revocation-checked token verification),
  - Secret Manager Secret Accessor (`roles/secretmanager.secretAccessor`)
    on `META_API_KEY` and `FISH_API_KEY`,
  - `roles/cloudkms.cryptoKeyEncrypterDecrypter` on the BYOK key, when
    that key is created, for vault unwraps.
- Scales to zero when idle. The stable URL is the Cloud Run URL's
  `/v1/speech/realtime` path over wss.

## Tests

```sh
npm ci
npm test
```

Tests run entirely against localhost fake Meta/xAI/Fish upstream
WebSocket servers with the real functions ledger core over its
in-memory repository — no live keys or network.
