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
Cache state is read from actions/cache lines; per-task test counts and
per-class durations are read from JUnit XMLs under --artifact-dir when given
(expect .../test-results/<task>/TEST-*.xml anywhere below it).
"""
import argparse, json, re, subprocess, sys
import xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path

TS = re.compile(r"^(\d{4}-\d{2}-\d{2}T[\d:.]+Z)\s?(.*)$")
ANSI = re.compile(r"\x1b\[[0-9;]*m")

def parse_ts(s):
    return datetime.fromisoformat(s.replace("Z", "+00:00"))

def fetch_log(run_id, job_substr):
    jobs = json.loads(subprocess.check_output(
        ["gh", "run", "view", str(run_id), "--json", "jobs"], text=True))["jobs"]
    match = [j for j in jobs if job_substr in j["name"]]
    if not match:
        sys.exit(f"no job matching {job_substr!r} in run {run_id}: {[j['name'] for j in jobs]}")
    job = match[0]
    log = subprocess.check_output(
        ["gh", "api", f"repos/{{owner}}/{{repo}}/actions/jobs/{job['databaseId']}/logs",
         "--hostname", "github.com"], text=True, stderr=subprocess.DEVNULL) \
        if False else subprocess.check_output(
        ["gh", "api", f"repos/shippopotamuslabs/enclave/actions/jobs/{job['databaseId']}/logs"], text=True)
    return log, job

def dur(a, b):
    return round((b - a).total_seconds(), 1) if a and b else None

def parse_html_artifact(adir):
    out = {}
    if not adir:
        return out
    for idx in sorted(Path(adir).rglob("reports/tests/*/index.html")):
        text = idx.read_text(errors="replace")
        counters = re.findall(r'class="counter">(.*?)</div>', text)
        if len(counters) < 4:
            continue
        def secs(v):
            m = re.match(r"(?:(\d+)m)?([\d.]+)s", v.strip())
            return round(int(m.group(1) or 0) * 60 + float(m.group(2)), 1) if m else None
        out[idx.parent.name] = {"tests": int(counters[0]), "failures": int(counters[1]),
                                "skipped": int(counters[2]), "suite_seconds": secs(counters[3])}
    return out

def parse_artifact(adir):
    out = {}
    if not adir:
        return out
    for xml_path in sorted(Path(adir).rglob("TEST-*.xml")):
        task = xml_path.parent.name
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        entry = out.setdefault(task, {"tests": 0, "failures": 0, "errors": 0, "skipped": 0,
                                      "classes": 0, "suite_seconds": 0.0, "per_class": []})
        entry["tests"] += int(root.get("tests", 0))
        entry["failures"] += int(root.get("failures", 0))
        entry["errors"] += int(root.get("errors", 0))
        entry["skipped"] += int(root.get("skipped", 0))
        entry["classes"] += 1
        t = float(root.get("time", 0) or 0)
        entry["suite_seconds"] += t
        entry["per_class"].append({"class": root.get("name"), "tests": int(root.get("tests", 0)),
                                   "time": t, "failures": int(root.get("failures", 0)) + int(root.get("errors", 0))})
    for e in out.values():
        e["suite_seconds"] = round(e["suite_seconds"], 1)
        e["per_class"].sort(key=lambda c: -c["time"])
    return out

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--run", type=int)
    ap.add_argument("--job-substr", default="core-infrastructure-data")
    ap.add_argument("--log")
    ap.add_argument("--artifact-dir")
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()

    job = {}
    if args.log:
        text = Path(args.log).read_text(errors="replace")
    elif args.run:
        text, job = fetch_log(args.run, args.job_substr)
    else:
        ap.error("--run or --log required")

    marks = {}
    first = last = None
    from_cache = 0
    junit_report = None
    build_cache = "unknown"
    primary_key = restored_key = None
    config_cache = "unknown"
    signatures = {k: 0 for k in ["UnsatisfiedLinkError", "SQLiteConnectionNatives",
                                 "OutOfMemoryError", "Metaspace", "exit 137",
                                 "prematurely", "SIGKILL", "worker process"]}
    test_task_starts = {}
    for raw in text.splitlines():
        line = ANSI.sub("", raw)
        m = TS.match(line)
        if not m:
            continue
        ts, body = parse_ts(m.group(1)), m.group(2)
        first = first or ts
        last = ts
        def mark(name):
            marks.setdefault(name, ts)
        if "Unit test tasks:" in body:
            mark("gradle_invoked")
            marks["tasks_line"] = body.split("Unit test tasks:", 1)[1].strip()
        if "Starting a Gradle Daemon" in body: mark("daemon_start")
        if "Calculating task graph as no cached configuration" in body:
            mark("config_start"); config_cache = "miss"
        if "Reusing configuration cache" in body or "Configuration cache entry reused" in body:
            mark("config_start"); config_cache = "hit"
        if "Configuration cache entry stored" in body: marks["config_stored"] = ts
        if body.startswith("> Task "):
            mark("first_task")
            if "FROM-CACHE" in body: from_cache += 1
            tm = re.match(r"> Task :(\S+?)\s*$", body)
            if tm and re.search(r":test(Fast|Slow|SlowJUnit4)?(DebugUnitTest)?$", ":" + tm.group(1)) is None and "test" in tm.group(1):
                pass
            tm2 = re.match(r"> Task :(core:infrastructure:data:(\S+))\s*$", body)
            if tm2 and tm2.group(2).startswith(("testFast", "testSlow", "testDebug")):
                test_task_starts.setdefault(tm2.group(2), ts)
        bm = re.search(r"BUILD (SUCCESSFUL|FAILED) in ([\dhm s]+)", body)
        if bm:
            mark("build_end"); marks["build_result"] = bm.group(1); marks["build_declared"] = bm.group(2).strip()
        jm = re.search(r"(\d+) tests run, (\d+) passed, (\d+) skipped, (\d+) failed", body)
        if jm: junit_report = {"run": int(jm.group(1)), "passed": int(jm.group(2)), "skipped": int(jm.group(3)), "failed": int(jm.group(4))}
        if "key: " in body and "gradle-buildcache" in body and primary_key is None:
            primary_key = body.split("key: ", 1)[1].strip()
        if "Cache restored from key:" in body and restored_key is None and "buildcache" in body:
            restored_key = body.split("Cache restored from key:", 1)[1].strip()
        if "Cache not found for key" in body and "buildcache" in body: build_cache = "miss"
        for sig in signatures:
            if sig.lower() in body.lower(): signatures[sig] += 1

    if primary_key and restored_key:
        build_cache = "exact-hit" if restored_key == primary_key else "prefix-hit (older snapshot)"
    elif restored_key:
        build_cache = "prefix-hit"

    test_start = min(test_task_starts.values()) if test_task_starts else None
    result = {
        "job": job.get("name", args.job_substr),
        "job_url": job.get("url"),
        "job_started": job.get("startedAt"),
        "job_completed": job.get("completedAt"),
        "job_wall_s": dur(first, last),
        "setup_s": dur(first, marks.get("gradle_invoked")),
        "daemon_to_config_s": dur(marks.get("daemon_start"), marks.get("config_start")),
        "configure_s": dur(marks.get("config_start") or marks.get("daemon_start"), marks.get("first_task")),
        "compile_s": dur(marks.get("first_task"), test_start),
        "execute_s": dur(test_start, marks.get("build_end")),
        "build_result": marks.get("build_result"),
        "build_declared": marks.get("build_declared"),
        "tasks": marks.get("tasks_line"),
        "test_task_starts": {k: v.isoformat() for k, v in test_task_starts.items()},
        "configuration_cache": config_cache,
        "build_cache": build_cache,
        "from_cache_tasks": from_cache,
        "junit_report": junit_report,
        "failure_signatures": {k: v for k, v in signatures.items() if v},
        "per_task_xml": parse_artifact(args.artifact_dir),
        "per_task_html": parse_html_artifact(args.artifact_dir),
    }
    if args.json:
        print(json.dumps(result, indent=2))
    else:
        for k in ["job", "job_wall_s", "setup_s", "configure_s", "compile_s", "execute_s",
                  "build_declared", "configuration_cache", "build_cache", "from_cache_tasks"]:
            print(f"{k}: {result[k]}")
        print(f"tasks: {result['tasks']}")
        print(f"junit_report: {result['junit_report']}")
        print(f"failure_signatures: {result['failure_signatures']}")
        for task, e in result["per_task_xml"].items():
            print(f"  {task}: tests={e['tests']} failures+errors={e['failures']+e['errors']} "
                  f"skipped={e['skipped']} classes={e['classes']} suite_s={e['suite_seconds']}")
        for task, e in result["per_task_html"].items():
            print(f"  {task} (html): tests={e['tests']} failures={e['failures']} "
                  f"skipped={e['skipped']} suite_s={e['suite_seconds']}")

if __name__ == "__main__":
    main()
