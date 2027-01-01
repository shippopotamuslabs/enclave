# ENC-844 — Grafana operation-outcomes dashboard + alerts (import runbook)

Status: **LIVE in Grafana Cloud since 2026-12-14** (stack
`shippopotamuslabs.grafana.net`, folder **Enclave**). The operation-outcomes
dashboard below was imported and the alert rules created on 2026-12-14,
then corrected the same day to match `enclave-alert-rules.json` exactly
(see the alert import section); both were verified by API read-back. This
directory now also carries repo specs for the two pre-existing Enclave
dashboards (Tools & Errors, Inference Overview) so Grafana and the repo
hold the same merged state. No app code is involved: emission already
exists (ENC-840 counter + log record, ENC-281 router, ENC-482
`otelProxy`).

**Live state (verified 2026-12-14):**

| Artifact | Live state |
|---|---|
| Operation Outcomes dashboard | uid `enclave-operation-outcomes`, folder Enclave, v1; DS variables bound to `grafanacloud-prom` / `grafanacloud-logs` |
| Tools & Errors dashboard | uid `smq29j8`, folder Enclave, v8 (unchanged); BigQuery panels query the `enclave-497101` Crashlytics export (verified in the saved model 2026-12-14) |
| Inference Overview dashboard | uid `smwq7b5`, folder Enclave, v2 |
| Alert rules | The 3 rules from `enclave-alert-rules.json` `.groups` in group `enclave-operation-outcomes` (folder Enclave); `EnclaveOperationOutcomesExportAbsent` is an optional rule outside `.groups`, not imported until a metric baseline exists |
| Notifications | The stack's only contact point is Grafana's `empty` one: rules evaluate and show state but deliver nothing until a real contact point is configured |

Still unverified: the assumed Mimir metric name. As of 2026-12-14 **no
`enclave_*` series exist in Mimir at all**, so the dashboards render "No
data" and the metric-name checklist below stays open until opted-in traffic
flows. That is the consent/entitlement gate, not a dashboard defect.

| File | Purpose |
|---|---|
| `enclave-operation-outcomes-dashboard.json` | Dashboard model: expected ratio/rate, exceptional rate, volume, Loki support lookup (live, see above) |
| `enclave-alert-rules.json` | Ruler groups+rules for Grafana alerting (PromQL only); spec of the live rules |
| `enclave-tools-and-errors-dashboard.json` | Spec of the live Tools & Errors dashboard (uid `smq29j8`): Loki tool/inference rows + Crashlytics BigQuery exceptions row |
| `enclave-inference-overview-dashboard.json` | Spec of the live Inference Overview dashboard (uid `smwq7b5`): inference volume, cost, latency |
| `enclave-server-logs.json` | ENC-1329 partial spec for the live Enclave server logs dashboard (live uid `smmv9t4`; this file's own uid is `smmv9t4-partial-enc1329`, deliberately different — never import it as a full dashboard): ONLY the two new panel groups (cacGateway refusals, Fal catalog). **Not yet applied live** — see the ENC-1329 section below |
| `README.md` | This runbook |

Related, separate systems (do not conflate, per
[`contracts/TELEMETRY_POLICY.md`](../../../contracts/TELEMETRY_POLICY.md)):
OTLP logs/metrics/traces via `otelProxy` to Grafana Cloud (this directory), and
Crashlytics via its native BigQuery export to a BigQuery datasource
(ENC-281 bridge, separate datasource and panels; see TELEMETRY_POLICY
"BigQuery bridge + Grafana migration").

## Signal names — read this before importing

Emitted (ratified, verified in code):

- Counter instrument `enclave.operation.outcomes`
  (`OtelTelemetryEmitter.OPERATION_OUTCOMES_INSTRUMENT`), attrs **only**
  `operation.name`, `operation.outcome`, and on failure
  `enclave.failure.class` + `error.type` (`success`/`failure` values;
  successes omit the failure attrs — no sentinels).
- Log record (body and `enclave.event.type` = `OPERATION_OUTCOME`) with
  `operation.name`, `operation.outcome`, `enclave.failure.class`,
  `error.type`, `latency.ms`,
  `retry.attempt`, `is.terminal`, `correlation.id` (when stamped), plus
  `session.id`, `enclave.install.id_hash`, `app.version`.
  (`error.message` was removed from emitted attributes in ENC-1283.)

Assumed Grafana Cloud (Mimir) names used in every query — **assumption, not
established by the ENC-310 audit**:

| OTLP name | Assumed PromQL name |
|---|---|
| `enclave.operation.outcomes` (counter) | `enclave_operation_outcomes_total` |
| `operation.name` / `operation.outcome` | `operation_name` / `operation_outcome` |
| `enclave.failure.class` | `enclave_failure_class` (`expected` \| `exceptional`) |
| `error.type` | `error_type` |

That is the standard Grafana Cloud OTLP-to-Mimir sanitization: dots become
underscores, and a monotonic counter gains a `_total` suffix. Loki panels
assume the same sanitization for structured metadata (`correlation_id`,
`session_id`, `enclave_event_type`). Since ENC-1294 the client sets one
consistent `service.name` resource value — `enclave`
(`TELEMETRY_SERVICE_NAME` in `OtelSdkInitializer`) — on every signal, so
the any-service `{service_name=~".+"}` fallback is retired client-side:
pin selectors to `{service_name="enclave"}` once live traffic confirms
the stream label. Trace correlation (ENC-1294): `Telemetry.trace` spans
(`agent.turn`, `proxy.request`, `outbox.flush`) export to Tempo via
`/v1/traces` with the same `service.name`; log records emitted inside a
traced block carry `trace_id`/`span_id` structured metadata, so a Tempo
trace (service name + trace id) joins its Loki records by `trace_id`.
Sampling is head-based at the client (every consented span is sampled);
the proxy does not sample.

Conflicts with [`enc-310-grafana-otlp-audit.md`](../enc-310-grafana-otlp-audit.md):
the audit (2026-12-09) predates the OTel SDK migration and the ENC-840
counter, so it establishes **no** Mimir metric naming. It states there was
no OpenTelemetry SDK, metrics were logs, the whole payload was one opaque
attribute, and correlation attributes were absent
(`enc-310-grafana-otlp-audit.md:10-13`, `:73`, `:158-165`). Those points are
superseded by TELEMETRY_POLICY and `OtelTelemetryEmitter`; the audit's
still-useful facts are the proxy shape (server-side Grafana key, `glc_`
Basic auth, verbatim OTLP forwarding: `:52-54`) and the absence of any
BigQuery-to-Grafana wiring in-repo at audit time (`:62-64`, since handled by
ENC-281 as console work). Where this directory and the audit disagree on
names, this directory follows the ratified emitted names above.

**Verify the assumed metric name first** (checklist step 1). If Explore
shows `enclave_operation_outcomes` *without* `_total`, find-and-replace
`enclave_operation_outcomes_total` → `enclave_operation_outcomes` in both
JSON files before saving. Do not "fix" queries to guessed dotted PromQL
names: Mimir series names cannot contain dots.

There is **no** separate exceptional-occurrence counter instrument. Do not query one.
The exceptional alert uses
`enclave.operation.outcomes{enclave.failure.class="exceptional"}`
(TELEMETRY_POLICY bare-counter clarification); in PromQL that is the
`enclave_operation_outcomes_total{operation_outcome="failure", enclave_failure_class="exceptional"}`
series.

## Prerequisites

- Grafana Cloud stack with:
  - a **Prometheus/Mimir datasource** receiving OTLP metrics from
    `otelProxy` (the `/v1/metrics` path), and
  - a **Loki datasource** receiving OTLP logs (`/v1/logs`), and
  - a **Tempo datasource** receiving OTLP traces (`/v1/traces`, ENC-1293;
    same `otelProxy` auth/entitlement gate and gateway endpoint as logs and
    metrics; the proxy does not sample — head-based sampling is at the
    client — and drops only spans past the stale horizon with a cumulative
    bounded-enum drop counter).
  - The **BigQuery datasource is ENC-281's separate bridge** for
    Crashlytics; it is not used by these artifacts.
- Live traffic prerequisite: a user must be signed in, entitled, and opted
  in to automatic error tracking, or nothing exports (TELEMETRY_POLICY
  consent/entitlement section). An empty dashboard usually means this gate,
  not a dashboard defect.
- For the ruler API import: a Grafana service-account token with alerting
  write permission (`<SA_TOKEN>`), and a folder to hold the rules (its UID
  is the ruler namespace).

## Import the dashboard (Grafana Cloud UI)

*Done 2026-12-14: the dashboard JSON was pasted into the Import dialog
(the raw file works as-is; Grafana upgraded schemaVersion 39 → 42 on
import). Kept here for re-imports.*

1. Grafana Cloud → **Dashboards → New → Import**.
2. Upload `enclave-operation-outcomes-dashboard.json` (or paste its JSON).
3. In the import dialog, pick real datasources for the two placeholders:
   - `DS_PROMETHEUS` → your Prometheus/Mimir datasource (placeholder text
     `PLACEHOLDER_PROMETHEUS`; no real UID is committed in this repo),
   - `DS_LOKI` → your Loki datasource (`PLACEHOLDER_LOKI`).
   Panel `datasource.uid` values are `"${DS_PROMETHEUS}"` / `"${DS_LOKI}"`
   template variables by design; substitution happens in this dialog (or
   later under Dashboard settings → Variables).
4. Create/select folder **Enclave**, import, save.
5. Confirm the `correlation_id`, `session_id`, and `operation_name`
   (`.*` default) template variables appear at the top of the dashboard.
   `correlation_id` and `session_id` default to the sentinel
   `__NO_MATCH__`, which matches nothing: `correlation.id` (and
   `session.id` filtering) is only stamped when present, so an empty
   default would return unrelated logs lacking the attribute on load.
   Paste a real Ref code / session id to look up. The Loki panels'
   empty result on first load is therefore expected, not a defect.

## Import the alert rules (ruler API)

*Done 2026-12-14: the rules were first created in Alerting → New alert
rule (the UI alternative below; no service-account token was used), then
corrected the same day to match `enclave-alert-rules.json` exactly,
because the first pass used divergent names and windows. The three rules
in the file's `.groups` array are the live set (group
`enclave-operation-outcomes`, datasource `grafanacloud-prom`, contact
point `empty`). `EnclaveOperationOutcomesExportAbsent` is an optional
rule held in the file's `_optional_rules_not_imported` block, outside
`.groups`: it is deliberately not imported until baseline upload cadence
is measured (see its caveat below). The ruler API path below remains the
scripted option for re-creation.*

The rules file is Prometheus ruler format (`groups` + `rules` with
`expr`/`for`/`labels`/`annotations`) plus a top-level `_meta` documentation
block. The Grafana ruler API takes the `.groups` array only:

```bash
export GRAFANA_CLOUD_URL="<GRAFANA_CLOUD_URL>"   # e.g. https://<stack>.grafana.net
export SA_TOKEN="<SA_TOKEN>"                    # service-account token, alerting write
export NAMESPACE_UID="<NAMESPACE_UID>"          # UID of the Enclave alert folder (create the folder in the UI first if needed)

jq -c .groups docs/observability/grafana/enclave-alert-rules.json > /tmp/enclave-alert-rules.groups.json

curl -sS -X POST \
  "$GRAFANA_CLOUD_URL/api/ruler/grafana/api/v1/rules/$NAMESPACE_UID" \
  -H "Authorization: Bearer $SA_TOKEN" \
  -H "Content-Type: application/json" \
  --data-binary @/tmp/enclave-alert-rules.groups.json
```

Group name in the file: `enclave-operation-outcomes` (interval `1m`).

After import, in **Alerting → Alert rules**, open each rule and confirm:

- its datasource is the Prometheus/Mimir datasource (ruler-imported rules
  may need re-pointing in the rule editor if Grafana imported them without
  one; the file carries no UID, deliberately);
- labels/annotations landed, especially each rule's `tunable` annotation;
- a notification policy/contact point matches your intended routing
  (this file sets `routing` labels only; it creates no contact points).

UI alternative: create the three rules by hand from the same expressions in
this file. There is no supported "upload this JSON" button for ruler files
in the Grafana Cloud alerting UI, which is why the curl path is primary.
(Self-hosted provisioning under `provisioning/alerting/` is out of scope for
Grafana Cloud; the `.groups` array is the portable part.)

No LogQL alert is included: the ENC-310 audit establishes no Loki ruler /
Loki alerting setup, so alerts are PromQL-only. Loki here is dashboard
support lookup only.

## Panels and alerts inventory

Dashboard (`enclave-operation-outcomes-dashboard.json`, schemaVersion 39):

| Panel | Query essence |
|---|---|
| Expected failure RATIO by operation | `sum by(operation_name)(rate(...{operation_outcome="failure",enclave_failure_class="expected"})) / sum by(operation_name)(rate(...all))` — regression detection; 0.05 yellow / 0.20 red |
| Expected failure rate by operation + error.type | Table, instant `rate()` of expected-only series by `operation_name,error_type` |
| Exceptional rate — PAGING-GRADE | `rate()` filtered `enclave_failure_class="exceptional"` only, kept visually separate from expected |
| Volume — total outcomes by operation | `rate()` all outcomes by `operation_name,operation_outcome` (denominators) |
| Loki by `correlation.id` | `{service_name=~".+"} \| enclave_event_type="OPERATION_OUTCOME" \| correlation_id="${correlation_id}"` |
| Loki by `session.id` | Same shape with `session_id="${session_id}"` |
| Ingestion true loss (401/403 stat, id 1330) | GCL `jsonPayload.event="otel_proxy_gate_rejected" AND (jsonPayload.status=401 OR jsonPayload.status=403)` |
| Ingestion 429 retryable (stat, id 1331) | GCL same event + `jsonPayload.status=429` |
| Upstream forward failures (stat, id 1332) | GCL `jsonPayload.event="otel_proxy_forward_failed"` |
| Outbox stale drops (table, id 1333) | `sum by(drop_reason,drop_source)(increase(enclave_telemetry_outbox_dropped_total[$__range]))` — series name unverified live; no alert rule yet |

Variables: `DS_PROMETHEUS`/`DS_LOKI` (datasource placeholders),
`operation_name` (regex textbox, `.*`), `correlation_id` and `session_id`
(textboxes defaulting to the sentinel `__NO_MATCH__`, which matches
nothing; paste a Ref code / session id to look up).

Alerts (`enclave-alert-rules.json`, group `enclave-operation-outcomes`):

| Rule | Expression essence | Threshold / for | Routing |
|---|---|---|---|
| `EnclaveExpectedFailureRatioBurnWarning` | expected-ratio `> 0.05`, min 20 outcomes/30m | 30m window, `for: 15m` | warning, issue not page |
| `EnclaveExpectedFailureRatioBurnHigh` | expected-ratio `> 0.20`, min 20 outcomes/30m | 30m window, `for: 5m` | warning, issue not page |
| `EnclaveExceptionalOperationFailureRate` | `rate(...{enclave_failure_class="exceptional"}[30m]) > 0` by operation+error_type | any exceptional in 30m, `for: 0m` | page (paging-grade) |

Rate windows are 30m minimums, never 5m: `TelemetryUploadScheduler`
uploads telemetry in 15-minute batches (plus a startup flush), so shorter
windows return no data between batches and pending timers reset. Every
`for` duration is strictly shorter than its window. Expected failures
never page at any ratio or tier (TELEMETRY_POLICY); both expected-failure
rules are severity warning routed to issue creation/tracking, and paging
is reserved for the exceptional-class rule only.

One further rule, `EnclaveOperationOutcomesExportAbsent`
(`absent(enclave_operation_outcomes_total) == 1`, `for: 6h`, warning /
issue), lives in the file's `_optional_rules_not_imported` block and is
**not** part of the `.groups` import: add it only after baseline upload
cadence and inactivity gaps are measured.

All thresholds and durations are **TUNABLE starting defaults, not measured
SLOs** — no baseline traffic has been measured yet. Each rule repeats this
in its `tunable` annotation. The exceptional rule's expression filters
`enclave_failure_class="exceptional"` explicitly, so expected failures can
never match it. The export-absent rule is the data-absence signature of an
export outage (e.g. the ENC-834 `otelProxy` 401 mode), but opt-in traffic is
sparse and this signal cannot distinguish "app inactive" from "export
broken": leaving it unimported until baseline volume is known is
reasonable.

## Verification checklist (manual, in Grafana Cloud)

*Import-side checks were verified by API read-back on 2026-12-14: the
dashboard exists with all seven panels and the intended variable bindings,
and the three imported rules exist with the intended labels and
durations. Steps 1–6 below still require live opted-in traffic and remain
open.*

1. **Metric name.** Explore (Prometheus/Mimir): search
   `enclave_operation_outcomes_total`. If empty, try
   `enclave_operation_outcomes` and, if that hits, find-and-replace as
   described above and re-import. Then confirm a known operation returns
   series over a window that includes opted-in traffic, e.g.
   `enclave_operation_outcomes_total{operation_name="model.download"}`
   (last 7d; remember successes carry no `error_type`/failure labels).
2. **Labels.** Confirm label names are exactly `operation_name`,
   `operation_outcome`, `enclave_failure_class`, `error_type` (adjust
   queries if ingestion renamed them; do not invent dotted labels).
3. **Dashboard denominators.** On the imported dashboard, Volume is
   non-zero for the same window and the ratio panel renders (blank ratio
   at zero volume is expected, not an error).
4. **Ref-code lookup.** First confirm both Loki panels are empty while
   `correlation_id`/`session_id` still hold the `__NO_MATCH__` sentinel
   (the sentinel must match nothing, including logs that lack a
   correlation id — an empty default would wrongly return those). Then
   paste a real support Ref code into `correlation_id`: exactly the
   `OPERATION_OUTCOME` record(s) for that code return, with
   `operation.name`, `operation.outcome`, `enclave.failure.class`,
   `error.type`, `session.id`,
   `enclave.install.id_hash`, `app.version` visible. If nothing returns,
   check the stream selector in Explore → Logs (the client now sends
   `service.name=enclave`, so pin `{service_name="enclave"}` to the
   observed stream label) and,
   if attributes are not structured metadata, switch the panel to the
   line-filter fallback in its description.
5. **Session lookup.** Paste a known `session.id` into `session_id` and
   confirm that launch's records return.
6. **Alerts.** For each of the three imported rules, open **Alerting → Alert rules**,
   use the rule's evaluation/preview to test-fire it: confirm the
   expression evaluates, returns the intended series (and, for the
   exceptional rule, *only* `enclave_failure_class="exceptional"` series —
   run its PromQL in Explore to double-check expected series never match),
   and shows the expected Normal/Pending behaviour. Do not leave test
   notifications routed to a real pager.
7. **ENC-281 sequencing guard.** Confirm Crashlytics alerts are still live
   and untouched by this import (see below).
8. **Trace correlation.** In Explore → Traces (Tempo), search
   `service.name="enclave"` for a chat turn, a proxy request, and an
   outbox flush span; open one trace and confirm its `trace_id` returns
   the turn's outcome records in Loki (`{service_name="enclave"} |
   trace_id="<id>"`).

## ENC-281 sequencing and routing recommendation

- **Crashlytics alerts stay live** until the ENC-281 phase-2 proof window
  (BigQuery panels + alerts verified against live traffic) completes
  (TELEMETRY_POLICY step 5). These OTLP alerts are the phase-1 layer; do
  not retire Crashlytics rules on the strength of this import.
- **Expected-failure alerts are regression signals.** Route them to Plane
  issue creation/tracking, **not** to a page. Expected failures never page
  at any ratio (TELEMETRY_POLICY); the 0.20 tier is a higher-threshold
  issue signal, still routed to an issue.
- **Exceptional-rate alert is the paging-grade signal**, but while both
  systems are live, cross-check Crashlytics/BigQuery before acting: the
  same failure may surface in both homes' dashboards (records themselves
  have one home; only the alerting overlaps during migration).
- **Export-absent alert routes to an issue**, investigating `otelProxy`
  auth/entitlement first (401 unauthenticated, 403 not entitled), not to a
  page.

## ENC-1329 — Enclave server logs dashboard panels (uid `smmv9t4`)

**Not yet applied live.** No Grafana token exists on the machine that
built this spec. The builder searched env var names matching `GRAFANA`,
`~/.config/grafana*`, shell rc files, repo docs, and sibling repos
(`cloud-agent-compute`, `stratum`). An unauthenticated
`GET https://shippopotamuslabs.grafana.net/api/dashboards/uid/smmv9t4`
returned HTTP 401. So the three pre-existing panels on `smmv9t4`
(inferenceProxy warnings, function errors, otelProxy warnings) could
not be read back. `enclave-server-logs.json` holds only the two new
panel groups. It holds no copy of the existing panels. Do not recreate
the existing panels from guesswork. The file's own uid is deliberately
NOT `smmv9t4` (it is `smmv9t4-partial-enc1329`), so importing the file
whole can never overwrite the live dashboard.

**Apply steps (needs a Grafana token or the UI):**

1. Open the live Enclave server logs dashboard (uid `smmv9t4`).
2. Copy the four `elements` from `enclave-server-logs.json` into it:
   `panel-132901`/`panel-132902` (cacGateway) and
   `panel-132903`/`panel-132904` (Fal catalog). Add the two layout rows
   from the file, or drop the panels anywhere. Keep the live
   dashboard's own uid `smmv9t4` unchanged. The file's uid is
   deliberately NOT `smmv9t4` (it is `smmv9t4-partial-enc1329`), so
   importing the file whole can never overwrite the live dashboard.
   Never import this file as a full dashboard.
3. Replace the `${DS_GOOGLE_CLOUD_LOGGING}` placeholder in every query
   with the Google Cloud Logging datasource (`googlecloud-logging-datasource`)
   that the existing server-logs panels already use.
4. Save. Then configure the over-time panel grouping **in Grafana**.
   This is required apply-time configuration, not a display tweak: the
   Cloud Logging query returns raw log rows and has no grouping or
   sort fields. For `panel-132901`, add transformations
   `labelsToFields`, then **Group by** `jsonPayload.status` +
   `jsonPayload.method`. For `panel-132903`, add `labelsToFields`,
   then **Group by** `httpRequest.status`. Then re-run the validation
   below **inside Grafana** for the same window. Confirm the tables
   sort by `timestamp` descending (newest first; now preset in the
   JSON), the cacGateway panel sums to **38**, and the Fal panel
   shows **7** × 429.

**Queries (project `enclave-497101`, plugin `googlecloud-logging-datasource`):**

- cacGateway refusals (both panels):
  `jsonPayload.message="cac gateway: call" AND jsonPayload.outcome="refused"`.
  Group/time fields: `jsonPayload.status`, `jsonPayload.method`. Latest
  table also shows `jsonPayload.reason` (ENC-1327; blank on pre-fix rows).
- Fal catalog by status:
  `logName="projects/enclave-497101/logs/run.googleapis.com%2Frequests" AND httpRequest.requestUrl:"providedFalModelCatalog"`.
  Group field: `httpRequest.status`.
- Fal latest errors: the by-status filter plus
  `AND (httpRequest.status=429 OR httpRequest.status>=500)`.

**Validation record (raw Cloud Logging counts, `gcloud logging read`,
window 2026-12-29T11:44:00Z to 2026-12-30T11:55:00Z):**

- cacGateway filter returns exactly **38** rows: status 401 ×37, 404 ×1.
  By method: `GET /api/environments` ×12, `initialize` ×11,
  `GET /api/account/github-installation` ×11, null ×4. `reason` is
  absent on all 38 rows. That matches the pre-ENC-1327 log format.
- Fal by-status filter returns **77** rows: 200 ×70, 429 ×7, 5xx ×0.
  The 429 rows run 2026-12-30T11:39:58Z to 11:40:21Z. The errors
  variant returns exactly those **7** rows.
- A search for a distinct plain `falModelCatalog` endpoint
  (`httpRequest.requestUrl:"/falModelCatalog"`) returns 0 rows. A
  substring search returns the same 77 `providedFalModelCatalog` rows.
  So the Fal panels target `providedFalModelCatalog` only.
- App-log search `fal model catalog: upstream error` returns 0 rows.
  The HTTP request log above is the source that reproduces the 429s.

This record is the no-data guard for these panels: over the validation
window the cacGateway panel must sum to 38 and the Fal panel must show
7 × 429. An empty panel over that window means a broken binding or
query, not a quiet server.

## ENC-1330 — otelProxy rejection visibility + Operation Outcomes blindness

**Not yet applied live.** A quick recheck found no Grafana token env
var on this machine (env names matching `GRAFANA`: none), matching the
ENC-1329 search above (unauthenticated GET of `smmv9t4` returned 401).
Live apply and Grafana read-back stay pending a token. What follows is
repo-spec + `gcloud`-validated, same route as ENC-1329.

**Server logs (`enclave-server-logs.json`, partial spec, uid unchanged):**
one additive panel group "otelProxy rejections (ENC-1330)" —
`panel-133001` (over time) and `panel-133002` (latest rows: timestamp,
`reason`, `authErrorCode`, `gateCode`, `status`, sorted timestamp desc).
Filter for both, byte-identical everywhere in this ticket:

`jsonPayload.event="otel_proxy_gate_rejected"` (project `enclave-497101`,
plugin `googlecloud-logging-datasource`, placeholder
`${DS_GOOGLE_CLOUD_LOGGING}`). The query model has no grouping fields:
`panel-133001` grouping by `jsonPayload.reason` +
`jsonPayload.authErrorCode` is configured at apply time via
`labelsToFields` + Group by, exactly as ENC-1329. Axis label is
"rejections / hour" (all reasons, not a failure subset).

**Operation Outcomes (`enclave-operation-outcomes-dashboard.json`, full
spec, version 7):** the top ingestion row now splits rejections by
outcome instead of counting all of them together. All four panels use
the server-logs datasource where noted — never client telemetry — with
stat reduce `count` and thresholds green below 1, red at 1+.

- `otel-rejections-stat` (id 1330) — **true loss only.** Filter
  `jsonPayload.event="otel_proxy_gate_rejected" AND (jsonPayload.status=401 OR jsonPayload.status=403)`.
  401 (unauthenticated) and 403 (not entitled) drop the upload.
  Any positive count means telemetry was lost at otelProxy in that
  window and the panels below may be blind.
- `otel-rejections-429-stat` (id 1331, new) — **retryable 429s.**
  Same event filter plus `jsonPayload.status=429`. A 429 rejects
  now but the client retries later, so this panel measures delay,
  not loss. The per-user limit was raised from 60 to 600
  requests/hour (`OTEL_PROXY_RATE_LIMIT` in
  `functions/src/security/callableGuard.ts`; landed with this spec
  change), so post-change 429s mean a much heavier sender than the
  old limit allowed.
- `otel-forward-failed-stat` (id 1332, new) — **proxy 502 blind
  spot.** Filter `jsonPayload.event="otel_proxy_forward_failed"`.
  otelProxy returns a generic 502 for every forward failure, so
  without this panel a total upload outage reads as silence. The
  log lines carry `jsonPayload.failureClass` and
  `jsonPayload.upstreamStatus`; split by those at apply time via
  labelsToFields + Group by, as with the server-logs panels below.
- `outbox-dropped-table` (id 1333, new) — **stale-drop blind spot.**
  PromQL table
  `sum by (drop_reason, drop_source) (increase(enclave_telemetry_outbox_dropped_total[$__range]))`
  over the `enclave.telemetry.outbox.dropped` counter. The Mimir
  series name and sanitized label names are **unverified live**, so
  no alert rule covers this series yet (see Unverified below).

Layout: the three stats share the top row (y=0, h=4, w=8 each), the
drops table sits below "How to read this dashboard" (y=8, h=8), and
all pre-existing items below shifted down 8. "How to read this
dashboard" (`panel-100`) now points at the true-loss stat and names
the adjacent 429 and forward-failure stats. The stat vizConfig shape
follows the sibling stat in
`enclave-inference-overview-dashboard.json` (`panel-10`), as before.

**No new alert rules.** The drop-counter series name is unverified
live, and the two log-based stats have no PromQL series to alert on,
so `enclave-alert-rules.json` is unchanged by this work. Alerting on
any of these signals waits until the series names are confirmed in
Explore against live traffic.

**Validation record (`gcloud logging read`, window
2026-12-29T11:44:00Z..2026-12-30T11:55:00Z, filter above plus the window
timestamps):** exactly **1058** rows — `resource-exhausted` ×1047 (no
`authErrorCode`), `verify_failed` + `auth/id-token-expired` ×9,
`missing_bearer` ×2. Reference row present:
`2026-12-30T11:37:50.956693Z reason=missing_bearer gateCode=unauthenticated
status=401` (no `authErrorCode`). So `panel-133001` sums to 1058 over
that window. Under the current split panels, the true-loss stat
(401/403) reads **11** over that window (9 + 2) and the 429 stat
reads **1047** — historical record only; the window stays as the
pre-split baseline. Both JSON files parse; the stat filters extend
the server-logs event filter with `jsonPayload.status` terms.

**Apply steps:** server logs — merge `panel-133001`/`panel-133002` and
the new layout row into live `smmv9t4`, replace
`${DS_GOOGLE_CLOUD_LOGGING}`, add the apply-time transformations above,
re-validate the 1058 total in Grafana. The server-logs panels keep
the undifferentiated `otel_proxy_gate_rejected` filter on purpose:
`panel-133001` already splits by `reason` + `authErrorCode` at apply
time, so the 401/403 vs 429 split is visible there without a query
change. Operation Outcomes — import the updated spec (version 7) or
copy the four ingestion panels; the `${DS_GOOGLE_CLOUD_LOGGING}`
variable is now declared in the dashboard variables, so pick the
Google Cloud Logging datasource at import (the server-logs partial
spec panels still use the placeholder convention from ENC-1329), and
verify the stats two ways:
(i) in a window containing known `otel_proxy_gate_rejected` rows (the
reference window above: true-loss 11, 429s 1047) each stat must show
its slice count (>0, red), because it counts `timestamp`-field
values = rows;
(ii) in a window with zero rejections, record what each stat
actually shows (0 vs No data) and adjust the panel text if No data
would be misread as healthy.
Also confirm in Explore whether
`enclave_telemetry_outbox_dropped_total` with `drop_reason` /
`drop_source` labels exists; if not, find the real series name
before trusting the drops table. **Live import still pending:** no
Grafana token exists on this machine, so none of the above has run
against the live dashboard yet.

**Client investigation (no code changed):** the bearer for OTLP export
comes from a sync header supplier
(`app/.../telemetry/OtelSdkInitializer.kt:75-78`) reading
`FirebaseIdTokenCache.authorizationHeader()`
(`core/.../remote/telemetry/FirebaseIdTokenCache.kt:37`); a null cache
yields empty headers (`CACHE_EMPTY`, `OtelSdkInitializer.kt:191-192`),
so the SDK still exports — without a bearer. The cache refreshes async
on sign-in and token rotation (`FirebaseIdTokenCache.kt:64-76`) and at
emit time (`OtelTelemetryEmitter.kt:102`), always via non-forced
`getIdToken(false)` (`FirebaseIdTokenProvider.kt:22`); on null/failure
it keeps the previous token (`FirebaseIdTokenCache.kt:41-54`). So a
signed-in session can ship bearerless when an export (e.g. disk-buffer
replay on a fresh process) beats the first async refresh, and can keep
shipping an expired token hourly: nothing in the telemetry path calls
the force-refresh `freshIdToken()` (`FirebaseIdTokenProvider.kt:25-27`)
or reacts to a 401. cac paths do force-refresh once on 401
(`CacEndpointResolver.kt:101-107`, ENC-1312); telemetry has no
equivalent. Verdict: the underlying provider is the same singleton the
cac paths use (`TelemetryModule.kt:39`, cache built `:43-46`), but the
fix belongs in the telemetry cache/supplier, not in ENC-1327 (server
gate logging). File it as a separate sender follow-up; it is not built
here.

## Unverified

- Metric/label sanitization (`_total`, underscores) and Loki structured
  metadata/selector assumptions — unverified until checklist steps 1–5 run
  against live traffic. As of 2026-12-14 no `enclave_*` series exist in
  Mimir, so there is nothing to check against yet.
- The ruler API import path itself was not exercised (the rules were
  created through the UI); datasource binding of the imported dashboard
  and rules was verified by read-back on 2026-12-14.
- Thresholds are guesses with safe routing, not calibrated SLOs.
- Alert notifications deliver nowhere until a real contact point replaces
  the stack's `empty` one.
