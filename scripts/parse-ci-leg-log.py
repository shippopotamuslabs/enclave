#!/usr/bin/env python3
"""Parse a GitHub Actions job log for the core-infrastructure-data leg (ENC-760).

Usage:
  parse-ci-leg-log.py --run 123456 --job-substr core-infrastructure-data [--artifact-dir DIR]
  parse-ci-leg-log.py --log path/to/job.log [--artifact-dir DIR]

Phases (from log timestamps):
  job_wall      first log line -> last log line
  setup         job start -> "Unit test tasks:" line
  configure     "Calculating/Reusing configuration" -> first "> Task" line
                (falls back to daemon-start when no marker)
  compile       first "> Task" -> first data test task line
  execute       first data test task -> BUILD SUCCESSFUL/FAILED line
  gradle_build  parsed from "BUILD ... in Xm Ys"
Cache state is read from actions/cache lines; per-task test counts come from
JUnit XMLs when present, else the HTML report counters, under --artifact-dir.
"""
import argparse
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path

TS = re.compile(r"^(\d{4}-\d{2}-\d{2}T[\d:.]+Z)\s?(.*)$")
ANSI = re.compile(r"\x1b\[[0-9;]*m")
SIGNATURES = ["UnsatisfiedLinkError", "SQLiteConnectionNatives", "OutOfMemoryError",
              "Metaspace", "exit 137", "prematurely", "SIGKILL", "worker process"]


def parse_ts(s):
    return datetime.fromisoformat(s.replace("Z", "+00:00"))


def dur(a, b):
    return round((b - a).total_seconds(), 1) if a and b else None


def repo_name():
    try:
        return subprocess.check_output(
            ["gh", "repo", "view", "--json", "nameWithOwner", "--jq", ".nameWithOwner"],
            text=True).strip()
    except Exception:
        return "shippopotamuslabs/enclave"


def fetch_log(run_id, job_substr):
    jobs = json.loads(subprocess.check_output(
        ["gh", "run", "view", str(run_id), "--json", "jobs"], text=True))["jobs"]
    match = [j for j in jobs if job_substr in j["name"]]
    if not match:
        sys.exit(f"no job matching {job_substr!r} in run {run_id}: {[j['name'] for j in jobs]}")
    job = match[0]
    log = subprocess.check_output(
        ["gh", "api", f"repos/{repo_name()}/actions/jobs/{job['databaseId']}/logs"], text=True)
    return log, job


def _xml_counts(adir):
    out = {}
    for xml_path in sorted(Path(adir).rglob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        e = out.setdefault(xml_path.parent.name, {"tests": 0, "failures": 0, "errors": 0,
                                                   "skipped": 0, "classes": 0,
                                                   "suite_seconds": 0.0, "source": "xml"})
        e["tests"] += int(root.get("tests", 0))
        e["failures"] += int(root.get("failures", 0))
        e["errors"] += int(root.get("errors", 0))
        e["skipped"] += int(root.get("skipped", 0))
        e["classes"] += 1
        e["suite_seconds"] += float(root.get("time", 0) or 0)
    return out


def _html_counts(adir):
    out = {}
    for idx in sorted(Path(adir).rglob("reports/tests/*/index.html")):
        counters = re.findall(r'class="counter">(.*?)</div>', idx.read_text(errors="replace"))
        if len(counters) < 4:
            continue
        m = re.match(r"(?:(\d+)m)?([\d.]+)s", counters[3].strip())
        secs = round(int(m.group(1) or 0) * 60 + float(m.group(2)), 1) if m else None
        classes = len(list(idx.parent.glob("*/index.html")))
        out[idx.parent.name] = {"tests": int(counters[0]), "failures": int(counters[1]),
                                "errors": 0, "skipped": int(counters[2]),
                                "classes": classes, "suite_seconds": secs, "source": "html"}
    return out


def parse_artifact_dir(adir):
    """Unified per-task counts: JUnit XML when present, else HTML counters."""
    if not adir:
        return {}
    merged = _html_counts(adir)
    merged.update(_xml_counts(adir))
    for e in merged.values():
        if e["suite_seconds"] is not None:
            e["suite_seconds"] = round(e["suite_seconds"], 1)
    return merged


def parse_log(text, job, job_substr):
    times = {}
    tasks_line = build_result = build_declared = None
    first = last = None
    from_cache = 0
    junit_report = None
    primary_key = restored_key = None
    config_cache = "unknown"
    signatures = {k: 0 for k in SIGNATURES}
    test_task_starts = {}

    for raw in text.splitlines():
        line = ANSI.sub("", raw)
        m = TS.match(line)
        if not m:
            continue
        ts, body = parse_ts(m.group(1)), m.group(2)
        first = first or ts
        last = ts

        if "Unit test tasks:" in body:
            times.setdefault("gradle_invoked", ts)
            tasks_line = body.split("Unit test tasks:", 1)[1].strip()
        if "Starting a Gradle Daemon" in body:
            times.setdefault("daemon_start", ts)
        if "Calculating task graph as no cached configuration" in body:
            times.setdefault("config_start", ts)
            config_cache = "miss"
        if "Reusing configuration cache" in body or "Configuration cache entry reused" in body:
            times.setdefault("config_start", ts)
            config_cache = "hit"
        if "Configuration cache entry stored" in body:
            times["config_stored"] = ts
        if body.startswith("> Task "):
            times.setdefault("first_task", ts)
            if "FROM-CACHE" in body:
                from_cache += 1
            tm = re.match(r"> Task :(core:infrastructure:data:(\S+))\s*$", body)
            if tm and tm.group(2).startswith(("testFast", "testSlow", "testDebug")):
                test_task_starts.setdefault(tm.group(2), ts)
        bm = re.search(r"BUILD (SUCCESSFUL|FAILED) in ([\dhm s]+)", body)
        if bm:
            times.setdefault("build_end", ts)
            build_result = bm.group(1)
            build_declared = bm.group(2).strip()
        jm = re.search(r"(\d+) tests run, (\d+) passed, (\d+) skipped, (\d+) failed", body)
        if jm:
            junit_report = {"run": int(jm.group(1)), "passed": int(jm.group(2)),
                            "skipped": int(jm.group(3)), "failed": int(jm.group(4))}
        if "key: " in body and "gradle-buildcache" in body and primary_key is None:
            primary_key = body.split("key: ", 1)[1].strip()
        if "Cache restored from key:" in body and restored_key is None and "buildcache" in body:
            restored_key = body.split("Cache restored from key:", 1)[1].strip()
        for sig in signatures:
            if sig.lower() in body.lower():
                signatures[sig] += 1

    if primary_key and restored_key:
        build_cache = "exact-hit" if restored_key == primary_key else "prefix-hit (older snapshot)"
    elif restored_key:
        build_cache = "prefix-hit"
    else:
        build_cache = "unknown"

    test_start = min(test_task_starts.values()) if test_task_starts else None
    return {
        "job": job.get("name", job_substr),
        "job_url": job.get("url"),
        "job_started": job.get("startedAt"),
        "job_completed": job.get("completedAt"),
        "job_wall_s": dur(first, last),
        "setup_s": dur(first, times.get("gradle_invoked")),
        "daemon_to_config_s": dur(times.get("daemon_start"), times.get("config_start")),
        "configure_s": dur(times.get("config_start") or times.get("daemon_start"), times.get("first_task")),
        "compile_s": dur(times.get("first_task"), test_start),
        "execute_s": dur(test_start, times.get("build_end")),
        "build_result": build_result,
        "build_declared": build_declared,
        "tasks": tasks_line,
        "test_task_starts": {k: v.isoformat() for k, v in test_task_starts.items()},
        "configuration_cache": config_cache,
        "build_cache": build_cache,
        "from_cache_tasks": from_cache,
        "junit_report": junit_report,
        "failure_signatures": {k: v for k, v in signatures.items() if v},
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--run", type=int)
    ap.add_argument("--job-substr", default="core-infrastructure-data")
    ap.add_argument("--log")
    ap.add_argument("--artifact-dir")
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()

    if args.log:
        text, job = Path(args.log).read_text(errors="replace"), {}
    elif args.run:
        text, job = fetch_log(args.run, args.job_substr)
    else:
        ap.error("--run or --log required")

    result = parse_log(text, job, args.job_substr)
    result["per_task"] = parse_artifact_dir(args.artifact_dir)

    if args.json:
        print(json.dumps(result, indent=2))
        return
    for k in ["job", "job_wall_s", "setup_s", "configure_s", "compile_s", "execute_s",
              "build_declared", "configuration_cache", "build_cache", "from_cache_tasks"]:
        print(f"{k}: {result[k]}")
    print(f"tasks: {result['tasks']}")
    print(f"junit_report: {result['junit_report']}")
    print(f"failure_signatures: {result['failure_signatures']}")
    for task, e in result["per_task"].items():
        print(f"  {task} ({e['source']}): tests={e['tests']} failures+errors={e['failures'] + e['errors']} "
              f"skipped={e['skipped']} classes={e['classes']} suite_s={e['suite_seconds']}")


if __name__ == "__main__":
    main()