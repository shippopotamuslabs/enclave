#!/usr/bin/env python3
"""Latest completed land-gate check-run conclusion for a commit sha.

Extracted from verified.yml (ENC-555 Chomp Medium): the gate
decision — filter check-runs by name/app/status, take the latest
completed, fall back to "missing" — lives here with unit tests
instead of as a jq string inside workflow bash, and pagination is
handled by fetching every page ("--paginate") instead of trusting
the first 100 check-runs.

Usage:
  land_gate_check.py --repo OWNER/REPO --sha SHA   (gh api, all pages)
  land_gate_check.py --input-file runs.json        (single-page JSON, tests)

Prints exactly one line: the conclusion, or "missing".
"""

import argparse
import json
import subprocess
import sys

CHECK_NAME = "land-gate"
APP_SLUG = "github-actions"


def select_conclusion(check_runs):
    """Conclusion of the latest completed land-gate check-run.

    Filter: name == land-gate, app slug == github-actions,
    status == completed. Latest by completed_at wins (re-runs of
    the same sha produce multiple land-gate check-runs). Returns
    "missing" when no completed land-gate check-run exists.
    """
    completed = [
        c for c in check_runs
        if c.get("name") == CHECK_NAME
        and (c.get("app") or {}).get("slug") == APP_SLUG
        and c.get("status") == "completed"
    ]
    if not completed:
        return "missing"
    completed.sort(key=lambda c: c.get("completed_at") or "")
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
    proc = subprocess.run(
        ["gh", "api", "--paginate",
         f"repos/{repo}/commits/{sha}/check-runs?per_page=100"],
        capture_output=True, text=True, check=True)
    return parse_paginated(proc.stdout)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--repo", help="OWNER/REPO for the gh api fetch")
    ap.add_argument("--sha", help="commit sha to fetch check-runs for")
    ap.add_argument("--input-file",
                    help="read one check-runs JSON document from a file (tests)")
    args = ap.parse_args(argv)
    if args.input_file:
        with open(args.input_file) as f:
            runs = parse_paginated(f.read())
    elif args.repo and args.sha:
        runs = fetch_check_runs(args.repo, args.sha)
    else:
        ap.error("--input-file, or both --repo and --sha, is required")
    print(select_conclusion(runs))
    return 0


if __name__ == "__main__":
    sys.exit(main())
