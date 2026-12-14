# ENC-844 — Grafana operation-outcomes dashboard + alerts (import runbook)

Status: **artifacts only, not live-verified.** Nothing in this directory has
been imported into Grafana Cloud. Import and the verification checklist below
are manual console steps (Sean); the ENC-844 ticket comment carries this
runbook for that purpose. No app code is involved: emission already exists
(ENC-840 counter + log record, ENC-281 router, ENC-482 `otelProxy`).

| File | Purpose |
|---|---|
| `enclave-operation-outcomes-dashboard.json` | Importable dashboard model: expected ratio/rate, exceptional rate, volume, Loki support lookup |
| `enclave-alert-rules.json` | Ruler groups+rules for Grafana alerting (PromQL only) |
| `README.md` | This runbook |

Related, separate systems (do not conflate, per
[`contracts/TELEMETRY_POLICY.md`](../../../contracts/TELEMETRY_POLICY.md)):
OTLP logs/metrics via `otelProxy` to Grafana Cloud (this directory), and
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
  `error.type`, scrubbed `error.message` (log-only), `latency.ms`,
  `retry.attempt`, `is.terminal`, `correlation.id` (when stamped), plus
  `session.id`, `enclave.install.id_hash`, `app.version`.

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
`session_id`, `enclave_event_type`) and use stream selector
`{service_name=~".+"}` (any `service_name`). There is deliberately no
hard-coded `enclave` service-name selector: `OtelSdkInitializer` sets no
`service.name` resource attribute (the SDK-migration code — see
`app/.../telemetry/OtelSdkInitializer.kt` — configures only tracing, the
HTTP exporter, disk buffering, and instrumentations), so `enclave` was
only ever the superseded hand-rolled encoder's value (see the ENC-310
audit) and is not established for the current stream. Narrow the selector
to the actual `service_name` value observed in Explore Logs during
verification (checklist step 4) before relying on support lookup.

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
  - a **Loki datasource** receiving OTLP logs (`/v1/logs`).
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
The default import enables **three** rules (the two expected-failure
ratio rules and the exceptional-rate rule).
`EnclaveOperationOutcomesExportAbsent` is **not** in `.groups`: it lives
under `_optional_rules_not_imported` in the same file, so the
`jq -c .groups` import above does not enable it. Do not add it until
baseline upload cadence and normal inactivity gaps are measured (see
"Panels and alerts inventory").

After import, in **Alerting → Alert rules**, open each rule and confirm:

- its datasource is the Prometheus/Mimir datasource (ruler-imported rules
  may need re-pointing in the rule editor if Grafana imported them without
  one; the file carries no UID, deliberately);
- labels/annotations landed, especially each rule's `tunable` annotation;
- a notification policy/contact point matches your intended routing
  (this file sets `routing` labels only; it creates no contact points).

UI alternative: create the three default rules by hand from the same
expressions in this file (plus the optional export-absent rule only once
a baseline exists, per above). There is no supported "upload this JSON" button for ruler files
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
| Expected failure RATIO by operation | `(sum by(operation_name)(rate(...{operation_outcome="failure",enclave_failure_class="expected"}[30m])) / sum by(operation_name)(rate(...all[30m]))) or (0 * denominator)` — regression detection; the or-zero fallback renders 0% for healthy operations with volume but no expected failures; 0.05 yellow / 0.20 red |
| Expected failure rate by operation + error.type | Table, instant `rate(...[30m])` of expected-only series by `operation_name,error_type` |
| Exceptional rate — PAGING-GRADE | `rate(...[30m])` filtered `enclave_failure_class="exceptional"` only, kept visually separate from expected |
| Volume — total outcomes by operation | `rate(...[30m])` all outcomes by `operation_name,operation_outcome` (denominators) |
| Loki by `correlation.id` | `{service_name=~".+"} \| enclave_event_type="OPERATION_OUTCOME" \| correlation_id="${correlation_id}"` |
| Loki by `session.id` | Same shape with `session_id="${session_id}"` |

All rate panels use a fixed 30m window (see the windows note under the
alerts table below).

Variables: `DS_PROMETHEUS`/`DS_LOKI` (datasource placeholders),
`operation_name` (regex textbox, `.*`), `correlation_id` and `session_id`
(textboxes defaulting to the sentinel `__NO_MATCH__`, which matches
nothing; paste a Ref code / session id to look up).

Alerts (`enclave-alert-rules.json`, group `enclave-operation-outcomes`):

| Rule | Expression essence | Threshold / for | Routing |
|---|---|---|---|
| `EnclaveExpectedFailureRatioBurnWarning` | expected-ratio `> 0.05`, min 20 outcomes/30m | 0.05 over 30m, `for: 15m` | issue, not page |
| `EnclaveExpectedFailureRatioBurnHigh` | expected-ratio `> 0.20`, min 20 outcomes/30m | 0.20 over 30m, `for: 5m` | issue, not page (high tier; check volume first) |
| `EnclaveExceptionalOperationFailureRate` | `rate(...{enclave_failure_class="exceptional"}[30m]) > 0` by operation+error_type | any exceptional in 30m, `for: 0m` | page (paging-grade) |
| `EnclaveOperationOutcomesExportAbsent` (**optional, not imported by default**) | `absent(enclave_operation_outcomes_total) == 1` | absent, `for: 6h` | issue (export health; see caveat) |

All thresholds and durations are **TUNABLE starting defaults, not measured
SLOs** — no baseline traffic has been measured yet. Each rule repeats this
in its `tunable` annotation. The exceptional rule's expression filters
`enclave_failure_class="exceptional"` explicitly, so expected failures can
never match it. Expected failures **never page** at any ratio or tier
([`contracts/TELEMETRY_POLICY.md`](../../../contracts/TELEMETRY_POLICY.md):
"expected failures never page"): both expected-failure rules above are
severity `warning` routed to issue, and there is no paging tier for
expected failures in this file.

Windows: every `rate()`/`increase()` window above (and every dashboard
rate panel) is a fixed **30m** minimum, and every `for` duration is
strictly shorter than its window. Telemetry reaches Grafana only when
`TelemetryUploadWorker` runs on `TelemetryUploadScheduler`'s 15-minute
periodic cadence (plus a startup flush), so a 5m window has fewer than
two samples between batches and returns no data, resetting pending
timers. A 30m window spans at least one batch landing, so a single
batch sustains the condition. The exceptional rule pairs its 30m window
with `for: 0m` so a single exceptional outcome fires before it can leave
the window (the old 5m window with a 5m `for` raced window expiry).

The export-absent rule is the data-absence signature of an export outage
(e.g. the ENC-834 `otelProxy` 401 mode), but opt-in traffic is sparse and
the app is inactive most of the time, so `absent()` is routinely true
and this signal cannot distinguish "app inactive" from "export broken".
It therefore ships **outside the default `.groups` import** (under
`_optional_rules_not_imported` in `enclave-alert-rules.json`) and stays
disabled until baseline upload cadence and normal inactivity gaps are
measured; add it by hand only then. (If the `_total` metric-name
assumption below is wrong, `absent()` would additionally always be
true — another reason it is not enabled by default.)

## Verification checklist (manual, in Grafana Cloud)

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
   non-zero for the same window and the ratio panel renders. With
   volume present, a healthy operation (no expected failures) renders a
   **0%** line via the ratio panel's or-zero fallback; blank ratio at
   zero volume (no denominator series at all) is expected, not an
   error. Confirm these two cases are distinguishable.
4. **Ref-code lookup.** First confirm both Loki panels are empty while
   `correlation_id`/`session_id` still hold the `__NO_MATCH__` sentinel
   (the sentinel must match nothing, including logs that lack a
   correlation id — an empty default would wrongly return those). Then
   paste a real support Ref code into `correlation_id`: exactly the
   `OPERATION_OUTCOME` record(s) for that code return, with
   `operation.name`, `operation.outcome`, `enclave.failure.class`,
   `error.type`, scrubbed `error.message`, `session.id`,
   `enclave.install.id_hash`, `app.version` visible. If nothing returns,
   check the stream selector in Explore → Logs: record the actual
   `service_name` stream label value and narrow
   `{service_name=~".+"}` to it in both panels (`OtelSdkInitializer`
   sets no `service.name=enclave`, so that value is not established —
   see "Signal names"). If attributes are not structured metadata,
   switch the panel to the line-filter fallback in its description
   (which likewise matches nothing while the sentinel remains).
5. **Session lookup.** Paste a known `session.id` into `session_id` and
   confirm that launch's records return.
6. **Alerts.** For each of the three imported rules, open **Alerting → Alert rules**,
   and confirm `EnclaveOperationOutcomesExportAbsent` is absent (it is
   optional and not imported by default — re-check its caveat before
   ever adding it),
   use the rule's evaluation/preview to test-fire it: confirm the
   expression evaluates, returns the intended series (and, for the
   exceptional rule, *only* `enclave_failure_class="exceptional"` series —
   run its PromQL in Explore to double-check expected series never match),
   and shows the expected Normal/Pending behaviour. Do not leave test
   notifications routed to a real pager.
7. **ENC-281 sequencing guard.** Confirm Crashlytics alerts are still live
   and untouched by this import (see below).

## ENC-281 sequencing and routing recommendation

- **Crashlytics alerts stay live** until the ENC-281 phase-2 proof window
  (BigQuery panels + alerts verified against live traffic) completes
  (TELEMETRY_POLICY step 5). These OTLP alerts are the phase-1 layer; do
  not retire Crashlytics rules on the strength of this import.
- **Expected-failure alerts are regression signals.** Route them to Linear
  issue creation/tracking, **not** to a page — at any ratio, including
  the 0.20 high tier (confirm volume first; a tiny denominator makes the
  ratio meaningless). Expected failures are handled outcome values and
  never page by classification (TELEMETRY_POLICY: "expected failures
  never page"). There is no expected-failure paging tier to confirm
  into existence; paging stays solely on the exceptional-class rule.
- **Exceptional-rate alert is the paging-grade signal**, but while both
  systems are live, cross-check Crashlytics/BigQuery before acting: the
  same failure may surface in both homes' dashboards (records themselves
  have one home; only the alerting overlaps during migration).
- **Export-absent alert (optional, not imported by default) routes to an
  issue** if/when it is ever enabled after a baseline exists,
  investigating `otelProxy` auth/entitlement first (401 unauthenticated,
  403 not entitled), not to a page.

## Unverified

- Metric/label sanitization (`_total`, underscores) and Loki structured
  metadata/selector assumptions — unverified until checklist steps 1–5 run
  against the live stack. In particular the actual Loki `service_name`
  stream-label value is unverified: the shipped selector matches any
  `service_name` because `OtelSdkInitializer` sets no `service.name`;
  narrow it to the observed value at verification (step 4).
- Ruler API import acceptance and datasource binding after import —
  unverified until step 6.
- Alert/dashboard firing with 15-minute batched uploads behind the
  fixed 30m windows — reasoned from `TelemetryUploadScheduler`'s
  cadence, unverified against live traffic until step 6 runs.
- Thresholds are guesses with safe routing, not calibrated SLOs.
