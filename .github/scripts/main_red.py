#!/usr/bin/env python3
"""Main-red automation core (ENC-504, contracts/AGENTFLOW.md §6).

Bisects a failed push range against `verified` without a full-suite
run per commit: implicated files are parsed from the failed CI job
logs, and the offending commit is selected from the verified..head
range (single-commit ranges are exact; otherwise the newest commit
touching implicated files, with the basis recorded honestly).

Subcommands:
  select --repo . --base <verified-sha> --head <sha> --log-file F --out offender.json
  revert --repo . --sha <offender> --message "..."   (exit 4 on conflict)

Stdlib only.
"""

import argparse
import json
import re
import subprocess
import sys

PATH_RE = re.compile(r"[\w./-]+\.(?:kt|kts|ts|rs|rules|yml|yaml)\b")


def parse_implicated(log_text, known_files):
    """File paths named in failure logs, intersected with range files."""
    found = set()
    for raw in PATH_RE.findall(log_text):
        path = raw.lstrip("./")
        found.add(path)
    known = set(known_files)
    hits = sorted(p for p in found if p in known)
    if hits:
        return hits
    # Fall back to basename matches (logs often carry short paths).
    by_base = {}
    for k in known:
        by_base.setdefault(k.rsplit("/", 1)[-1], []).append(k)
    out = []
    for p in sorted(found):
        out.extend(by_base.get(p.rsplit("/", 1)[-1], []))
    return sorted(set(out))


def select_offender(commits, implicated_files, base=""):
    """commits: chronological [{sha, subject, files[]}]. Returns dict.

    mode "single": revert one commit. mode "range": no culprit could
    be isolated (e.g. a cross-change collision), so the caller
    reverts the whole verified..head range (contracts/AGENTFLOW.md
    section 6 collision branch) and clean commits are re-landed.
    """
    if not commits:
        raise ValueError("empty range")
    if len(commits) == 1:
        c = commits[0]
        return {"sha": c["sha"], "subject": c["subject"], "mode": "single",
                "basis": "single-commit range", "confidence": "exact"}
    implicated = set(implicated_files)
    candidates = [c for c in commits if implicated & set(c["files"])]
    if candidates:
        c = candidates[-1]
        touched = sorted(implicated & set(c["files"]))
        return {"sha": c["sha"], "subject": c["subject"], "mode": "single",
                "basis": f"newest commit touching implicated files: {touched}",
                "confidence": "log-implicated"}
    c = commits[-1]
    return {"sha": c["sha"],
            "subject": f"push range {base}..{c['sha']} ({len(commits)} commits)",
            "mode": "range", "range_base": base,
            "basis": "no single culprit isolated; reverting whole range (collision branch)",
            "confidence": "fallback-range"}


def _git(repo, *args, check=True):
    return subprocess.run(["git", "-C", repo, *args],
                          capture_output=True, text=True, check=check)


def range_commits(repo, base, head):
    rng = f"{head}~1..{head}" if not base else f"{base}..{head}"
    shas = _git(repo, "rev-list", "--reverse", rng).stdout.split()
    commits = []
    for sha in shas:
        subject = _git(repo, "log", "-1", "--format=%s", sha).stdout.strip()
        files = _git(repo, "show", "--name-only", "--format=", sha).stdout.split()
        commits.append({"sha": sha, "subject": subject, "files": files})
    return commits


def cmd_select(args):
    commits = range_commits(args.repo, args.base, args.head)
    known = sorted({f for c in commits for f in c["files"]})
    log_text = ""
    if args.log_file:
        with open(args.log_file, encoding="utf-8", errors="replace") as fh:
            log_text = fh.read()
    implicated = parse_implicated(log_text, known)
    offender = select_offender(commits, implicated, base=args.base)
    offender["implicated_files"] = implicated
    offender["range"] = f"{args.base}..{args.head}"
    offender["range_size"] = len(commits)
    payload = json.dumps(offender, indent=2)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as fh:
            fh.write(payload + "\n")
    print(payload)
    return 0


def cmd_revert(args):
    """Revert --sha (or --range-base..--sha) and commit. Exit 4 = conflict."""
    target = f"{args.range_base}..{args.sha}" if args.range_base else args.sha
    res = _git(args.repo, "revert", "--no-commit", target, check=False)
    if res.returncode != 0:
        _git(args.repo, "revert", "--abort", check=False)
        print(f"revert conflict for {args.sha}; aborting", file=sys.stderr)
        return 4
    _git(args.repo, "add", "-A")
    _git(args.repo, "commit", "-m", args.message)
    sha = _git(args.repo, "rev-parse", "HEAD").stdout.strip()
    print(f"revert_sha={sha}")
    gh_output = None
    import os
    gh_output = os.environ.get("GITHUB_OUTPUT")
    if gh_output:
        with open(gh_output, "a", encoding="utf-8") as fh:
            fh.write(f"revert_sha={sha}\n")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("select")
    p.add_argument("--repo", default=".")
    p.add_argument("--base", default="")
    p.add_argument("--head", default="HEAD")
    p.add_argument("--log-file", default="")
    p.add_argument("--out", default="")
    p.set_defaults(func=cmd_select)
    p = sub.add_parser("revert")
    p.add_argument("--repo", default=".")
    p.add_argument("--sha", required=True)
    p.add_argument("--range-base", default="")
    p.add_argument("--message", required=True)
    p.set_defaults(func=cmd_revert)
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())