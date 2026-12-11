#!/usr/bin/env python3
"""advance-verified gate decision (ENC-555, AGENTFLOW.md \u00a75).

Owns the full decision so verified.yml is a thin caller:

  advance=yes iff the triggering CI push run's check-runs show
  BOTH `land-gate` and `assemble-release-gate` concluded success
  for the sha (bound to the triggering run via its check suite),
  OR the \u00a77 quarantine carve-out applies. The carve-out is
  fail-closed and needs ALL of (ENC-645):

    * the CI run concluded failure and log attribution
      (collect_failed_logs.py + quarantine_gate.py) attributes
      every failed test class to a quarantine entry;
    * `assemble-release-gate` concluded success;
    * structured check-run data for the same check suite shows
      the ONLY failures are unit-test matrix legs
      (`unit-tests (<leg>)` jobs in ci.yml) plus their expected
      accompaniments, the `unit-tests` aggregator and
      `land-gate`; at least one matrix leg must have failed;
    * `static-analysis` (detekt+lint on push) concluded success,
      and every other job in the suite concluded success,
      skipped, or missing -- never failure. Log attribution
      alone cannot see this: parse_failed_classes only extracts
      *Test class names, so a simultaneous detekt/functions/
      rust/assemble failure would otherwise be invisible and
      `verified` would advance over a broken build.

  Allowing `land-gate` in the failed set is safe only under the
  checks above: land-gate is an aggregator over static-analysis,
  unit-tests, screenshot-tests, functions-tests, rust-agent-core
  and core-agent-assemble, so its red is expected when a unit leg
  is red, but no input other than the unit-test legs is trusted
  on land-gate's say-so -- each is verified from its own
  check-run conclusion (and would appear in the failed set).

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
STATIC_ANALYSIS = "static-analysis"
UNIT_TESTS = "unit-tests"
# ci.yml job `name:` values produce check-run names verbatim: the
# unit-test-legs matrix job is `unit-tests (${{ matrix.leg }})`
# (lowercase; "Unit tests (${{ matrix.leg }})" is only a step name
# inside that job and never a check run). Both casings are
# accepted, as no non-unit-test job uses either pattern.
UNIT_TEST_LEG_PREFIXES = ("unit-tests (", "Unit tests (")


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


def _latest_completed_by_name(check_runs, check_suite_id=None):
    """Latest completed check run per name (select_conclusion filters).

    Same filters as select_conclusion: app slug github-actions,
    status completed, and (when given) the triggering run's check
    suite. Latest by (completed_at, id) wins per name.
    """
    def matches(c):
        if (c.get("app") or {}).get("slug") != APP_SLUG:
            return False
        if c.get("status") != "completed":
            return False
        if check_suite_id is not None:
            if (c.get("check_suite") or {}).get("id") != check_suite_id:
                return False
        return True

    latest = {}
    for c in check_runs:
        if not matches(c):
            continue
        name = c.get("name")
        if not name:
            continue
        key = (c.get("completed_at") or "", c.get("id") or 0)
        current = latest.get(name)
        if current is None or key >= current[0]:
            latest[name] = (key, c)
    return {name: run for name, (_key, run) in latest.items()}


def latest_conclusions(check_runs, check_suite_id=None):
    """Map check name -> latest completed conclusion ("missing" if null)."""
    return {
        name: (run.get("conclusion") or "missing")
        for name, run in _latest_completed_by_name(
            check_runs, check_suite_id).items()
    }


def failed_jobs_for_suite(check_runs, check_suite_id=None):
    """Names whose latest completed conclusion is not success/skipped.

    Structured primary signal for the \u00a77 carve-out (ENC-645): derived
    from check-run data for the triggering suite, never from log
    scraping, so a simultaneous non-test failure (detekt, functions,
    rust, assemble, ...) is visible even though quarantine_gate's
    log attribution only extracts *Test class names.
    """
    return {
        name
        for name, conclusion in latest_conclusions(
            check_runs, check_suite_id).items()
        if conclusion not in ("success", "skipped")
    }


def _is_unit_test_leg(name):
    """ci.yml matrix-leg check names: `unit-tests (<leg>)` (see prefixes)."""
    if not isinstance(name, str):
        return False
    for prefix in UNIT_TEST_LEG_PREFIXES:
        if name.startswith(prefix) and name.endswith(")") \
                and name[len(prefix):-1].strip():
            return True
    return False


def _is_allowed_carveout_failure(name):
    """Expected accompaniments of a quarantined unit-test leg failure.

    The leg itself, the `unit-tests` aggregator (needs the legs),
    and `land-gate` (needs unit-tests among others). Land-gate is
    never trusted on its own: decide_advance separately requires
    assemble success, static-analysis success, every other suite
    job green/skipped/missing, a failed matrix leg, and log
    attribution -- see the module docstring.
    """
    return _is_unit_test_leg(name) or name in (UNIT_TESTS, LAND_GATE)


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
                   all_quarantined=None, failed_jobs=None, conclusions=None):
    """Pure precedence: both CI gates green, else \u00a77 carve-out.

    Carve-out (all required, fail closed -- ENC-645):
      * assemble_gate == "success";
      * ci_conclusion == "failure" and all_quarantined is True
        (log attribution remains a necessary condition);
      * failed_jobs (structured check-run failures for the same
        suite, see failed_jobs_for_suite) is a non-empty set whose
        every entry is an allowed carve-out failure (unit-test
        matrix leg, `unit-tests`, or `land-gate`), and at least
        one entry is a matrix leg -- so an aggregator-only or
        land-gate-only failure never advances, and any unknown
        or non-unit-test failure (detekt, static-analysis,
        functions-tests, rust-agent-core, screenshot-tests,
        assemble-release-gate, ...) blocks;
      * when conclusions (check name -> latest conclusion for
        the suite) is supplied: `static-analysis` must be
        "success" (it aggregates detekt+lint on push), and every
        job outside the allowed set must be success, skipped, or
        missing -- never failure or any other non-green state.
        Callers that omit conclusions get no such check, so
        main() always supplies it; failed_jobs alone still
        implements the subset rule above.
    """
    if land_gate == "success" and assemble_gate == "success":
        return "yes"
    if ci_conclusion != "failure" or all_quarantined is not True:
        return "no"
    if assemble_gate != "success":
        return "no"
    if failed_jobs is None:
        return "no"
    if isinstance(failed_jobs, str):
        failed = {failed_jobs}
    else:
        try:
            failed = set(failed_jobs)
        except TypeError:
            return "no"
    if not failed or any(not isinstance(n, str) for n in failed):
        return "no"
    if not any(_is_unit_test_leg(n) for n in failed):
        return "no"
    if any(not _is_allowed_carveout_failure(n) for n in failed):
        return "no"
    if conclusions is not None:
        if not isinstance(conclusions, dict):
            return "no"
        if conclusions.get(STATIC_ANALYSIS) != "success":
            return "no"
        if ASSEMBLE_GATE in conclusions \
                and conclusions[ASSEMBLE_GATE] != "success":
            return "no"
        for name, conclusion in conclusions.items():
            if _is_allowed_carveout_failure(name):
                continue
            if conclusion not in ("success", "skipped", "missing"):
                return "no"
    return "yes"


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
    # Structured carve-out evidence from the same suite (ENC-645):
    # latest conclusion per check name + the not-green subset.
    # Log attribution (all_quarantined) stays necessary but is
    # no longer sufficient on its own.
    conclusions = latest_conclusions(runs, args.check_suite_id)
    failed = failed_jobs_for_suite(runs, args.check_suite_id)
    all_quarantined = None
    if not (land == "success" and assemble == "success") \
            and args.ci_conclusion == "failure":
        script_dir = os.path.dirname(os.path.abspath(__file__))
        all_quarantined = quarantine_all(args.ci_run_id, script_dir)
    print(f"land-gate={land} assemble-release-gate={assemble} "
          f"ci={args.ci_conclusion} all_quarantined={all_quarantined} "
          f"failed_jobs={sorted(failed)}",
          file=sys.stderr)
    print(decide_advance(land, assemble, args.ci_conclusion, all_quarantined,
                         failed_jobs=failed, conclusions=conclusions))
    return 0


if __name__ == "__main__":
    sys.exit(main())
