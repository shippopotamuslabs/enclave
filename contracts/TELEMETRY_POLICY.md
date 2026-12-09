# TELEMETRY_POLICY.md
**Enclave – Telemetry Policy Contract v1.0 (ENC-314)**

Local Enclave material implementing the emission canon in
`contracts/gospel/CODE-STYLE-GOSPEL.md` §11 (failure classification and
export authentication). This document describes the shipped design; it is
not a risk acceptance. The former embedded Grafana Cloud key arrangement
is eliminated, not accepted: no Grafana credential exists in the APK or
the repo (ENC-482).

Always enforce together with `ARCHITECTURE_RULES.md` and
`INFERENCE_RULES.md`.

> **v1.0 adoption (ENC-314, under Sean's explicit 2026-12-09 Contract Waiver for this adoption):** this contract, its routing row in `AGENTS.md` §1, and its back-reference in `ARCHITECTURE_RULES.md` are adopted under that waiver.

---

## 1. What is emitted

Two distinct telemetry systems exist. Do not conflate them.

| System | Contents | Destination |
|---|---|---|
| Turn telemetry (`message_inference_telemetry`) | Per-message provider/model/token/cost accounting for the in-app usage views | Local Room, synced to Firestore via the sync feed. **Not** part of the OTLP export. |
| Operational telemetry (`telemetry_events` outbox) | Outcome and metric events emitted through `TelemetryEventPort` from the outer layers only | OpenTelemetry logs/metrics export to Grafana Cloud via the `otelProxy` function (ENC-482, ENC-313). |

Operational events, and how each is exported:

| Event kind | Export | Structured attributes (selected) |
|---|---|---|
| `InferenceOutcome` | OTLP log record, body `INFERENCE_OUTCOME` | `provider`, `model.id`, `latency.ms`, `token.count`, `cost.usd`, `success`, `error.message` |
| `ToolOutcome` | OTLP log record, body `TOOL_OUTCOME` | `tool.name`, `provider`, `model.id`, `latency.ms`, `success`, `error.message` |
| `ExceptionRecord` | OTLP log record, body `EXCEPTION_RECORD`, at the record's severity | `exception.tag`, `exception.message`, `exception.type`, `exception.stacktrace` |
| `ProviderMetric` | OTLP metrics signal, histogram `enclave.provider.metric` (`PROVIDER_METRIC_INSTRUMENT`) | `provider`, `metric.name`, `base.url` |

Every log record also carries `enclave.event.id`, `enclave.event.type`,
and (during the transition) the full scrubbed `enclave.event.payload`.
Resource attributes come from the SDK's Android resource (service name,
device/OS). Traces are not emitted; the SDK is initialized with tracing
disabled.

Severity is the domain record's own severity, end to end. Expected
failures (provider rejections, tool errors) are outcome values with
`success=false` at their recorded severity — emission never reclassifies
them, and nothing in the export path alerts or crashes. Routing of
exception records to Crashlytics as their primary home (with the single
bare counter in OTel) is the observability-canon home defined in the
gospel §11; until that lands (ENC-311/312), exception records continue
to ride the OTel stream exactly as `EXCEPTION_RECORD` logs above. No
event is sent to both homes.

## 2. Consent gate and redaction

- **Opt-in only.** Automatic error tracking defaults to **off**
  (`AUTOMATIC_ERROR_TRACKING_ENABLED`, default `false`). While opted
  out: nothing is persisted to the outbox (the repository drops events
  at `persist`), the upload scheduler is cancelled, Crashlytics
  collection is disabled, and pending uploads are not attempted.
- **Redaction before persistence.** All four event kinds pass through
  `TelemetryPiiScrubber` when the outbox entity is encoded
  (mapper-level redactor, including `ProviderMetric` fields). The
  scrubber removes API keys and known token formats (including `glc_`
  Grafana tokens and bare JWTs), `Authorization`/bearer
  values, emails, card numbers, and unix home/user paths.
- **Redaction again at emit.** The OTel emitter scrubs every string
  attribute and the transition payload attribute before handing records
  to the SDK, so a raw outbox row cannot leak a secret even if it
  bypassed the mapper. Transport/emit failure logs are scrubbed the
  same way; ID tokens and payloads are never logged.
- **Export-time gate.** The SDK header supplier withholds the
  `Authorization` header while opted out or not entitled, so records
  the SDK buffered while opted in are not delivered in those states.
- **Local retention.** The outbox is a local Room table capped at
  50,000 rows (`MAX_ROWS`) with oldest-first eviction; uploaded rows
  are deleted by the worker. Account deletion (`deleteUserAccount`)
  removes the user's server-side rate-limit state.

## 3. Entitlement gate

Telemetry exported to Grafana flows only for users who are **signed in,
entitled, and opted in**:

- Client: the upload scheduler and worker no-op (and cancel pending
  work) while the entitlement state is `NotEntitled`.
- Server: `otelProxy` verifies the Firebase ID token, then asserts the
  Stripe entitlement (the ENC-240 `assertUserEntitled` gate) before
  forwarding. Non-entitled callers receive `403`; unauthenticated
  callers receive `401`.

Accepted consequence: pre-login crashes do not phone home. There is
deliberately no anonymous export path.

## 4. Export-auth arrangement (the proxy)

Enclave now matches the authenticated-collector pattern: the export
path authenticates every request, and no write credential ships in the
artifact. (The gospel's legacy embedded-key pattern is gone.)

```
TelemetryUploadWorker (Room outbox, batches of 100)
  -> OtelTelemetryEmitter (OpenTelemetry Android SDK, disk-buffered)
  -> POST {base}/v1/logs | /v1/metrics
       Authorization: Bearer <Firebase ID token>   (cached, refreshed per emit)
  -> otelProxy  (Gen 2 HTTPS function, functions/src/telemetry/otelProxy.ts)
       verifyIdToken -> assertUserEntitled -> per-user rate limit
       -> forward raw body + content type, unchanged
  -> Grafana Cloud OTLP endpoint
       Authorization: <built server-side from Secret Manager key>
```

Proxy rules (all covered by `otelProxy.test.ts`):

- `POST` only (`405`); paths must end `/v1/logs|traces|metrics` (`404`);
  content type `application/x-protobuf` or `application/json` (`415`);
  empty body `400`; body over 256 KiB (`MAX_OTLP_PROXY_BODY_BYTES`)
  `413` — structural rejections
  happen before auth and forward nothing.
- Missing/invalid Bearer token `401`; not entitled `403`; rate limited
  (`OTEL_PROXY_RATE_LIMIT`, 60/hour) `429`; upstream failure generic
  `502` (no secret material in any response or log line).
- Forwarding is near-passthrough: payload bytes and content type are
  preserved (protobuf and JSON both accepted, byte-exact); successful
  upstream responses pass through.
- The Grafana key lives in GCP Secret Manager
  (`OTEL_EXPORTER_OTLP_API_KEY`, bound via `defineSecret`); the upstream
  endpoint is a deploy-time parameter
  (`OTEL_EXPORTER_OTLP_ENDPOINT`, see `functions/.env.example`).
  **App Check is not used and must not be wired**: Enclave is sideloaded
  and never distributed via Google Play, so Play Integrity attestation
  does not exist for this app. Firebase Auth + entitlement + rate
  limiting are the abuse controls.

**Key rotation:** `firebase functions:secrets:set OTEL_EXPORTER_OTLP_API_KEY --project enclave-497101` — no app release involved.

**Deploy (scoped; never a full-functions deploy for this change):**

```
firebase deploy --only functions:otelProxy --project enclave-497101
```

Verify after deploy: unauthenticated POST returns `401`, a
non-entitled token returns `403`, and an entitled user's telemetry is
visible in Grafana (an actual data point, not just HTTP 200).

## 5. Enforcement

| Rule | Gate |
|---|---|
| No Grafana credential in repo/APK | App build-script assertions (ENC-354 tests) + grep evidence in the ENC-482 PR; `BuildConfig` carries no telemetry fields |
| Proxy auth/entitlement/abuse behavior | `functions/src/telemetry/otelProxy.test.ts` (401/403/429/413/415/passthrough cases) |
| Structured emission + emit-path scrubbing | `OtelTelemetryEmitterTest` (attributes, severity preservation, `glc_`/email non-leakage, metric signal) |
| Consent/entitlement gating positions unchanged | `Telemetry001DataTddRedTest` (scheduler/worker/repository gate cases) |
| SDK is the only OTLP implementation | Hand-rolled encoder/transport deleted (ENC-313); no `TelemetryOtlpJsonEncoder`-style code may return |

A change that weakens any row needs its own ticket; a change that
re-embeds a credential in the client is a contract violation, not a
configuration choice. The numeric limits above are restatements: their
canonical homes are the named constants (`MAX_OTLP_PROXY_BODY_BYTES`,
`OTEL_PROXY_RATE_LIMIT`, `MAX_ROWS`, `PROVIDER_METRIC_INSTRUMENT`, and
the emitter's attribute keys) — tuning a constant requires updating
this document in the same change.
