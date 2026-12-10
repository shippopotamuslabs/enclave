# ENC-310 — Grafana / OTLP observability audit

**Status:** audit only (no production code changes under this ticket)
**Date:** 2026-12-09 · **Base commit:** `3e983d48` (main)
**Canon:** `contracts/gospel/CODE-STYLE-GOSPEL.md` §10 (diagnostics as values),
§11 (expected vs exceptional, emission, enforcement E1–E6)

## 1. The wiring as it actually is

There is **no OpenTelemetry SDK in the Android app** — no
`io.opentelemetry` dependency exists in `gradle/libs.versions.toml` or any
module. What exists is a hand-rolled pipeline that emits exactly one OTLP
signal (logs) through a Firebase callable proxy:

1. **Emission (in-process).** Callers build domain telemetry values
   (`InferenceOutcome`, `ToolOutcome`, `ExceptionRecord`, `ProviderMetric`
   in `core/domain/.../model/telemetry/TelemetryEventModels.kt`) and pass
   them to `TelemetryEventPort` (`core/domain/.../port/telemetry/TelemetryEventPort.kt`).
2. **Persistence.** `TelemetryEventRepositoryImpl` (`core/data`) redacts
   error messages/stack traces via `TelemetryPayloadRedactor` ->
   `TelemetryPiiScrubber`, then inserts a `TelemetryEventEntity` row
   (`telemetry_events`: id, event_type, timestamp_ms, severity,
   payload_json, uploaded). Persist is gated on the user's automatic
   error-tracking opt-in (default **false**,
   `SettingsPreferenceKeys.AUTOMATIC_ERROR_TRACKING_ENABLED`); rows are
   evicted past 50k; a persist failure logs a warning through the internal
   (non-telemetry) logging port.
3. **Scheduling.** `EnclaveApplication.onCreate` calls
   `TelemetryUploadScheduler.schedule()` (one-time flush + periodic
   15-minute unique work, `NetworkType.CONNECTED`), also re-scheduled when
   the opt-in gate flips on. Upload is blocked when opted out or when the
   user is `EntitlementState.NotEntitled`; `TelemetryUploadConfig.enabled`
   is `FirebaseAvailability.isConfigBacked(context)`.
4. **Encoding.** `TelemetryOtlpJsonEncoder` builds an OTLP/HTTP **JSON**
   `ExportLogsServiceRequest`: resource attributes `service.name=enclave`,
   `device.manufacturer`, `device.model.name`; one scope
   `com.browntowndev.enclave.telemetry`; per event one log record with
   `severityNumber` mapped DEBUG 5 / INFO 9 / WARNING 13 / ERROR 17,
   `severityText`, body = event type, and exactly three attributes:
   `enclave.event.id`, `enclave.event.type`, and
   `enclave.event.payload` — the **entire payload JSON as one opaque
   string attribute**.
5. **Transport.** `FirebaseTelemetryOtlpTransport` calls the Firebase
   callable `uploadTelemetryBatch` with `{payload: <otlp json string>}`.
   No OTLP endpoint or API key exists in the APK (asserted by
   `Telemetry001AppTddRedTest`).
6. **Proxy.** `functions/src/telemetry/uploadTelemetryBatch.ts` requires an
   authenticated, entitled caller (`requireGuardedCaller` +
   `assertUserEntitled`), rate-limits per user, validates only that the
   payload is a non-empty JSON object with a bounded `resourceLogs` array
   (≤256 KiB, ≤200 resourceLogs), then forwards it verbatim to
   `$OTEL_EXPORTER_OTLP_ENDPOINT/v1/logs` with an `Authorization` header
   built server-side from the `OTEL_EXPORTER_OTLP_API_KEY` secret
   (`glc_` tokens become `Basic base64(<instanceId>:<token>)`).
   **Export-auth current state (recorded, not redesigned here): the
   embedded-key problem is already solved by this proxy in the live repo.**
   Redesign/extension of the proxy belongs to the telemetry-proxy goal
   (ENC-482/313/314).
7. **Crashlytics (parallel sink).** `AndroidLoggingAdapter.error()`
   (feature:inference) scrub-logs to logcat and, when opted in, calls
   `FirebaseCrashlytics.recordException(sanitized)`. Automatic fatal/ANR
   capture is the SDK's. There is no BigQuery->Grafana wiring in this repo;
   canon §11 expects Crashlytics exception records to reach Grafana via its
   native BigQuery export (server-side concern, not in this codebase).

### Signals emitted, by layer

| Signal | OTLP shape | Emitted from | Notes |
|---|---|---|---|
| Inference outcome | log record, `INFERENCE_OUTCOME` | `feature:inference` (Anthropic/Google/OpenAI-sdk/RustLoop impls via `emitInferenceExecutionOutcome`) | success + tokens/cost/latency; failure severity is always ERROR (F3) |
| Tool outcome | log record, `TOOL_OUTCOME` | `core:data` (`SearchToolExecutorImpl`, `CompositeToolExecutor` via `emitToolExecutionOutcome`) | failure severity always ERROR (F3) |
| Exception record | log record, `EXCEPTION_RECORD` | `app` (`TelemetryLoggingAdapter` forwards `LoggingPort.error` throwables) | the *only* path from `LoggingPort.error` to OTLP |
| Provider metric | log record, `PROVIDER_METRIC` (latency_ms, output_tokens, tokens_per_second, cache_hit_rate) | `feature:inference` `InferenceOutcomeTelemetry` | metrics-as-logs; no OTLP metrics protocol, no traces anywhere |
| Turn telemetry (tokens/cost per message) | **not OTLP** — Room `MessageInferenceTelemetryEntity` + Firestore sync | `feature:inference` `InferenceTelemetrySupport` -> `core:data` | local spend/usage UI data; do not confuse with Grafana telemetry |
| Desktop (Rust) | none found | — | no OTel/Grafana emission in `desktop/` |

## 2. Verification against the canon

### Conforming (keep)

- Expected provider failures in inference impls rethrow
  `CancellationException` before any telemetry emit; cancellation emits
  nothing (§11 "cancellation is not a failure").
- `ViewModelErrorHandlerImpl` is a genuine boundary: filters
  `CancellationException`, logs once, debounces the user message.
- Scrubbing exists and is applied on the warning/error log path and on
  telemetry error text (`TelemetryPiiScrubber`, mapper redaction),
  including token/email/card/path patterns and cause-chain sanitising.
- Opt-in default-off gate, entitlement gate, and no embedded credentials.

### Findings (each mapped to its fixing ticket)

- **F1 — Domain owns a logging port and uses it everywhere.** 
  `LoggingPort` is defined in `core:domain` and injected into 18 domain
  use-case files (~76 call sites: 36 debug / 14 info / 5 warning / 21 error
  in `core/domain/src/main`). Canon E1: domain defines no logging port.
  -> **ENC-270** (also feeds ENC-269).
- **F2 — `LoggingPort.error` fans out to two sinks with no classification.** 
  `TelemetryLoggingAdapter.error` delegates to `AndroidLoggingAdapter`
  (Crashlytics `recordException`) **and** asynchronously persists an OTLP
  `ExceptionRecord`. Every caller — expected or exceptional, domain or
  feature — lands in the crash sink. Canon §11: one home per class.
  -> **ENC-271**.
- **F3 — Expected failures stamp ERROR severity.** 
  `InferenceOutcomeTelemetry.kt:50` and `ToolOutcomeTelemetry.kt:28` set
  `severity = if (success) INFO else ERROR` for *all* failures, including
  routine provider/network/tool failures that callers immediately translate
  into handled results. Canon: severity is a property of the outcome value;
  expected failures never alert. -> **ENC-312**.
- **F4 — Log-then-throw in inference impls.** Anthropic/Google/OpenAI
  `IOException` and generic-Exception branches call
  `loggingPort.error(...)`, then emit the outcome, then throw. That is
  handling *and* propagating (E2/E3), and via F2 it records expected
  network failures in Crashlytics. -> **ENC-269** (boundary owns the log),
  sink split in **ENC-271**.
- **F5 — No default uncaught-exception handler.** No
  `Thread.setDefaultUncaughtExceptionHandler` exists. Non-coroutine fatals
  reach only Crashlytics auto-capture: no OTLP exception record, no bare
  OTel occurrence counter (canon's single designed exception). -> **ENC-311**
  (counter forwarding needs `/v1/metrics` proxy support -> ENC-482/313).
- **F6 — `GlobalErrorHandler` (ServiceLoader coroutine handler) is not
  canon-shaped.** It does not filter `CancellationException` (the VM
  handler does); if the captured `Application` is null it silently returns
  and the exception is lost; its fallback path writes **unscrubbed**
  `Log.e` with raw throwables and never reaches Crashlytics. -> **ENC-311**.
- **F7 — There is no failure classification type.** Expected vs exceptional
  is carried only by `Boolean success`, exception types in `catch`
  blocks, and convention. Nothing reaches the boundary handler *with its
  classification intact*. -> **ENC-311** (classified exceptional origin),
  severity half in **ENC-312**.
- **F8 — Exactly-once is not guaranteed.** The same throwable can be
  error-logged at a catch site (F4), outcome-emitted, and logged again by
  `ViewModelErrorHandler`/`GlobalErrorHandler` at the boundary. -> **ENC-269**
  with **ENC-311**.
- **F9 — §10 diagnostics-as-values is not adopted.** No sealed diagnostic
  types exist in domain; partial degradations are logged at the site, or
  swallowed (F10), or modelled as UI strings
  (`LocalImageGenerationCapabilities.diagnostics: List<String>` is product
  state, not operational diagnostics). -> **ENC-315**.
- **F10 — Silent degradation inside the telemetry path itself.**
  `runCatching { ... }` with no failure path wraps the emit in
  `TelemetryLoggingAdapter`, `InferenceOutcomeTelemetry`, and
  `ToolOutcomeTelemetry`; the OTLP encoder falls back to `"Unknown"` on
  `Throwable` from `Build.MANUFACTURER/MODEL`;
  `ExceptionRecordFactory`'s redacted branch is dead in practice
  (`detailedTrackingEnabled` is always passed `true`). -> **ENC-315**.
- **F11 — PII posture is uneven per attribute.** Scrubbed: log
  warning/error messages, throwable messages/causes, telemetry
  `errorMessage`/`tag`/`message`/`stackTrace` (mapper). **Not scrubbed:**
  `ProviderMetric` payload entirely (includes user-configured `baseUrl`),
  `InferenceOutcome.provider/modelId`, `ToolOutcome.provider/modelId`,
  `AndroidLoggingAdapter` debug/info messages (raw `Log.d/i`),
  `GlobalErrorHandler` fallback (F6), `ExceptionRecordFactory` raw
  message/stack until the mapper runs. Canon: scrubbing lives inside the
  router, over every attribute. -> **ENC-271** (router owns scrubbing).
- **F12 — OTLP exporter shape.** Whole-event JSON in one attribute forces
  Grafana-side string parsing; "metrics" are log records; there is no bare
  exceptional-occurrence counter. -> **new ticket proposed below** (metrics
  protocol + counter forwarding intersects ENC-482/313 proxy goal).
- **F13 — Correlation attributes absent.** Resource attributes are only
  service.name + device manufacturer/model. No app version (despite
  `TelemetryClientBuild` existing), session, hashed install id, or trace id
  stamped into either store, so Crashlytics and OTLP cannot pivot into each
  other. -> **new ticket proposed below** (with F12), stamping owned by the
  router in **ENC-271**.
- **F14 — Export auth (recorded state only).** Already proxied: authenticated
  + entitled callable, per-user rate limit, server-side secret, no key in
  APK. Residual: proxy payload validation is shallow (forwards verbatim
  beyond size/bounds checks) — server-side hardening belongs to
  **ENC-482/313/314**, explicitly not redesigned here.
- **F15 — No enforcement gate for domain logging.** Detekt has no rule
  forbidding `LoggingPort`/`Log` in `core:domain`;
  `ForbiddenPortInViewModel` explicitly exempts `LoggingPort`.
  -> **ENC-270** (turn gates on).
- **F16 — `TelemetryUploadWorker` catches `Exception` and retries
  everything**, including cancellation (a `CancellationException` is an
  `Exception`) and non-transient failures. Canon §9: rethrow cancellation;
  retry only transient. -> **ENC-269**.

### ENC-315 preliminary enumeration (telemetry-adjacent; full sweep in ENC-315)

Method note: repo-wide counts of swallow-shaped sites in
`*/src/main/*.kt` — `runCatching {` ≈ 251 sites, generic
`catch (e: Exception|Throwable)` ≈ 238 sites. The full ENC-315 audit must
classify each (recover / translate / boundary-render per E4) before fixes;
the telemetry-path instances are F10 above plus F6's null-application drop.

## 3. Ticket map (summary)

| Ticket | Owns |
|---|---|
| ENC-311 | F5, F6, F7 (exceptional half), F8 (boundary half) |
| ENC-312 | F3, F7 (severity half) |
| ENC-315 | F9, F10 (+ full silent-degradation sweep) |
| ENC-269 | F1 (conformity half), F4, F8, F16 |
| ENC-270 | F1, F15 |
| ENC-271 | F2, F11, F13 (router stamping) |
| ENC-482/313/314 (proxy goal) | F5/F12 (`/v1/metrics` forwarding), F14 |
| **Proposed new:** "OTLP exporter shape — lift attributes, correlation stamp, metrics-as-metrics" | F12, F13 |

No other new tickets are filed by this audit: every remaining finding is
owned above, and F11/F13 are deliberately folded into ENC-271's router
rather than spawning per-attribute tickets.
