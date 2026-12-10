#!/usr/bin/env python3
"""Main-red automation core (ENC-504, contracts/AGENTFLOW.md §6).

Subcommands:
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


def _heuristic_offender(commits, implicated_files, base=""):
    """Heuristic single-offender fallback (bisect unavailable).

    NEVER returns range mode: a whole-range revert is reserved for
    a proven collision (bisect_range alone-on-base proof), per
    contracts/AGENTFLOW.md section 6.
    """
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
        c["sha"], c["subject"], "single", "",
        "no implicated-file match in range; reverting newest commit (unproven)",
        "unproven-newest",
        _ticket_keys([c["subject"]]))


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


def _failed_job_names(log_text):
    return re.findall(r"^===== job \d+ (.+?) =====$", log_text, re.M)


def _class_module_index(repo):
    """Map simple test-class name -> (gradle_module, task_suffix).

    Built with a single repo walk: settings.gradle.kts is parsed
    once and each module's build file is read at most once, no
    matter how many failed classes derive_test_cmd resolves.
    First file wins on duplicate simple names.
    """
    settings = {}
    settings_path = os.path.join(repo, "settings.gradle.kts")
    if os.path.exists(settings_path):
        with open(settings_path, encoding="utf-8") as fh:
            for inc in re.findall(r'include\("(:[^"]+)"\)', fh.read()):
                settings[inc.lstrip(":").replace(":", "/")] = inc
    suffix_by_dir = {}
    index = {}
    for dirpath, _dirs, files in os.walk(repo):
        if "/src/test/" not in dirpath and "/src/androidTest/" not in dirpath:
            continue
        for name in files:
            if not name.endswith(".kt"):
                continue
            rel = os.path.relpath(os.path.join(dirpath, name), repo)
            if "/src/" not in "/" + rel:
                continue
            module_dir = rel.split("/src/")[0]
            if module_dir not in suffix_by_dir:
                suffix = "testFastDebugUnitTest"
                build = os.path.join(repo, module_dir, "build.gradle.kts")
                if os.path.exists(build):
                    with open(build, encoding="utf-8", errors="replace") as fh:
                        text = fh.read()
                    if "testFastDebugUnitTest" in text:
                        suffix = "testFastDebugUnitTest"
                    elif "testFast" in text:
                        suffix = "testFast"
                    elif "org.jetbrains.kotlin.jvm" in text:
                        suffix = "test"
                suffix_by_dir[module_dir] = suffix
            mod = settings.get(module_dir,
                               ":" + ":".join(module_dir.split("/")))
            index.setdefault(name[:-3], (mod, suffix_by_dir[module_dir]))
    return index


def derive_test_cmd(repo, log_text):
    """Derive a focused gradle test command from failed-log classes.

    Returns (cmd_or_None, classes). Screenshot jobs bisect on the
    root validate task (golden mismatches have no single test
    class). Otherwise all failed classes must resolve to one module.
    """
    jobs = _failed_job_names(log_text)
    if any(n == "screenshot-tests" for n in jobs):
        return "./gradlew validateDebugScreenshotTest", []
    try:
        import quarantine_gate as qg
        classes = sorted(qg.parse_failed_classes(log_text))
    except Exception:
        return None, []
    if not classes:
        return None, classes
    index = _class_module_index(repo)
    resolved = [index.get(c.rsplit(".", 1)[-1]) for c in classes]
    if any(r is None for r in resolved):
        return None, classes
    modules = {(m, s) for m, s in resolved}
    if len(modules) != 1:
        return None, classes
    (mod, suffix), = modules
    tests = " ".join(f'--tests "{c}"' for c in classes)
    return f"./gradlew {mod}:{suffix} {tests}", classes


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
                head, commits[-1]["subject"], "single", "",
                "head passes derived test command; cannot isolate - reverting head (unproven)",
                "unproven-head", _ticket_keys([commits[-1]["subject"]])), steps
        if base and base != EMPTY_TREE and not test_at(base, "base"):
            first = commits[0]
            return _offender(
                first["sha"], first["subject"], "single", "",
                "base (verified) also fails derived test command; cannot bisect - reverting first range commit (unproven)",
                "unproven-first", _ticket_keys([first["subject"]])), steps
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
        offender = _heuristic_offender(commits, implicated, base=base)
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


def _abort_revert(args, start_head):
    """Abort an in-progress revert and restore the starting tree.

    With --branch, also return to start_head and drop the branch
    created for the PR-fallback revert.
    """
    _git(args.repo, "revert", "--abort", check=False)
    _git(args.repo, "reset", "--hard", "HEAD", check=False)
    if args.branch:
        _git(args.repo, "checkout", "-f", start_head, "--quiet", check=False)
        _git(args.repo, "branch", "-D", args.branch, check=False)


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
        _abort_revert(args, start_head)
        print(f"revert conflict for {target}; aborting", file=sys.stderr)
        return 4
    # Stage tracked changes only: untracked intermediates (e.g. a
    # bisect offender.json in the repo root) must never be swept
    # into the revert commit.
    _git(args.repo, "add", "-u")
    cres = _git(args.repo, "commit", "-m", args.message, check=False)
    if cres.returncode != 0:
        _abort_revert(args, start_head)
        print(f"revert commit failed for {target}; aborting", file=sys.stderr)
        return 4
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