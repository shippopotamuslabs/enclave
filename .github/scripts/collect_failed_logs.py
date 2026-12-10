#!/usr/bin/env python3
"""Collect failed-job logs for a workflow run (shared by
verified.yml and main-red.yml so both automations attribute
failures from identical log input).

Usage: collect_failed_logs.py --run-id ID --out PATH
Uses the gh CLI (GH_TOKEN from the calling workflow env).
"""

import argparse
import json
import os
import subprocess
import sys


def _api(path):
    out = subprocess.run(["gh", "api", path], capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(f"gh api {path} failed: {out.stderr.strip()}")
    return json.loads(out.stdout)


def collect(run_id, repo, out_path):
    jobs = []
    page = 1
    while True:
        data = _api(f"repos/{repo}/actions/runs/{run_id}/jobs?per_page=100&page={page}")
        batch = data.get("jobs", [])
        jobs.extend(batch)
        if len(batch) < 100:
            break
        page += 1
    failed = [j for j in jobs if j.get("conclusion") == "failure"]
    with open(out_path, "w", encoding="utf-8") as fh:
        for job in failed:
            fh.write(f"===== job {job.get('id')} {job.get('name')} =====\n")
            res = subprocess.run(
                ["gh", "api", f"repos/{repo}/actions/jobs/{job['id']}/logs"],
                capture_output=True, text=True)
            if res.returncode == 0:
                fh.write(res.stdout)
            else:
                fh.write(f"(logs unavailable for job {job.get('id')})\n")
    print(f"collected logs for {len(failed)} failed job(s) -> {out_path}")
    return len(failed)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", ""))
    args = parser.parse_args(argv)
    if not args.repo:
        parser.error("--repo or GITHUB_REPOSITORY is required")
    collect(args.run_id, args.repo, args.out)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())