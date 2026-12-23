#!/usr/bin/env python3
"""OSV query over the Gradle version catalog (ENC-951).

Reads gradle/libs.versions.toml, queries api.osv.dev's querybatch
(Maven ecosystem) at DECLARED versions only, and writes the proof
table to $GITHUB_STEP_SUMMARY plus the standard outputs
(findings_total / exec_failed / advisory_summary) to $GITHUB_OUTPUT.

Deliberately no Gradle invocation: cheap, and the catalog is the
declared-version surface. Entries without a declared version
(BOM/platform-managed) cannot be queried this way; they are counted
and named in the summary instead of silently skipped. Transitive
dependencies are likewise out of scope until a resolved lockfile
exists (the osv-lockfiles job globs **/*.lockfile for those).

Exit codes: 0 = query completed (findings or not; the workflow
verdict job owns schedule redness), 1 = execution failure (network,
parse, or API error — loud, never a false zero).

Usage: security_catalog_scan.py [--catalog PATH]
Tests: test_security_catalog_scan.py (stubbed transport, offline).
"""

import argparse
import json
import os
import sys
import tomllib
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from security_scan import emit_outputs  # noqa: E402

API_URL = "https://api.osv.dev/v1/querybatch"
DEFAULT_CATALOG = "gradle/libs.versions.toml"
QUERY_CHUNK = 1000  # OSV querybatch per-call limit; chunk anyway.


def build_queries(catalog):
    """Split catalog libraries into OSV queries and skipped entries.

    String-form libraries (`alias = "group:name:version"`) are
    parsed and queried like table form. [plugins] entries are never
    queried (no plugin-artifact coordinate mapping is invented
    here) but every one is NAMED in the skipped list — never silent.
    """
    versions_table = catalog.get("versions", {}) or {}
    libraries = catalog.get("libraries", {}) or {}
    plugins = catalog.get("plugins", {}) or {}
    queries, skipped = [], []
    for alias, raw in sorted(plugins.items()):
        skipped.append(f"plugin:{alias} ([plugins] entry — out of scope for OSV query, named per ENC-951)")
    for alias, lib in sorted(libraries.items()):
        if isinstance(lib, str):
            parts = lib.split(":")
            if len(parts) == 3 and all(parts):
                queries.append({
                    "package": {"name": f"{parts[0]}:{parts[1]}", "ecosystem": "Maven"},
                    "version": parts[2],
                })
            elif len(parts) == 2 and all(parts):
                skipped.append(f"{alias} (string form without version — BOM/platform-managed)")
            else:
                skipped.append(f"{alias} (unparseable string form: {lib!r})")
            continue
        if not isinstance(lib, dict):
            skipped.append(f"{alias} (non-table entry)")
            continue
        coord = lib.get("module")
        if not coord and lib.get("group") and lib.get("name"):
            coord = f"{lib['group']}:{lib['name']}"
        ver = lib.get("version")
        if isinstance(ver, dict):
            ver = versions_table.get(ver.get("ref", ""))
        if not coord:
            skipped.append(f"{alias} (no group/module)")
        elif not isinstance(ver, str) or not ver:
            skipped.append(f"{alias} (no declared version — BOM/platform-managed)")
        else:
            queries.append({
                "package": {"name": coord, "ecosystem": "Maven"},
                "version": ver,
            })
    return queries, skipped, libraries


def fetch_affected(queries, opener):
    """Query OSV in chunks. Returns (instances, affected) where
    affected is [(coord, version, [advisory_ids])] for deps with hits."""
    instances = 0
    affected = []
    for start in range(0, len(queries), QUERY_CHUNK):
        chunk = queries[start:start + QUERY_CHUNK]
        results = opener(API_URL, {"queries": chunk}).get("results", [])
        for q, r in zip(chunk, results):
            vulns = r.get("vulns", []) or []
            if vulns:
                instances += len(vulns)
                affected.append((q["package"]["name"], q["version"],
                                 [v.get("id", "?") for v in vulns]))
    return instances, affected


def _urlopen_opener(url, payload, _open=None, _sleep=None, attempts=3):
    """POST one querybatch with bounded retries (transient network
    blips must not red the weekly scan; persistent failure still
    propagates as an execution failure). Timeout honored per attempt."""
    import time
    _open = _open or urllib.request.urlopen
    _sleep = _sleep or time.sleep
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json"},
    )
    last_exc = None
    for attempt in range(attempts):
        try:
            with _open(req, timeout=120) as resp:
                return json.load(resp)
        except (OSError, ValueError) as exc:  # URLError/HTTPError are OSError kin; bad JSON too
            last_exc = exc
            if attempt + 1 < attempts:
                _sleep(2 ** attempt)
    raise last_exc


def render_summary(catalog_path, n_libraries, n_queries, skipped, affected, instances):
    header = (
        "## Dependency scan — OSV query (Gradle version catalog, Maven)\n\n"
        f"Event: {os.environ.get('GITHUB_EVENT_NAME', '?')} · "
        f"Commit: {os.environ.get('GITHUB_SHA', '?')}\n\n"
    )
    lines = [header]
    lines.append(
        f"Catalog: {catalog_path} — {n_libraries} library entries, "
        f"{n_queries} queried at declared versions, {len(skipped)} skipped (listed below).")
    lines.append("")
    lines.append("| Metric | Count |")
    lines.append("|---|---|")
    lines.append(f"| Catalog library entries | {n_libraries} |")
    lines.append(f"| Queried against OSV (Maven) | {n_queries} |")
    lines.append(f"| Skipped (no declared version) | {len(skipped)} |")
    lines.append(f"| Affected declared dependencies | {len(affected)} |")
    lines.append(f"| Advisory instances | {instances} |")
    lines.append("")
    if affected:
        lines.append("Affected declared dependencies:")
        lines.append("")
        lines.append("| Dependency | Declared version | Advisories |")
        lines.append("|---|---|---|")
        for coord, ver, ids in sorted(affected)[:50]:
            lines.append(
                f"| {coord} | {ver} | {', '.join(sorted(ids)[:10])}"
                f"{' …' if len(ids) > 10 else ''} |")
        if len(affected) > 50:
            lines.append(f"\n…and {len(affected) - 50} more affected dependencies (see run log).")
        lines.append("")
    else:
        lines.append("No advisories at declared catalog versions.")
        lines.append("")
    if skipped:
        shown = skipped[:50]
        lines.append(f"Skipped entries ({len(skipped)} total"
                     + (f", first {len(shown)} shown" if len(skipped) > 50 else "")
                     + "):")
        lines.append("")
        for entry in shown:
            lines.append(f"- {entry}")
        lines.append("")
    lines.append("Coverage note: declared versions only — no Gradle resolution, so transitive "
                 "dependencies and BOM-managed versions are out of scope for this job "
                 "(see workflow header).")
    lines.append("")
    lines.append(f"**Total advisory instances (Gradle catalog): {instances}**")
    lines.append("")
    return "\n".join(lines) + "\n"


def render_advisory_md(affected, instances):
    if not affected:
        return "(no Gradle catalog advisories)"
    adv = [f"#### Gradle catalog (Maven) — {len(affected)} affected dependencies, {instances} instances"]
    for coord, ver, ids in sorted(affected)[:50]:
        adv.append(f"- {coord} {ver}: {', '.join(sorted(ids)[:10])}")
    return "\n".join(adv)


def main(argv=None, opener=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--catalog", default=DEFAULT_CATALOG)
    args = ap.parse_args(argv)
    opener = opener or _urlopen_opener
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY") or "/dev/null"
    output_path = os.environ.get("GITHUB_OUTPUT") or "/dev/null"
    header = (
        "## Dependency scan — OSV query (Gradle version catalog, Maven)\n\n"
        f"Event: {os.environ.get('GITHUB_EVENT_NAME', '?')} · "
        f"Commit: {os.environ.get('GITHUB_SHA', '?')}\n\n"
    )
    try:
        with open(args.catalog, "rb") as fh:
            catalog = tomllib.load(fh)
        queries, skipped, libraries = build_queries(catalog)
        instances, affected = fetch_affected(queries, opener)
        summary = render_summary(args.catalog, len(libraries), len(queries),
                                 skipped, affected, instances)
        with open(summary_path, "a") as fh:
            fh.write(summary)
        emit_outputs(output_path, instances,
                     render_advisory_md(affected, instances), False)
        print(f"catalog scan complete: queried={len(queries)} "
              f"skipped={len(skipped)} instances={instances}")
        return 0
    except Exception as exc:  # execution failure: loud, never a false zero
        with open(summary_path, "a") as fh:
            fh.write(header + f"EXECUTION FAILURE querying OSV for {args.catalog}: {exc!r}\n\n"
                     "**Total advisory instances (Gradle catalog): UNKNOWN (execution failure)**\n")
        emit_outputs(output_path, 0,
                     "(Gradle catalog scan failed to execute — see step summary)", True)
        print(f"::error::Gradle catalog OSV query failed (execution failure): {exc!r}",
              file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
