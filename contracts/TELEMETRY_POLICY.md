# TELEMETRY_POLICY.md

Scope: telemetry emission, consent/redaction gates, and the OTLP export path.
Canon: `contracts/gospel/engineering/failures.md` (failure classification,
one home per record); adopted telemetry profile in
`contracts/gospel/reference/observability.md`. This file keeps Enclave's
adopted controls as binding local rules. Enforce with
`ARCHITECTURE_RULES.md` and `INFERENCE_RULES.md`.

## Two systems — do not conflate

| System | Contents | Destination |
|---|---|---|
| Turn telemetry (`message_inference_telemetry`) | Per-message provider/model/token/cost accounting for in-app usage views | Local Room, synced to Firestore. Not OTLP. |
| Operational telemetry (`telemetry_events` outbox) | Outcome/metric events via `TelemetryEventPort`, outer layers only | OTLP logs/metrics → Grafana Cloud via `otelProxy` |

Operational event kinds: `InferenceOutcome` and `ToolOutcome` (logs),
`OperationOutcome` (dual-signal log + counter; see below), `ProviderMetric`
(metrics histogram). The `ExceptionRecord` type and its
outbox/OTLP plumbing remain in the codebase pending ENC-281 removal, but no
record is written from `recordExceptionalFailure` (ENC-672; see below).
Every record carries event id/type attributes; traces are not
emitted (tracing disabled in the SDK). Severity is never reclassified in
export: expected failures are outcome values, not crashes or alerts.

## Consent, entitlement, redaction

- **Opt-in only.** Automatic error tracking defaults off. While opted out:
  nothing persists to the outbox (dropped at `persist`), the upload scheduler
  is cancelled, Crashlytics collection is disabled, and the SDK header
  supplier withholds `Authorization` so buffered records are not delivered.
- **Entitled + signed in + opted in** is required to export. Client scheduler/
  worker no-op while `NotEntitled`; the proxy re-checks (401 unauthenticated,
  403 not entitled). Pre-login crashes deliberately do not phone home.
- **Redaction before persistence and again at emit.** `TelemetryPiiScrubber`
  runs when the outbox entity is encoded (all event kinds) and the OTel
  emitter scrubs every string attribute and payload before the SDK.
  Transport/emit failure logs are scrubbed; tokens/payloads are never logged.
  Scrubbed classes include API keys/token formats, bearer values, emails,
  card numbers, and home/user paths.
- **Retention:** outbox capped at 50,000 rows, oldest-first eviction; uploaded
  rows deleted by the worker; account deletion removes server rate-limit state.

## Exceptional-failure routing (ENC-672, decided)

Crashlytics is the single home for exceptional failure records
(`contracts/gospel/engineering/failures.md`; profile:
`contracts/gospel/reference/observability.md`). `recordExceptionalFailure`
delegates through `TelemetryLoggingAdapter` to `AndroidLoggingAdapter`,
which reports to Crashlytics only when automatic error tracking is opted
in, after scrubbing (`TelemetryPiiScrubber`); with the gate off, nothing
reaches Crashlytics and no OTLP record is emitted either. No persisted
`ExceptionRecord` is written from this path. OTel gets at most a bare
`enclave.exceptional.occurred` counter for rate alerting; that counter
lands with ENC-840/ENC-281 and is not built here. `error()` and `warning()`
remain strictly local Logcat in both adapters. The `ExceptionRecord` type,
its Room/outbox plumbing, and `ExceptionRecordFactory` stay untouched
(schema lock) until ENC-281 removes them.

## Operation outcomes and correlation (ENC-840)

`OperationOutcome` is the structured outcome event for bounded business
operations outside inference/tool calls (downloads, sync, session starts):
a bounded dot-separated `operation.name` (never user input, URLs or paths),
an outcome (`success`/`failure`, both emitted so rates have denominators),
and on failure a `FailureClassification` plus a bounded `OperationErrorType`
code (`error.type`). Log severity is derived, never caller-chosen: success
`INFO`, expected failure `WARN`, exceptional failure `ERROR` — expected
failures never page. The log record also carries scrubbed `error.message`
(log-only), optional `latency.ms` / `retry.attempt` / `is.terminal`, and the
correlation attributes below. Persistence reuses the existing outbox entity
(new `OPERATION_OUTCOME` kind inside the existing payload column; no schema
change) with the usual consent drop at persist and redaction before storage.

Each outcome also increments the `enclave.operation.outcomes` counter
(`OtelTelemetryEmitter.OPERATION_OUTCOMES_INSTRUMENT`) with a strict metric
attribute allowlist: `operation.name`, `operation.outcome`, and on failure
only `enclave.failure.class` and `error.type`. Successes omit the failure
attributes rather than inventing sentinel values. `error.message`, session,
correlation and install values, URLs and paths never appear on metric
attributes (cardinality guard in `OtelTelemetryEmitterTest`).

Correlation attributes (`TelemetryCorrelationProvider`, app-shell impl in
`:app`): `session.id` is a per-launch UUID generated once per process;
`app.version` is `BuildConfig.VERSION_NAME`; `enclave.install.id_hash` is the
full lowercase-hex SHA-256 of `INSTALL_SALT + ":" + install-scoped UUID`
(`TelemetryCorrelationProviderImpl.INSTALL_SALT` / `hashInstallId`), where
the UUID is generated once and held in the settings DataStore — the raw id
never leaves the device, and salt+id rotate together on reinstall. Clearing
the key on account deletion is future work, not implemented in ENC-840. `correlation.id` is the short
`XXXX-XXXX` support reference from `CorrelationIdGenerator` (8 chars,
uppercase alphanumeric excluding `0/O/1/I`), stamped when the emitting
boundary supplies one. The same session/install/version values are mirrored
as Crashlytics custom keys on the `recordExceptionalFailure` path only
(`AndroidLoggingAdapter`); expected failures never reach Crashlytics.

## Export proxy (`otelProxy`)

```text
TelemetryUploadWorker (Room outbox, batches of 100)
  -> OtelTelemetryEmitter (OTel Android SDK, disk-buffered)
  -> POST {base}/v1/logs | /v1/metrics   Authorization: Bearer <Firebase ID token>
  -> otelProxy (functions/src/telemetry/otelProxy.ts)
       verifyIdToken -> assertUserEntitled -> per-user rate limit
       -> forward body + content type unchanged
  -> Grafana Cloud OTLP   Authorization built server-side (Secret Manager)
```

Proxy rules (covered by `otelProxy.test.ts`): POST only (405); paths ending
`/v1/logs|traces|metrics` (404); protobuf/JSON content types (415); empty
body (400); body over the `MAX_OTLP_PROXY_BODY_BYTES` cap (413) — structural
rejections precede auth; 401/403 as above; rate limited (429); upstream
failure generic 502 with no secret material. No Grafana credential ships in
repo or APK: the key lives in Secret Manager
(`OTEL_EXPORTER_OTLP_API_KEY`), the endpoint is a deploy-time parameter.
App Check must not be wired — Play Integrity attestation does not exist for a
sideloaded app; Firebase Auth + entitlement + rate limiting are the controls.

Rotate: `firebase functions:secrets:set OTEL_EXPORTER_OTLP_API_KEY --project enclave-497101`
Deploy (scoped only): `firebase deploy --only functions:otelProxy --project enclave-497101`
Verify after deploy: unauthenticated POST → 401, non-entitled → 403, and an
actual entitled data point visible in Grafana (not just HTTP 200).

## Enforcement

| Rule | Gate |
|---|---|
| No Grafana credential in repo/APK | Build-script assertions; `BuildConfig` carries no telemetry fields |
| Proxy auth/limits/passthrough | `otelProxy.test.ts` |
| Emission shape + emit-path scrubbing | `OtelTelemetryEmitterTest` |
| Consent/entitlement gate positions | `Telemetry001DataTddRedTest` |
| SDK is the only OTLP implementation | No hand-rolled encoder/transport may return |

Numeric limits (`MAX_ROWS`, proxy byte/rate caps, instrument/attribute keys)
are restatements — the named constants are canonical; tuning one updates
this file in the same change. Weakening any row needs its own ticket.