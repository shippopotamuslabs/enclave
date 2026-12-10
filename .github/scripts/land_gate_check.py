#!/usr/bin/env python3
"""advance-verified gate decision (ENC-555, AGENTFLOW.md \u00a75).

Owns the full decision so verified.yml is a thin caller:

  advance=yes iff the triggering CI push run's check-runs show
  BOTH `land-gate` and `assemble-release-gate` concluded success
  for the sha (bound to the triggering run via its check suite),
  OR the CI run failed and every failure is attributed to
  quarantined tests (\u00a77 carve-out, via the sibling
  collect_failed_logs.py + quarantine_gate.py scripts).

CodeQL is deliberately not consulted: it is a weekly scheduled
signal (ENC-555), not part of the verified gate.

Usage (prints exactly "yes" or "no"; diagnostics go to stderr):
  land_gate_check.py --repo OWNER/REPO --sha SHA \
    --ci-run-id ID --ci-conclusion CONCLUSION [--check-suite-id ID]

The workflow executes a copy of this script extracted from the
trusted `main` ref, never from the gated commit's tree.
"""

import argparse
import json
import os
import subprocess
import sys
import tempfile

APP_SLUG = "github-actions"
LAND_GATE = "land-gate"
ASSEMBLE_GATE = "assemble-release-gate"


def select_conclusion(check_runs, name, check_suite_id=None):
    """Latest completed conclusion for one check name.

    Filter: name match, app slug github-actions, status completed,
    and (when given) belonging to the triggering run's check
    suite. Latest by (completed_at, id) wins \u2014 the monotonically
    increasing id deterministically breaks same-second ties toward
    the most recently created run. Returns "missing" when no
    completed run matches.
    """
    def matches(c):
        if c.get("name") != name:
            return False
        if (c.get("app") or {}).get("slug") != APP_SLUG:
            return False
        if c.get("status") != "completed":
            return False
        if check_suite_id is not None:
            if (c.get("check_suite") or {}).get("id") != check_suite_id:
                return False
        return True

    completed = [c for c in check_runs if matches(c)]
    if not completed:
        return "missing"
    completed.sort(key=lambda c: (c.get("completed_at") or "", c.get("id") or 0))
    return completed[-1].get("conclusion") or "missing"


def parse_paginated(text):
    """Collect check_runs from concatenated gh --paginate JSON docs."""
    runs = []
    decoder = json.JSONDecoder()
    idx = 0
    text = text.strip()
    while idx < len(text):
        doc, idx = decoder.raw_decode(text, idx)
        runs.extend(doc.get("check_runs", []))
        while idx < len(text) and text[idx].isspace():
            idx += 1
    return runs


def fetch_check_runs(repo, sha):
    # filter=all: the API default (latest) would hide earlier
    # completed runs of the same name before selection can run.
    url = f"repos/{repo}/commits/{sha}/check-runs?per_page=100&filter=all"
    proc = subprocess.run(
        ["gh", "api", "--paginate", url],
        capture_output=True, text=True, check=True)
    return parse_paginated(proc.stdout)


def decide_advance(land_gate, assemble_gate, ci_conclusion,
                   all_quarantined=None):
    """Pure precedence: both CI gates green, else \u00a77 carve-out."""
    if land_gate == "success" and assemble_gate == "success":
        return "yes"
    if ci_conclusion == "failure" and all_quarantined is True:
        return "yes"
    return "no"


def quarantine_all(run_id, script_dir):
    """True iff every failure in the CI run is quarantined (\u00a77).

    Runs the sibling collect/quarantine scripts located next to
    this file (the trusted copies extracted by the workflow).
    """
    try:
        with tempfile.TemporaryDirectory() as td:
            log = os.path.join(td, "failed.log")
            subprocess.run(
                ["python3", os.path.join(script_dir, "collect_failed_logs.py"),
                 "--run-id", str(run_id), "--out", log],
                check=True, capture_output=True, text=True)
            cmd = ["python3", os.path.join(script_dir, "quarantine_gate.py"),
                   "--log-file", log, "--verdict-only"]
            trusted_json = os.path.join(script_dir, "agentflow-quarantine.json")
            if os.path.exists(trusted_json):
                cmd += ["--quarantine", trusted_json]
            out = subprocess.run(cmd, check=True, capture_output=True, text=True)
            return out.stdout.strip() == "true"
    except (subprocess.CalledProcessError, OSError) as e:
        # Fail closed: attribution errors never advance `verified`.
        print(f"quarantine attribution failed ({e}); treating as not quarantined",
              file=sys.stderr)
        return False


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--repo", required=True, help="OWNER/REPO")
    ap.add_argument("--sha", required=True, help="push commit sha")
    ap.add_argument("--ci-run-id", required=True, help="triggering CI run id")
    ap.add_argument("--ci-conclusion", required=True,
                    help="triggering CI run conclusion")
    ap.add_argument("--check-suite-id", type=int, default=None,
                    help="check suite of the triggering CI run")
    args = ap.parse_args(argv)
    runs = fetch_check_runs(args.repo, args.sha)
    land = select_conclusion(runs, LAND_GATE, args.check_suite_id)
    assemble = select_conclusion(runs, ASSEMBLE_GATE, args.check_suite_id)
    all_quarantined = None
    if not (land == "success" and assemble == "success") \
            and args.ci_conclusion == "failure":
        script_dir = os.path.dirname(os.path.abspath(__file__))
        all_quarantined = quarantine_all(args.ci_run_id, script_dir)
    print(f"land-gate={land} assemble-release-gate={assemble} "
          f"ci={args.ci_conclusion} all_quarantined={all_quarantined}",
          file=sys.stderr)
    print(decide_advance(land, assemble, args.ci_conclusion, all_quarantined))
    return 0


if __name__ == "__main__":
    sys.exit(main())
