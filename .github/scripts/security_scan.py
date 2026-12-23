#!/usr/bin/env python3
"""Dependency-scan runner for .github/workflows/security-dependencies.yml (ENC-951).

One parameterized loop drives both binary-scanner jobs; the genuinely
different parsers and summary tables stay separate functions below.

  security_scan.py cargo [--out-dir DIR]
  security_scan.py osv [--out-dir DIR] [--osv-bin PATH] [--target LF ...]

Cargo mode audits the fixed first-party Cargo.lock list with
`cargo audit --format json`. OSV mode runs the pinned osv-scanner
binary over the fixed npm/PyPI lockfiles plus every in-tree Gradle
lockfile (`**/*.lockfile` outside third_party; zero today is a
reported zero, not a silent skip).

Contract (unchanged from the workflow-heredoc era):
  - Scanner exit 0 = clean, 1 = advisories found. Anything else, a
    missing expected lockfile, or unparseable scanner JSON is an
    EXECUTION failure (fail closed: never report a count we did not
    read). Findings alone never fail the step.
  - Writes $GITHUB_OUTPUT (findings_total / exec_failed /
    advisory_summary) and appends the per-lockfile table to
    $GITHUB_STEP_SUMMARY. Exits 1 iff an execution failure occurred,
    so the job goes red directly; the workflow's verdict job owns
    schedule-vs-PR findings redness.

Stdlib only. Tests: test_security_scan.py (stub scanner executables,
no network).
"""

import argparse
import json
import os
import re
import subprocess
import sys

DELIMITER = "ENC951_EOF"
ADVISORY_CAP = 50

CARGO_LOCKFILES = (
    "Cargo.lock",
    "third_party/agent_core/Cargo.lock",
    "third_party/classifier_core/Cargo.lock",
)
OSV_FIXED_TARGETS = (
    "functions/package-lock.json",
    "relay/package-lock.json",
    "scripts/requirements-chat-title.txt",
)


class ParseError(Exception):
    """Scanner JSON exists but carries no trustworthy count."""


def emit_outputs(out_path, total, advisory_md, exec_failed):
    """Append the standard job outputs to $GITHUB_OUTPUT."""
    with open(out_path, "a") as fh:
        fh.write(f"findings_total={total}\n")
        fh.write(f"exec_failed={'true' if exec_failed else 'false'}\n")
        fh.write(f"advisory_summary<<{DELIMITER}\n")
        fh.write(advisory_md + "\n")
        fh.write(f"{DELIMITER}\n")


def _append_advisory_section(adv_path, heading, lines):
    with open(adv_path, "a") as fh:
        fh.write(f"#### {heading}\n")
        for line in lines[:ADVISORY_CAP]:
            fh.write(f"- {line}\n")
        if len(lines) > ADVISORY_CAP:
            fh.write(f"- …and {len(lines) - ADVISORY_CAP} more (see run log)\n")


def parse_cargo_audit(lf, json_path, adv_path):
    """Parse one cargo-audit JSON. Returns (markdown_row, count)."""
    with open(json_path) as fh:
        d = json.load(fh)
    v = d.get("vulnerabilities", {}) or {}
    count = v.get("count")
    if count is None:
        raise ParseError(f"vulnerabilities.count missing for {lf}")
    warnings = d.get("warnings", {}) or {}
    deps = (d.get("lockfile", {}) or {}).get("dependency-count", "?")
    row = (
        f"| {lf} | {deps} | {count} "
        f"| {len(warnings.get('unmaintained', []))} "
        f"| {len(warnings.get('unsound', []))} "
        f"| {len(warnings.get('yanked', []))} |"
    )
    vulns = v.get("list", []) or []
    if vulns:
        lines = sorted({
            f"{x.get('advisory', {}).get('id', '?')} — "
            f"{x.get('package', {}).get('name', '?')} "
            f"{x.get('package', {}).get('version', '?')}"
            for x in vulns
        })
        _append_advisory_section(
            adv_path, f"crates.io — {lf} ({len(lines)} distinct)", lines)
    return row, count


def parse_osv_lockfile(lf, json_path, adv_path, log_path):
    """Parse one osv-scanner JSON (+ log). Returns (markdown_row, instances).

    osv-scanner JSON lists only packages WITH advisories, so the
    "packages scanned" ingestion proof comes from the scanner log
    line ("... found N packages").
    """
    with open(json_path) as fh:
        d = json.load(fh)
    scanned = "?"
    try:
        with open(log_path) as fh:
            log_text = fh.read()
        m = re.search(r"found (\d+) packages", log_text)
        if m:
            scanned = int(m.group(1))
            # osv-scanner also logs "Filtered M local/unscannable
            # package/s" (e.g. loose PyPI specifiers it cannot pin):
            # those were never scanned, so they must not inflate the
            # ingestion proof (ENC-951 fix round).
            f = re.search(r"Filtered (\d+) local/unscannable", log_text)
            if f:
                scanned -= int(f.group(1))
    except OSError:
        pass
    vuln_packages = 0
    instances = 0
    ids = set()
    vuln_lines = []
    for result in d.get("results", []) or []:
        for pkg in result.get("packages", []) or []:
            vuln_packages += 1
            for vuln in pkg.get("vulnerabilities", []) or []:
                instances += 1
                vid = vuln.get("id", "?")
                ids.add(vid)
                p = pkg.get("package", {}) or {}
                vuln_lines.append(
                    f"{vid} — {p.get('name', '?')} {p.get('version', '?')}")
    row = f"| {lf} | {scanned} | {vuln_packages} | {instances} | {len(ids)} |"
    if vuln_lines:
        distinct = sorted(set(vuln_lines))
        _append_advisory_section(
            adv_path,
            f"OSV lockfiles — {lf} ({len(ids)} distinct advisories, {instances} instances)",
            distinct,
        )
    return row, instances


def _failure_row(lf, label, ncols):
    cells = [lf, label] + ["-"] * (ncols - 2)
    return "| " + " | ".join(cells) + " |"


def _run_scanner(argv, out_path, log_path, merge_stderr):
    """Run one scanner invocation; return its exit code.

    cargo style: JSON to stdout file, stderr to <log>.stderr.
    osv style: scanner writes the JSON itself; stdout+stderr merged
    to <log> (the ingestion-proof line is parsed from there).
    """
    with open(out_path if not merge_stderr else log_path, "wb") as out_fh:
        err_fh = subprocess.STDOUT if merge_stderr else open(log_path, "wb")
        try:
            proc = subprocess.run(argv, stdout=out_fh, stderr=err_fh)
        finally:
            if not merge_stderr:
                err_fh.close()
    return proc.returncode


def scan_targets(kind, targets, out_dir, adv_path):
    """Shared scan loop. Returns (total_instances, exec_failed, rows)."""
    rows = []
    total = 0
    exec_failed = False
    for lf in targets:
        if not os.path.isfile(lf):
            print(f"::error::expected lockfile missing: {lf} (execution failure)")
            exec_failed = True
            rows.append(_failure_row(lf, "MISSING", kind["ncols"]))
            continue
        out = os.path.join(out_dir, kind["out_name"](lf))
        log = out + kind["log_suffix"]
        ec = _run_scanner(kind["argv"](lf, out), out, log, kind["merge_stderr"])
        if ec not in (0, 1):
            print(f"::error::{kind['label']} execution failed for {lf} (exit {ec})")
            try:
                with open(log) as fh:
                    sys.stdout.write(fh.read())
            except OSError:
                pass
            exec_failed = True
            rows.append(_failure_row(lf, f"EXEC-FAILED (exit {ec})", kind["ncols"]))
            continue
        try:
            row, count = kind["parse"](lf, out, adv_path)
        except (ParseError, OSError, ValueError) as exc:
            print(f"::error::could not parse {kind['label']} JSON for {lf} (execution failure): {exc}")
            exec_failed = True
            rows.append(_failure_row(lf, "UNPARSEABLE", kind["ncols"]))
            continue
        rows.append(row)
        total += count
    return total, exec_failed, rows


def cargo_summary(rows, total, exec_failed, n_targets):
    lines = [
        f"## Dependency scan — cargo-audit {os.environ.get('CARGO_AUDIT_VERSION', '?')} (crates.io)",
        "",
        f"Event: {os.environ.get('GITHUB_EVENT_NAME', '?')} · Commit: {os.environ.get('GITHUB_SHA', '?')}",
        f"Lockfiles scanned: {n_targets} (every expected lockfile has a row below, including MISSING/EXEC-FAILED)",
        "",
        "| Lockfile | Dependencies | Advisories | Unmaintained | Unsound | Yanked |",
        "|---|---|---|---|---|---|",
        *rows,
        "",
        f"**Total advisory instances (crates.io): {total}**",
    ]
    if exec_failed:
        lines += [
            "",
            "EXECUTION FAILURE on at least one lockfile (see rows above) — counts for those rows are NOT a clean result.",
        ]
    return "\n".join(lines) + "\n"


def osv_summary(rows, total, exec_failed, n_fixed, n_gradle):
    lines = [
        f"## Dependency scan — osv-scanner {os.environ.get('OSV_SCANNER_VERSION', '?')} (npm / PyPI / Gradle lockfiles)",
        "",
        f"Event: {os.environ.get('GITHUB_EVENT_NAME', '?')} · Commit: {os.environ.get('GITHUB_SHA', '?')}",
        f"Lockfiles scanned: {n_fixed + n_gradle} ({n_fixed} fixed + {n_gradle} Gradle lockfile(s) found by glob — zero is reported, not hidden)",
        "",
        "| Lockfile | Packages scanned | Packages with advisories | Vuln instances | Distinct advisories |",
        "|---|---|---|---|---|",
        *rows,
        "",
        f"**Total advisory instances (OSV lockfiles): {total}**",
        "",
        "Notes: scripts/requirements-chat-title.txt uses loose specifiers (>=); packages OSV cannot pin to a version are filtered by OSV itself and appear as fewer packages above — the declared count is visible in the file. Gradle lockfile coverage activates automatically when the first **/*.lockfile lands.",
    ]
    if exec_failed:
        lines += [
            "",
            "EXECUTION FAILURE on at least one lockfile (see rows above) — counts for those rows are NOT a clean result.",
        ]
    return "\n".join(lines) + "\n"


def _tr(path):
    return path.replace("/", "_")


def _cargo_kind():
    return {
        "label": "cargo audit",
        "ncols": 6,
        "out_name": lambda lf: f"audit-{_tr(lf)}.json",
        "log_suffix": ".stderr",
        "merge_stderr": False,
        "argv": lambda lf, out: ["cargo", "audit", "--file", lf, "--format", "json"],
        "parse": parse_cargo_audit,
    }


def _osv_kind(osv_bin):
    return {
        "label": "osv-scanner",
        "ncols": 5,
        "out_name": lambda lf: f"osv-{_tr(lf)}.json",
        "log_suffix": ".log",
        "merge_stderr": True,
        "argv": lambda lf, out: [osv_bin, "--format", "json", f"--output-file={out}", lf],
        "parse": lambda lf, out, adv: parse_osv_lockfile(lf, out, adv, out + ".log"),
    }


def _gradle_lockfiles():
    found = []
    for root, dirs, files in os.walk("."):
        dirs[:] = [d for d in dirs if d not in ("third_party", ".git")]
        for name in files:
            if name.endswith(".lockfile"):
                found.append(os.path.join(root, name).removeprefix("./"))
    return sorted(found)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("kind", choices=("cargo", "osv"))
    ap.add_argument("--out-dir", default=os.environ.get("RUNNER_TEMP") or ".")
    ap.add_argument("--osv-bin", default=os.environ.get("OSV_SCANNER_BIN") or "osv-scanner")
    ap.add_argument("--target", action="append",
                    help="lockfile to scan (repeatable; defaults per kind)")
    args = ap.parse_args(argv)
    os.makedirs(args.out_dir, exist_ok=True)
    adv_path = os.path.join(args.out_dir, f"security-{args.kind}-advisories.md")
    open(adv_path, "w").close()

    if args.kind == "cargo":
        kind = _cargo_kind()
        targets = args.target or list(CARGO_LOCKFILES)
        fallback = "(no crates.io advisories)"
        log_name = "cargo-audit"
    else:
        kind = _osv_kind(args.osv_bin)
        fixed = args.target or list(OSV_FIXED_TARGETS)
        gradle = [] if args.target else _gradle_lockfiles()
        targets = fixed + gradle
        fallback = "(no OSV lockfile advisories)"
        log_name = "osv-scanner"

    total, exec_failed, rows = scan_targets(kind, targets, args.out_dir, adv_path)

    with open(adv_path) as fh:
        advisory_md = fh.read().rstrip("\n")
    if not advisory_md:
        advisory_md = fallback
    emit_outputs(os.environ.get("GITHUB_OUTPUT") or "/dev/null",
                 total, advisory_md, exec_failed)

    if args.kind == "cargo":
        summary = cargo_summary(rows, total, exec_failed, len(targets))
    else:
        summary = osv_summary(rows, total, exec_failed, len(fixed), len(gradle))
    with open(os.environ.get("GITHUB_STEP_SUMMARY") or "/dev/null", "a") as fh:
        fh.write(summary)

    print(f"{log_name} scan complete: total={total} "
          f"exec_failed={'true' if exec_failed else 'false'}")
    return 1 if exec_failed else 0


if __name__ == "__main__":
    sys.exit(main())
