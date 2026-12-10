#!/usr/bin/env python3
"""Run quarantined tests as a non-blocking CI sidecar (ENC-528).

Land-gate unit legs exclude every entry in
.github/agentflow-quarantine.json on all events. This script runs
the quarantined classes separately (one Gradle invocation per
module) and attributes any failures to their quarantine entries
and fix tickets, so known-unrunnable tests stay visible post-merge
without blocking landing or reddening main (AGENTFLOW.md §7).

Always exits 0: the sidecar is reporting-only. A broken quarantine
file still fails loudly via load_quarantine.
"""

import argparse
import os
import re
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_quarantine as aq

FAILED_RE = re.compile(r"^([A-Za-z0-9_$]+) > .+ FAILED$", re.M)
GRADLE_PROPS = [
    "-Ptest.maxParallelForks=1",
    "-Ptest.maxHeapSize=3g",
    "-Ptest.maxConcurrentTestTasks=4",
]


def fqcn_of(entry):
    return entry["test"][: -len(".class")].replace("/", ".")


def simple_name(fqcn):
    return fqcn.rsplit(".", 1)[-1]


def group_by_module(entries):
    by_module = {}
    for entry in entries:
        by_module.setdefault(entry["module"], []).append(entry)
    return {m: by_module[m] for m in sorted(by_module)}


def parse_failed_simple_names(output):
    return set(FAILED_RE.findall(output))


def attribute(entries, failed_simple, run_ok):
    """[(fqcn, ticket, status)] with status PASS, FAIL, or UNKNOWN."""
    results = []
    for entry in entries:
        fqcn = fqcn_of(entry)
        if run_ok:
            status = "PASS"
        elif simple_name(fqcn) in failed_simple:
            status = "FAIL"
        else:
            status = "UNKNOWN"
        results.append((fqcn, entry["ticket"], status))
    return results


def module_command(module, entries, init_script=""):
    cmd = ["./gradlew", f"{module}:testDebugUnitTest"]
    cmd += GRADLE_PROPS
    if init_script:
        cmd += ["-I", init_script]
    cmd += [f"--tests={fqcn_of(e)}" for e in entries]
    return cmd


def run_sidecar(entries, init_script=""):
    results = []
    for module, mod_entries in group_by_module(entries).items():
        cmd = module_command(module, mod_entries, init_script)
        print(f"quarantine sidecar: {' '.join(cmd)}", flush=True)
        proc = subprocess.run(
            cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True
        )
        print(proc.stdout, end="")
        failed = parse_failed_simple_names(proc.stdout)
        results += attribute(mod_entries, failed, proc.returncode == 0)
    return results


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--quarantine", required=True)
    parser.add_argument("--init-script", default="")
    args = parser.parse_args(argv)

    with open(args.quarantine, encoding="utf-8") as fh:
        entries = aq.load_quarantine(fh.read())
    if not entries:
        print("quarantine sidecar: no entries, nothing to run")
        return 0

    results = run_sidecar(entries, args.init_script)
    counts = {"PASS": 0, "FAIL": 0, "UNKNOWN": 0}
    for fqcn, ticket, status in results:
        counts[status] += 1
        if status == "FAIL":
            print(f"::warning::quarantined failure attributed: {fqcn} ({ticket})")
            print(f"quarantined {fqcn}: FAILED, attributed to {ticket} (non-blocking)")
        elif status == "PASS":
            print(f"quarantined {fqcn}: PASSED — consider unlisting ({ticket})")
        else:
            print(f"quarantined {fqcn}: UNKNOWN (run failed without a parsed failure; see log)")
    print(
        "quarantine sidecar summary: "
        f"{counts['PASS']} passed, {counts['FAIL']} failed (attributed), "
        f"{counts['UNKNOWN']} unknown — non-blocking (ENC-528)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
