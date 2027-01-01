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
| Operational telemetry (`telemetry_events` outbox) | Outcome/metric events via the unified `Telemetry` facade, outer layers only | OTLP logs/metrics → Grafana Cloud via `otelProxy` |

Operational event kinds implement the closed `sealed interface TelemetryEvent`
(ENC-1283): `InferenceOutcome` and `ToolOutcome` (logs), `OperationOutcome`
(dual-signal log + counter; see below), and `ProviderMetric` (metrics
histogram). `DecisionTraceOutcome` (ENC-1354) is a log-only kind tracing
entitlement/routing decisions; it increments no counter. Every identifier/wire-string property on a `TelemetryEvent` (and
Phase-2 `SpanAttribute`) subtype uses a zero-cost `@JvmInline value class`
wrapper — zero raw `String`, `CharSequence`, `Throwable`, or `Any` properties
are permitted (enforced by `TelemetryConsolidationKonsistTest`). Free-form
`errorMessage` and caller-supplied `failureClass` fields were deleted in
ENC-1283; every `OperationErrorType` owns its `FailureClassification` by
construction, and `UNKNOWN` / missing reasons fail closed to `EXCEPTIONAL`
(`TRANSIENT_RETRY` is `EXPECTED` for transient worker retries;
`UNEXPECTED_FAILURE` is `EXCEPTIONAL` for explicit unexpected failures,
including non-terminal recoverable corruption such as legacy preference
migration where `isTerminal = false`).
`InferenceOutcome`, `ToolOutcome`, and `OperationOutcome` all derive both
`effectiveFailureClass` and `severity` (`INFO` success / `WARNING` expected /
`ERROR` exceptional) so contradictory states are unrepresentable.
Legacy outbox rows carrying `"errorMessage"` or `"failureClass"` keys ignore
those keys on decode and are re-encoded on emit so `enclave.event.payload` never
leaks removed fields.
There is no OTLP exception-record kind: the former
`ExceptionRecord` type and its outbox/OTLP plumbing were deleted in
ENC-281, and exceptional records live in Crashlytics via the router
(see below). Rows persisted under the legacy kind before that deletion
are consumed and dropped at upload (skipped with a local warning; the
upload worker still deletes them) so they never wedge a batch.
Every record carries event id/type attributes. Traces are emitted
since ENC-1294: `Telemetry.trace` starts a typed span from a sealed
`TraceSpan` (`SpanKind` `agent.turn`/`proxy.request`/`outbox.flush` plus
strictly typed `SpanAttribute`s — no raw strings, no exceptions), installs
its ids as a coroutine-context element so `emit` inside the block stamps
`trace_id`/`span_id` structured metadata onto the outbox row (and thus the
exported log record), and ends the span on block completion. Expected
failures mark the span through `markActiveTraceFailure` with a bounded
`OutcomeFailureReason` (wrapping `OperationErrorType`); thrown failures are
marked with the typed signal derived from the causal chain and rethrown
unchanged. Finished spans persist through the SDK disk buffer behind the
same consent gate as logs/metrics (`TelemetryImpl` starts no span while
opted out; the header supplier withholds `Authorization`) and export to
`otelProxy` `/v1/traces`. Sampling is head-based at the client
(`Sampler.alwaysOn` in `OtelSdkInitializer`): every span created under
consent is sampled; the proxy does not sample (ENC-1293) and only drops
stale spans. Every signal carries the single `service.name` resource
value `TELEMETRY_SERVICE_NAME` (`enclave`, `OtelSdkInitializer`), so Tempo
traces correlate with Loki logs by service name and `trace_id`. Severity
is never reclassified in export: expected failures are outcome values,
not crashes or alerts.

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
  Sole sanctioned exception (ENC-1294): `trace_id`/`span_id` log
  attributes are pattern-validated lowercase hex emitted unscrubbed —
  the scrubber would redact all-digit span ids as card numbers, and the
  hex charset carries no user data. Span attributes stay scrubbed.
  Transport/emit failure logs are scrubbed; tokens/payloads are never logged.
  Scrubbed classes include API keys/token formats, bearer values, emails,
  card numbers, and home/user paths.
- **Retention:** outbox capped at 50,000 rows, oldest-first eviction; uploaded
  rows deleted by the worker; account deletion removes server rate-limit state.
  Rows are retained (not deleted) when no OpenTelemetry SDK is registered
  globally (dark build, or SDK init skipped/failed in `OtelSdkInitializer`):
  the emitter reports failure in that case instead of letting the no-op SDK
  accept and drop records. Buffered SDK exports run on a 60s period
  (`diskBuffering.exportPeriod` in `OtelSdkInitializer`).
- **Stale outbox policy (ENC-1291):** records strictly older than
  `nowMs - STALE_RECORD_MAX_AGE_MS` (7 days / 168h, matching Grafana Cloud
  Loki's default `reject_old_samples_max_age`) are dropped at both the client
  (`TelemetryUploadAdapter`) and the proxy (`otelProxy`, `/v1/logs` for JSON
  and protobuf) rather than re-stamped with receive time, preserving accurate
  incident timelines. Drops emit the monotonic cumulative counter
  `enclave.telemetry.outbox.dropped` (`aggregationTemporality: 2` on the proxy
  with a per-instance accumulator so Mimir accepts it, matching the Android
  SDK's cumulative temporality) with strictly bounded enum attributes
  `drop.reason="stale_past_loki_horizon"` and `drop.source="client"|"proxy"`.
  On mixed `/v1/logs` batches, the proxy forwards filtered logs before posting
  the drop counter and only emits the counter after `/v1/logs` succeeds so
  retries never double-count. Client stale rows are deleted from Room
  immediately so offline backlogs cannot stall uploads or bloat storage. On the
  proxy, missing timestamps and malformed payloads fail open unchanged with a
  bounded warning; all-fresh payloads forward byte-for-byte unchanged. Neither
  `otelProxy` nor `OtelTelemetryEmitter` promotes reason codes or operation
  names into Loki stream labels.

## Exceptional-failure routing (ENC-672, decided; router in ENC-281)

Crashlytics is the single home for unexpected failure records
(`contracts/gospel/engineering/failures.md`; profile:
`contracts/gospel/reference/observability.md`). Approved outer boundaries
(`EnclaveApplication`, `CoilModule`, `ViewModelErrorHandlerImpl`) record
unexpected failures directly through `CrashBoundary` (`:core:crash-boundary`),
implemented by `CrashBoundaryImpl` in `:app` (ENC-1286, ENC-1288).
`CrashBoundaryImpl` reports to Crashlytics only when automatic error tracking
is opted in, after scrubbing (`TelemetryPiiScrubber`); with the gate off,
nothing reaches Crashlytics and no OTLP record is emitted either.
`CrashCollectionConsentPort` (`:core:application`, bound to
`CrashBoundaryImpl`) toggles Crashlytics collection and deletes unsent
queued reports on opt-out. `DebugLog` (`:core:support:debuglog`) is
strictly local Logcat only and is never a substitute for a recorded
outcome; production diagnostics go through `Telemetry` outcomes and
`CrashBoundary`. The legacy logging port and its exceptional-failure
forwarding were deleted in ENC-1288/ENC-1290. No persisted exception record is written from this
path (the type and plumbing were deleted in ENC-281; legacy outbox rows
are dropped at upload, see above). Infrastructure layers (`:core:infrastructure:data`,
`:core:infrastructure:inference`) never reference `CrashBoundary` and
instead emit bounded `OperationOutcome` events via `Telemetry`.

Bare-counter clarification (ENC-281): no `enclave.exceptional.occurred`
instrument is built and the router emits no counter.
`enclave.operation.outcomes{enclave.failure.class="exceptional"}`
(ENC-840) is the sanctioned bare counter for exceptional-rate alerting;
callers' outcome emission owns it, never the router.

## Telemetry router (ENC-281; consolidated in ENC-1286–1289)

`CrashBoundaryImpl` (`:app` `app/telemetry/`) is the sole Crashlytics SDK
touchpoint for unexpected failures and consent toggling, and
`OtelTelemetryEmitter` (`data/remote/telemetry/`) is
the only OpenTelemetry emission touchpoint; `OtelSdkInitializer` (`:app`) is
bootstrap-only (SDK init, no emission). Scrubbing, the consent gate and
correlation are applied inside those SDK boundaries and nowhere else. Detekt
rule `ForbiddenTelemetrySdkOutsideRouter` (`:detekt-rules`, active) flags
`com.google.firebase.crashlytics.*` / `io.opentelemetry.*` imports in main
sources outside the allowlist and the bootstrap file; test sources are skipped.

| Facade | Legal emit |
|---|---|
| `DebugLog` | Operational local log only (`d`/`i`/`w`/`e` never leave Logcat; never a substitute for a recorded outcome) |
| `Telemetry` | Outcome emission to the outbox (`InferenceOutcome`, `ToolOutcome`, `OperationOutcome`, `ProviderMetric`, `DecisionTraceOutcome` (log-only, no counter)) plus typed spans via `trace` (ENC-1294) — no exception write path |
| `CrashBoundary` | Approved outer boundaries only (`:core:crash-boundary` -> `CrashBoundaryImpl` in `:app`): unexpected failure recording in Crashlytics |
| `CrashCollectionConsentPort` | Runtime Crashlytics collection consent toggle (deletes unsent queued reports when disabled) |

## BigQuery bridge + Grafana migration (manual runbook)

Crashlytics reaches Grafana through its native BigQuery export, not
through OTLP. The steps below are console work (no in-repo code);
record the provisioned values on ENC-281 as they are completed.

1. **Firebase console** (project `enclave-497101`): enable the
   Crashlytics BigQuery export so issues/events land in BigQuery.
2. **Grafana Cloud**: add the BigQuery data source and verify the
   Crashlytics issues/events tables land and are queryable.
3. **Inventory** the current Crashlytics alert rules and Grafana
   exception panels (names, thresholds, destinations); record the
   values on ENC-281.
4. **Rebuild exception panels on BigQuery.** Note: the OTLP
   exception-record flow was deleted in the ENC-281 landing — panels
   reading it go dark at merge. Schedule this migration against that
   landing.
5. **Phase-1 Grafana alerts** on the outcome series plus the
   exceptional rate via
   `enclave.operation.outcomes{enclave.failure.class="exceptional"}`
   (alert specs land in ENC-844). Keep Crashlytics alerts live until
   the phase-2 proof window (BigQuery panels + alerts verified against
   live traffic) completes; only then retire the Crashlytics alert
   rules.
Dashboard + alert specs (ENC-844): `docs/observability/grafana/` (import runbook, panels, ruler rules).

## Operation outcomes and correlation (ENC-840)

`OperationOutcome` is the structured outcome event for bounded business
operations outside inference/tool calls (downloads, sync, session starts):
a bounded dot-separated `operation.name` (never user input, URLs or paths),
an outcome (`success`/`failure`, both emitted so rates have denominators),
and on failure a bounded `OperationErrorType` code (`error.type`) that owns its
`FailureClassification` by construction (ENC-1283). Log severity is derived,
never caller-chosen: success `INFO`, expected failure `WARN`, exceptional
failure `ERROR` — expected failures never page. Free-form `error.message` was
removed in ENC-1283. The log record carries
optional `latency.ms` / `retry.attempt` / `is.terminal`, and the
correlation attributes below. Persistence reuses the existing outbox entity
(new `OPERATION_OUTCOME` kind inside the existing payload column; no schema
change) with the usual consent drop at persist and redaction before storage.

Each outcome also increments the `enclave.operation.outcomes` counter
(`OtelTelemetryEmitter.OPERATION_OUTCOMES_INSTRUMENT`) with a strict metric
attribute allowlist: `operation.name`, `operation.outcome`, and on failure
only `enclave.failure.class` and `error.type`. Successes omit the failure
attributes rather than inventing sentinel values.
Session,
correlation and install values, URLs and paths never appear on metric
attributes (cardinality guard in `OtelTelemetryEmitterTest`).

Correlation attributes (`TelemetryCorrelationProviderPort`, app-shell impl in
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
as Crashlytics custom keys on the `CrashBoundary.recordUnexpected` path only
(ENC-1288); expected failures never reach Crashlytics.

## Export proxy (`otelProxy`)

```text
TelemetryUploadWorker (Room outbox, batches of 100)
  -> OtelTelemetryEmitter (OTel Android SDK, disk-buffered)
  -> POST {base}/v1/logs | /v1/metrics   Authorization: Bearer <Firebase ID token>
Telemetry.trace spans (ENC-1294; same consent gate, disk buffer, exporter)
  -> POST {base}/v1/traces   Authorization: Bearer <Firebase ID token>
  -> otelProxy (functions/src/telemetry/otelProxy.ts)
       verifyIdToken -> assertUserEntitled -> per-user rate limit
       -> /v1/logs: drop stale records past Loki horizon (ENC-1291), forward
          filtered body (or skip if empty), emit cumulative drop counter to /v1/metrics
       -> /v1/traces: drop stale spans past the same horizon with the same
          cumulative bounded-enum counter (ENC-1293), forward the rest;
          no sampling at the proxy (head-based at the client)
       -> /v1/metrics: forward body + content type unchanged
  -> Grafana Cloud OTLP   Authorization built server-side (Secret Manager)
```

All signals carry `service.name=enclave` (`TELEMETRY_SERVICE_NAME` in
`OtelSdkInitializer`, ENC-1294) and log records emitted inside a traced
block carry `trace_id`/`span_id` structured metadata, so a Tempo trace
(service name + trace id) joins its correlated Loki records.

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
| Proxy auth/limits/stale-record filter & drop counter | `otelProxy.test.ts` |
| Emission shape + emit-path scrubbing | `OtelTelemetryEmitterTest` |
| Consent/entitlement gate positions | `Telemetry001DataTddRedTest` |
| Android client SDK is the only client OTLP implementation | No hand-rolled client encoder/transport may return (ENC-1291 adds a narrow server-side stale-record filter and cumulative drop counter in `otelProxy`) |
| Crashlytics/OTel SDKs only inside the router | Detekt `ForbiddenTelemetrySdkOutsideRouter` |

Numeric limits (`MAX_ROWS`, proxy byte/rate caps, instrument/attribute keys)
are restatements — the named constants are canonical; tuning one updates
this file in the same change. Weakening any row needs its own ticket.