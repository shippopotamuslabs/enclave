#!/usr/bin/env bash
# MobSF static scan of the packaged release APK (ENC-953).
#
# Called from .github/workflows/release.yml AFTER the GitHub
# Release is created (see the workflow header for the
# report-not-gate contract and expected coverage; this header
# covers only the mechanics). The script:
#   1. starts the pinned MobSF Docker image, loopback-only, with
#      a per-run random API key (no workspace mount, no Docker
#      socket, no signing secrets in the container);
#   2. uploads $APK_NAME (the same workspace file the Create step
#      just published) via POST /api/v1/upload;
#   3. triggers POST /api/v1/scan (synchronous server-side in
#      MobSF v4.6.9, which reads only hash=) and polls
#      POST /api/v1/report_json, which 404s until the scan lands;
#   4. validates the downloaded report in a tmp path — its
#      embedded MD5/SHA-256 must match $APK_NAME — and only then
#      moves it into mobsf-report/ for Attach/artifact archival;
#   5. best-effort downloads the PDF the same tmp-check-move way.
#
# Non-gating: findings are never branched on. Every infra
# failure routes to fail_soft(), which removes any report files,
# writes report_found=false to $GITHUB_OUTPUT, warns loudly,
# writes the step summary, dumps redacted container logs, and
# exits 0. Success writes report_found=true plus the json/pdf
# paths to $GITHUB_OUTPUT for the Attach step to consume.
# Container logs are never printed unredacted: MobSF logs its
# REST API key at startup, so both the "REST API Key:" line and
# the literal key value are redacted.
#
# Env required (set by release.yml job/step env): APK_NAME,
# VERSION_NAME, MOBSF_IMAGE (digest-pinned). GITHUB_OUTPUT and
# GITHUB_STEP_SUMMARY are set by the runner; writes are skipped
# when unset so the script stays runnable under plain bash.

# GitHub's runner wraps `run:` steps in `bash -e`; keep errexit
# OFF explicitly so no unguarded command aborts before
# fail_soft() can warn and summarise. Every infra failure below
# is checked explicitly and routed to fail_soft().
set +e -uo pipefail

# Budgets (seconds). SCAN_BUDGET caps the whole script; the step
# timeout-minutes in release.yml is the outer backstop.
SCAN_BUDGET=900
READY_WINDOW=240
SCAN_RESERVE=150
PDF_RESERVE=180

apk_name="${APK_NAME:-}"
report_dir="mobsf-report"
json_report="${report_dir}/mobsf-report-v${VERSION_NAME:-unknown}.json"
pdf_report="${report_dir}/mobsf-report-v${VERSION_NAME:-unknown}.pdf"
json_tmp="report-tmp.json"
pdf_tmp="report-tmp.pdf"
container="enclave-mobsf"
base="http://127.0.0.1:8000"
mobsf_api_key=""
deadline=$((SECONDS + SCAN_BUDGET))

remaining() { echo $((deadline - SECONDS)); }

cleanup() { docker rm -f "$container" >/dev/null 2>&1 || true; }
trap cleanup EXIT

write_output() {
  [ -n "${GITHUB_OUTPUT:-}" ] || return 0
  printf '%s=%s\n' "$1" "$2" >> "$GITHUB_OUTPUT"
}

# $1 = summary title suffix; remaining args are body lines.
write_summary() {
  local title="$1"
  shift
  [ -n "${GITHUB_STEP_SUMMARY:-}" ] || return 0
  local line
  {
    echo "## MobSF scan (ENC-953) — $title"
    echo ""
    for line in "$@"; do echo "$line"; done
  } >> "$GITHUB_STEP_SUMMARY"
}

fail_soft() {
  rm -f "$json_report" "$pdf_report" "$json_tmp" "$pdf_tmp"
  echo "::warning::MobSF scan (ENC-953) infra failure: $1 — release already published; no MobSF report attached."
  write_output report_found false
  write_output json_report ""
  write_output pdf_report ""
  write_summary "INFRA FAILURE, no report produced" "$1" \
    "The published Release is unaffected (report-not-gate, ENC-953). Last container log lines (API key redacted) are in the job log above this summary entry."
  if [ -n "$mobsf_api_key" ]; then
    docker logs --tail 30 "$container" 2>/dev/null \
      | sed -e 's/REST API Key:.*/REST API Key: [redacted]/' \
            -e "s/${mobsf_api_key}/[redacted]/g" || true
  else
    docker logs --tail 30 "$container" 2>/dev/null \
      | sed 's/REST API Key:.*/REST API Key: [redacted]/' || true
  fi
  exit 0
}

check_deadline() {
  [ "$(remaining)" -gt 0 ] || fail_soft "scan budget (${SCAN_BUDGET}s) exhausted before $1"
}

mkdir -p "$report_dir" || fail_soft "could not create $report_dir"
[ -f "$apk_name" ] || fail_soft "packaged APK ${apk_name:-<APK_NAME unset>} not found (Package step output missing?)"
[ -n "${MOBSF_IMAGE:-}" ] || fail_soft "MOBSF_IMAGE env unset (step env in release.yml)"
scanned_sha256="$(sha256sum "$apk_name" 2>/dev/null | cut -d' ' -f1 || true)"
[ -n "$scanned_sha256" ] || fail_soft "could not sha256sum $apk_name"

mobsf_api_key="$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')"
[ "${#mobsf_api_key}" -eq 64 ] || fail_soft "could not generate a MobSF API key"

check_deadline "docker pull"
timeout 300 docker pull "$MOBSF_IMAGE" >/dev/null 2>&1 \
  || fail_soft "docker pull of $MOBSF_IMAGE failed (network or registry?)"
docker rm -f "$container" >/dev/null 2>&1 || true
docker run -d --name "$container" --rm \
  -e "MOBSF_API_KEY=$mobsf_api_key" \
  -p 127.0.0.1:8000:8000 \
  "$MOBSF_IMAGE" >/dev/null 2>&1 \
  || fail_soft "MobSF container failed to start"

# Wait-ready: /login/ is the image HEALTHCHECK path. Also prefer
# jadx (installed on first start inside the container) to be
# present before decompiled-code analysis; if it never lands
# within the window, scan anyway rather than fail — the report
# poll + hash validation below still verify a real report.
ready=0
jadx_seen=0
ready_deadline=$((SECONDS + READY_WINDOW))
while [ "$SECONDS" -lt "$ready_deadline" ] && [ "$(remaining)" -gt 0 ]; do
  if [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "${base}/login/" 2>/dev/null || true)" = "200" ]; then
    ready=1
    if timeout 15 docker exec "$container" sh -c 'test -x /home/mobsf/.MobSF/tools/jadx/jadx-*/bin/jadx' >/dev/null 2>&1; then
      jadx_seen=1
      break
    fi
  fi
  sleep 5
done
[ "$ready" -eq 1 ] || fail_soft "MobSF server did not answer ${base}/login/ within ${READY_WINDOW}s"
[ "$jadx_seen" -eq 1 ] || echo "::warning::MobSF jadx not seen before scan; proceeding anyway (ENC-953)."

check_deadline "APK upload"
upload_code="$(curl -sS --max-time 300 -F "file=@${apk_name}" \
  -H "Authorization: ${mobsf_api_key}" -o upload.json -w '%{http_code}' \
  "${base}/api/v1/upload" 2>/dev/null || true)"
[ "$upload_code" = "200" ] || fail_soft "MobSF upload returned HTTP ${upload_code:-no-response}: $(head -c 300 upload.json 2>/dev/null || true)"
read -r hash scan_type file_name <<<"$(python3 -c '
import json
d = json.load(open("upload.json"))
print(d["hash"], d.get("scan_type", "apk"), d.get("file_name", ""))
' 2>/dev/null || true)"
[[ "$hash" =~ ^[0-9a-f]{32}$ ]] || fail_soft "MobSF upload did not return a valid md5 hash: $(head -c 300 upload.json 2>/dev/null || true)"
echo "Uploaded $apk_name to MobSF (hash=$hash, scan_type=${scan_type:-apk})."

# Reserve SCAN_RESERVE seconds of budget after the scan POST
# for the report poll and the best-effort PDF.
scan_max=$(( $(remaining) - SCAN_RESERVE ))
[ "$scan_max" -ge 60 ] || fail_soft "scan budget exhausted before triggering the scan"
scan_code="$(curl -sS --max-time "$scan_max" -X POST \
  -H "Authorization: ${mobsf_api_key}" \
  --data "hash=${hash}" --data "scan_type=${scan_type:-apk}" --data "file_name=${file_name}" \
  -o scan.json -w '%{http_code}' "${base}/api/v1/scan" 2>/dev/null || true)"
case "$scan_code" in
  200) echo "MobSF scan POST completed (HTTP 200)." ;;
  "") echo "::notice::MobSF scan POST did not return within ${scan_max}s (client timeout); polling report_json for completion." ;;
  *) echo "::warning::MobSF scan POST returned HTTP $scan_code; polling report_json in case the scan still landed server-side." ;;
esac

# Poll completion into the tmp path ONLY: report_json 404s
# ("Report not Found") until the scan lands. Nothing enters
# mobsf-report/ until validation below passes.
report_code=""
while [ "$(remaining)" -gt 0 ]; do
  report_code="$(curl -sS --max-time 60 -X POST \
    -H "Authorization: ${mobsf_api_key}" --data "hash=${hash}" \
    -o "$json_tmp" -w '%{http_code}' "${base}/api/v1/report_json" 2>/dev/null || true)"
  if [ "$report_code" = "200" ] && [ -s "$json_tmp" ]; then
    break
  fi
  sleep 15
done
[ -s "$json_tmp" ] || fail_soft "MobSF produced no JSON report within budget (scan HTTP ${scan_code:-none}, last report_json HTTP ${report_code:-none})"

# Validate the tmp report and prove it describes the shipped
# file: MobSF embeds the uploaded file's MD5/SHA-256, which must
# equal the packaged APK hashed above. OK is printed as soon as
# the hashes match; the cosmetic summary stats that follow are
# wrapped so a stats-shape surprise can never veto a
# hash-verified report (they default to "?").
python3 - "$json_tmp" "$scanned_sha256" "$hash" > report-meta.txt 2>/dev/null <<'PYEOF' || true
import json, sys
path, want_sha, want_md5 = sys.argv[1], sys.argv[2], sys.argv[3]
try:
    d = json.load(open(path))
except Exception:
    print("INVALID")
    raise SystemExit
if d.get("sha256") != want_sha or d.get("md5") != want_md5:
    print("MISMATCH")
    raise SystemExit
print("OK")
try:
    appsec = d.get("appsec") or {}
    exported = d.get("exported_count") or {}
    exported_total = sum(exported.values()) if isinstance(exported, dict) else "?"
    print(d.get("version", "?"))
    print(f'{len(appsec.get("high") or [])}/{len(appsec.get("warning") or [])}/{len(appsec.get("info") or [])}')
    print(exported_total)
except Exception:
    print("?")
    print("?")
    print("?")
PYEOF
meta_ok="$(sed -n 1p report-meta.txt 2>/dev/null || true)"
[ "$meta_ok" = "OK" ] || fail_soft "MobSF report failed validation against $apk_name (meta: ${meta_ok:-unreadable}); treating as infra failure, no report attached"
mobsf_version="$(sed -n 2p report-meta.txt 2>/dev/null || true)"; : "${mobsf_version:=?}"
finding_counts="$(sed -n 3p report-meta.txt 2>/dev/null || true)"; : "${finding_counts:=?}"
exported_total="$(sed -n 4p report-meta.txt 2>/dev/null || true)"; : "${exported_total:=?}"
mv "$json_tmp" "$json_report" || true
[ -s "$json_report" ] || fail_soft "validated report could not be moved into $report_dir"
rm -f upload.json scan.json report-meta.txt

# PDF is best-effort (tmp -> %PDF check -> mv, mirroring JSON):
# the JSON report is authoritative, so a PDF failure only warns
# and leaves pdf_report empty in the step outputs.
pdf_found=0
pdf_note="PDF report: not generated (see warning below); JSON report is authoritative."
if [ "$(remaining)" -gt "$PDF_RESERVE" ]; then
  pdf_code="$(curl -sS --max-time "$PDF_RESERVE" -X POST \
    -H "Authorization: ${mobsf_api_key}" --data "hash=${hash}" \
    -o "$pdf_tmp" -w '%{http_code}' "${base}/api/v1/download_pdf" 2>/dev/null || true)"
  if [ "$pdf_code" = "200" ] && [ -s "$pdf_tmp" ] && [ "$(head -c 4 "$pdf_tmp" 2>/dev/null || true)" = "%PDF" ]; then
    mv "$pdf_tmp" "$pdf_report" || true
    if [ -s "$pdf_report" ]; then
      pdf_found=1
      pdf_note="PDF report: ${pdf_report} ($(stat -c%s "$pdf_report") bytes)."
    fi
  else
    echo "::warning::MobSF PDF report generation failed (HTTP ${pdf_code:-none}); JSON report is authoritative."
  fi
fi
rm -f "$pdf_tmp"

curl -sS --max-time 30 -X POST \
  -H "Authorization: ${mobsf_api_key}" --data "hash=${hash}" \
  -o /dev/null "${base}/api/v1/delete_scan" >/dev/null 2>&1 || true

write_output report_found true
write_output json_report "$json_report"
if [ "$pdf_found" -eq 1 ]; then
  write_output pdf_report "$pdf_report"
else
  write_output pdf_report ""
fi

write_summary "report produced (advisory, not a gate)" \
  "Scanned APK: $apk_name" \
  "APK SHA-256: $scanned_sha256 (the packaged file uploaded with the Release; report MD5/SHA-256 verified against it)" \
  "JSON report: $json_report ($(stat -c%s "$json_report") bytes, MobSF $mobsf_version)" \
  "$pdf_note" \
  "AppSec findings (high/warning/info): $finding_counts; exported components total: $exported_total." \
  "Findings never fail this release (ENC-953); Sean triages, gate promotion is a follow-up decision."
echo "MobSF report produced: $json_report ($(stat -c%s "$json_report") bytes)."
