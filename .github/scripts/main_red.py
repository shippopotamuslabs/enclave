#!/usr/bin/env python3
"""Main-red automation core (ENC-504, contracts/AGENTFLOW.md §6).

Subcommands:
  select   -- heuristic offender selection from failed-log implicated
             files (fallback when no test command can be derived)
  bisect   -- real bisect of verified..head running a derived test
             command at candidate commits; a proven cross-change
             collision (offender passes alone on base, fails in the
             range) returns mode "range", otherwise mode "single"
             for the first failing commit
  revert   -- revert one commit (or a range with --range-base),
             optionally on a fresh --branch for the PR fallback;
             exit 4 on conflict
  reland   -- after a range revert, cherry-pick range commits back
             one at a time, keeping only those passing the test cmd
  report-quarantined -- comment quarantined failures on their fix
             tickets (contracts/AGENTFLOW.md §7)
  reopen   -- comment + reopen every landed ticket in offender.json

Stdlib only (plus sibling agentflow_linear/quarantine_gate modules).
"""

import argparse
import json
import os
import re
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

PATH_RE = re.compile(r"[\w./-]+\.(?:kt|kts|ts|rs|rules|yml|yaml)\b")
EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"


def parse_implicated(log_text, known_files):
    """File paths named in failure logs, intersected with range files."""
    found = {raw.lstrip("./") for raw in PATH_RE.findall(log_text)}
    known = set(known_files)
    hits = sorted(p for p in found if p in known)
    if hits:
        return hits
    by_base = {}
    for k in known:
        by_base.setdefault(k.rsplit("/", 1)[-1], []).append(k)
    out = []
    for p in sorted(found):
        out.extend(by_base.get(p.rsplit("/", 1)[-1], []))
    return sorted(set(out))


def _ticket_keys(subjects):
    import agentflow_linear as al
    return al.parse_ticket_keys(subjects)


def _offender(sha, subject, mode, range_base, basis, confidence, landed_tickets):
    """Single consistent offender shape for every code path."""
    return {
        "sha": sha,
        "subject": subject,
        "mode": mode,
        "range_base": range_base or "",
        "basis": basis,
        "confidence": confidence,
        "landed_tickets": landed_tickets,
    }


def select_offender(commits, implicated_files, base=""):
    """Heuristic selection (fallback when bisect cannot run)."""
    if not commits:
        raise ValueError("empty range")
    if len(commits) == 1:
        c = commits[0]
        return _offender(
            c["sha"], c["subject"], "single", "",
            "single-commit range", "exact",
            _ticket_keys([c["subject"]]))
    implicated = set(implicated_files)
    candidates = [c for c in commits if implicated & set(c["files"])]
    if candidates:
        c = candidates[-1]
        touched = sorted(implicated & set(c["files"]))
        return _offender(
            c["sha"], c["subject"], "single", "",
            f"newest commit touching implicated files: {touched}",
            "log-implicated", _ticket_keys([c["subject"]]))
    c = commits[-1]
    return _offender(
        c["sha"],
        f"push range {base}..{c['sha']} ({len(commits)} commits)",
        "range", base,
        "no implicated-file match in range; reverting whole range (collision branch)",
        "fallback-range",
        _ticket_keys([x["subject"] for x in commits]))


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


def _emit_outputs(offender):
    gh = os.environ.get("GITHUB_OUTPUT")
    if not gh:
        return
    lines = [
        f"offender_sha={offender['sha']}",
        f"offender_subject={offender['subject']}",
        f"offender_mode={offender['mode']}",
        f"offender_range_base={offender['range_base']}",
        "landed_tickets=" + ",".join(offender["landed_tickets"]),
    ]
    if offender.get("test_cmd"):
        lines.append(f"test_cmd={offender['test_cmd']}")
    with open(gh, "a", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")


def _load_quarantine_entries(path):
    if not path or not os.path.exists(path):
        return []
    with open(path, encoding="utf-8") as fh:
        doc = json.load(fh)
    entries = doc.get("quarantined") if isinstance(doc, dict) else None
    return [e for e in entries if isinstance(e, dict) and e.get("test")] if isinstance(entries, list) else []


def attributed_tickets(verdict_result, entries):
    classes = set(verdict_result.get("quarantined_classes", []))
    out = []
    for e in entries:
        dotted = e["test"][:-6].replace("/", ".") if e["test"].endswith(".class") else e["test"]
        if dotted in classes and e.get("ticket") and e["ticket"] not in out:
            out.append(e["ticket"])
    return out


def derive_test_cmd(repo, log_text):
    """Derive a focused gradle test command from failed-log classes.

    Returns (cmd_or_None, classes). Single-class/single-module only;
    anything else returns None so callers fall back to heuristic
    selection rather than bisecting on a guessed command.
    """
    try:
        import quarantine_gate as qg
        classes = sorted(qg.parse_failed_classes(log_text))
    except Exception:
        return None, []
    if len(classes) != 1:
        return None, classes
    cls = classes[0]
    simple = cls.rsplit(".", 1)[-1]
    target = None
    for dirpath, _dirs, files in os.walk(repo):
        if "/src/test/" in dirpath or "/src/androidTest/" in dirpath:
            if f"{simple}.kt" in files:
                target = os.path.join(dirpath, f"{simple}.kt")
                break
    if not target:
        return None, classes
    rel = os.path.relpath(target, repo)
    marker = "/src/"
    if marker not in "/" + rel:
        return None, classes
    module_dir = rel.split(marker)[0]
    # module gradle path from settings includes (dir -> :a:b)
    mod = None
    settings = os.path.join(repo, "settings.gradle.kts")
    if os.path.exists(settings):
        with open(settings, encoding="utf-8") as fh:
            for inc in re.findall(r'include\("(:[^"]+)"\)', fh.read()):
                if inc.lstrip(":").replace(":", "/") == module_dir:
                    mod = inc
                    break
    if mod is None:
        parts = module_dir.split("/")
        mod = ":" + ":".join(parts) if parts and parts[0] else None
    if not mod:
        return None, classes
    build = os.path.join(repo, module_dir, "build.gradle.kts")
    suffix = "testFastDebugUnitTest"
    if os.path.exists(build):
        with open(build, encoding="utf-8", errors="replace") as fh:
            text = fh.read()
        if "testFastDebugUnitTest" in text:
            suffix = "testFastDebugUnitTest"
        elif "testFast" in text:
            suffix = "testFast"
        elif "org.jetbrains.kotlin.jvm" in text:
            suffix = "test"
    return f'./gradlew {mod}:{suffix} --tests "{cls}"', classes


def _run_test_at(repo, sha, test_cmd):
    _git(repo, "checkout", "-f", sha, "--quiet", check=False)
    res = subprocess.run(test_cmd, shell=True, cwd=repo,
                         capture_output=True, text=True)
    return res.returncode == 0


def _test_alone_on_base(repo, base, commit_sha, test_cmd):
    """True/False for alone-on-base result, None on cherry-pick conflict."""
    tmp = tempfile.mkdtemp(prefix="main-red-alone-")
    worktree = os.path.join(tmp, "wt")
    try:
        add = _git(repo, "worktree", "add", "--detach", worktree, base, check=False)
        if add.returncode != 0:
            return None
        cp = _git(worktree, "cherry-pick", commit_sha, check=False)
        if cp.returncode != 0:
            _git(worktree, "cherry-pick", "--abort", check=False)
            return None
        res = subprocess.run(test_cmd, shell=True, cwd=worktree,
                             capture_output=True, text=True)
        return res.returncode == 0
    finally:
        _git(repo, "worktree", "remove", "--force", worktree, check=False)


def bisect_range(repo, base, head, test_cmd, commits):
    """Real bisect; returns (offender, steps). Restores head checkout."""
    steps = []

    def test_at(sha, label):
        ok = _run_test_at(repo, sha, test_cmd)
        steps.append({"sha": sha, "label": label,
                      "result": "pass" if ok else "fail"})
        return ok

    try:
        if len(commits) == 1:
            c = commits[0]
            return _offender(c["sha"], c["subject"], "single", "",
                             "single-commit range (CI already failed at head)",
                             "exact", _ticket_keys([c["subject"]])), steps
        if test_at(head, "head"):
            return _offender(
                head, f"push range {base}..{head} ({len(commits)} commits)",
                "range", base,
                "head passes derived test command; cannot isolate (command mismatch or collision)",
                "fallback-range", _ticket_keys([c["subject"] for c in commits])), steps
        if base and base != EMPTY_TREE and not test_at(base, "base"):
            return _offender(
                head, f"push range {base}..{head} ({len(commits)} commits)",
                "range", base,
                "base (verified) also fails derived test command; cannot bisect",
                "fallback-range", _ticket_keys([c["subject"] for c in commits])), steps
        lo, hi = -1, len(commits) - 1  # lo: known-good index (-1 = base), hi: known-bad
        while hi - lo > 1:
            mid = (lo + hi) // 2
            if test_at(commits[mid]["sha"], f"bisect-{mid}"):
                lo = mid
            else:
                hi = mid
        offender = commits[hi]
        alone = _test_alone_on_base(repo, base, offender["sha"], test_cmd) if base else None
        steps.append({"sha": offender["sha"], "label": "alone-on-base",
                      "result": "conflict" if alone is None else ("pass" if alone else "fail")})
        if alone is True:
            return _offender(
                head, f"push range {base}..{head} ({len(commits)} commits)",
                "range", base,
                f"collision proven: first-failing {offender['sha']} passes alone on base but fails in range",
                "bisect-collision", _ticket_keys([c["subject"] for c in commits])), steps
        return _offender(
            offender["sha"], offender["subject"], "single", "",
            f"bisect first-failing commit {offender['sha']} (alone-on-base: {alone})",
            "bisect", _ticket_keys([offender["subject"]])), steps
    finally:
        _git(repo, "checkout", "-f", head, "--quiet", check=False)


def cmd_select(args):
    commits = range_commits(args.repo, args.base, args.head)
    known = sorted({f for c in commits for f in c["files"]})
    log_text = ""
    if args.log_file:
        with open(args.log_file, encoding="utf-8", errors="replace") as fh:
            log_text = fh.read()
    implicated = parse_implicated(log_text, known)
    offender = select_offender(commits, implicated, base=args.base)
    offender.update({
        "implicated_files": implicated,
        "range": f"{args.base}..{args.head}",
        "range_size": len(commits),
        "bisect_steps": [],
        "test_cmd": "",
    })
    if args.out:
        with open(args.out, "w", encoding="utf-8") as fh:
            json.dump(offender, fh, indent=2)
    print(json.dumps(offender, indent=2))
    _emit_outputs(offender)
    return 0


def cmd_bisect(args):
    commits = range_commits(args.repo, args.base, args.head)
    known = sorted({f for c in commits for f in c["files"]})
    log_text = ""
    if args.log_file:
        with open(args.log_file, encoding="utf-8", errors="replace") as fh:
            log_text = fh.read()
    implicated = parse_implicated(log_text, known)
    test_cmd, _classes = derive_test_cmd(args.repo, log_text)
    base = args.base
    if not base:
        m = _git(args.repo, "rev-parse", f"{commits[0]['sha']}~1", check=False)
        base = m.stdout.strip() if m.returncode == 0 else EMPTY_TREE
    if test_cmd:
        offender, steps = bisect_range(args.repo, base, args.head, test_cmd, commits)
    else:
        offender = select_offender(commits, implicated, base=base)
        offender["basis"] = "bisect unavailable (no derived test cmd); heuristic: " + offender["basis"]
        steps = []
    offender.update({
        "implicated_files": implicated,
        "range": f"{base}..{args.head}",
        "range_size": len(commits),
        "bisect_steps": steps,
        "test_cmd": test_cmd or "",
    })
    if args.out:
        with open(args.out, "w", encoding="utf-8") as fh:
            json.dump(offender, fh, indent=2)
    print(json.dumps(offender, indent=2))
    _emit_outputs(offender)
    return 0


def cmd_revert(args):
    """Revert --sha (or --range-base..--sha) and commit. Exit 4 = conflict.

    With --branch, the revert is committed on a fresh branch from
    HEAD (the workflow's PR fallback); the branch is removed again
    on conflict.
    """
    start_head = _git(args.repo, "rev-parse", "HEAD", check=False).stdout.strip()
    if args.branch:
        res = _git(args.repo, "checkout", "-b", args.branch, check=False)
        if res.returncode != 0:
            print(f"cannot create branch {args.branch}", file=sys.stderr)
            return 4
    target = f"{args.range_base}..{args.sha}" if args.range_base else args.sha
    res = _git(args.repo, "revert", "--no-commit", target, check=False)
    if res.returncode != 0:
        _git(args.repo, "revert", "--abort", check=False)
        if args.branch:
            _git(args.repo, "checkout", "-f", start_head, "--quiet", check=False)
            _git(args.repo, "branch", "-D", args.branch, check=False)
        print(f"revert conflict for {target}; aborting", file=sys.stderr)
        return 4
    _git(args.repo, "add", "-A")
    _git(args.repo, "commit", "-m", args.message)
    sha = _git(args.repo, "rev-parse", "HEAD").stdout.strip()
    print(f"revert_sha={sha}")
    gh_output = os.environ.get("GITHUB_OUTPUT")
    if gh_output:
        with open(gh_output, "a", encoding="utf-8") as fh:
            fh.write(f"revert_sha={sha}\n")
    return 0


def cmd_reland(args):
    """Re-land range commits one at a time after a range revert."""
    commits = range_commits(args.repo, args.range_base, args.head)
    test_cmd = args.test_cmd or ""
    if not test_cmd and args.log_file:
        with open(args.log_file, encoding="utf-8", errors="replace") as fh:
            test_cmd, _ = derive_test_cmd(args.repo, fh.read())
    relanded, skipped = [], []
    for c in commits:
        cp = _git(args.repo, "cherry-pick", c["sha"], check=False)
        if cp.returncode != 0:
            _git(args.repo, "cherry-pick", "--abort", check=False)
            skipped.append({"sha": c["sha"], "reason": "cherry-pick conflict"})
            continue
        if test_cmd:
            res = subprocess.run(test_cmd, shell=True, cwd=args.repo,
                                 capture_output=True, text=True)
            if res.returncode != 0:
                _git(args.repo, "reset", "--hard", "HEAD~1", check=False)
                skipped.append({"sha": c["sha"], "reason": "test command fails"})
                continue
        relanded.append(c["sha"])
    result = {"relanded": relanded, "skipped": skipped, "test_cmd": test_cmd}
    if args.out:
        with open(args.out, "w", encoding="utf-8") as fh:
            json.dump(result, fh, indent=2)
    print(json.dumps(result, indent=2))
    gh_output = os.environ.get("GITHUB_OUTPUT")
    if gh_output:
        with open(gh_output, "a", encoding="utf-8") as fh:
            fh.write(f"relanded_count={len(relanded)}\n")
            fh.write("relanded=" + ",".join(relanded) + "\n")
    return 0


def cmd_report_quarantined(args):
    import quarantine_gate as qg
    import agentflow_linear as al
    entries = _load_quarantine_entries(args.quarantine)
    with open(args.log_file, encoding="utf-8", errors="replace") as fh:
        result = qg.verdict(fh.read(), entries)
    tickets = attributed_tickets(result, entries)
    if not tickets:
        print("report-quarantined: no attributed fix tickets")
        return 0
    with open(args.body_file, encoding="utf-8", errors="replace") as fh:
        body = fh.read()
    client = al.client_or_none()
    if client is None:
        print(f"report-quarantined: would comment on {tickets} (no Linear key)", file=sys.stderr)
        return 0
    for key in tickets:
        uuid = client.issue_uuid(key)
        if uuid:
            client.comment(uuid, body)
            print(f"commented quarantined failure on {key}")
    return 0


def cmd_reopen(args):
    import agentflow_linear as al
    with open(args.offender, encoding="utf-8") as fh:
        offender = json.load(fh)
    with open(args.body_file, encoding="utf-8", errors="replace") as fh:
        body = fh.read()
    client = al.client_or_none()
    if client is None:
        print("reopen: no Linear key; skipped", file=sys.stderr)
        return 0
    in_progress = client.state_id("In Progress")
    for key in offender.get("landed_tickets", []):
        uuid = client.issue_uuid(key)
        if not uuid:
            continue
        client.comment(uuid, body)
        if in_progress:
            client.set_state(uuid, in_progress)
        print(f"reopened {key}")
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

    p = sub.add_parser("bisect")
    p.add_argument("--repo", default=".")
    p.add_argument("--base", default="")
    p.add_argument("--head", default="HEAD")
    p.add_argument("--log-file", default="")
    p.add_argument("--job-name", default="")
    p.add_argument("--out", default="")
    p.set_defaults(func=cmd_bisect)

    p = sub.add_parser("revert")
    p.add_argument("--repo", default=".")
    p.add_argument("--sha", required=True)
    p.add_argument("--range-base", default="")
    p.add_argument("--branch", default="")
    p.add_argument("--message", required=True)
    p.set_defaults(func=cmd_revert)

    p = sub.add_parser("reland")
    p.add_argument("--repo", default=".")
    p.add_argument("--range-base", required=True)
    p.add_argument("--head", required=True)
    p.add_argument("--test-cmd", default="")
    p.add_argument("--log-file", default="")
    p.add_argument("--out", default="")
    p.set_defaults(func=cmd_reland)

    p = sub.add_parser("report-quarantined")
    p.add_argument("--log-file", required=True)
    p.add_argument("--body-file", required=True)
    p.add_argument("--quarantine", default=".github/agentflow-quarantine.json")
    p.set_defaults(func=cmd_report_quarantined)

    p = sub.add_parser("reopen")
    p.add_argument("--offender", required=True)
    p.add_argument("--body-file", required=True)
    p.set_defaults(func=cmd_reopen)

    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())