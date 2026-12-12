#!/usr/bin/env python3
"""Stdlib unittest for land_gate_check.py selection + decision logic."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import land_gate_check as lgc


def run(id=1, name="land-gate", slug="github-actions", status="completed",
        conclusion="success", completed="2026-12-10T00:01:00Z", suite=42):
    return {"id": id, "name": name, "app": {"slug": slug},
            "status": status, "conclusion": conclusion,
            "completed_at": completed, "check_suite": {"id": suite}}


class SelectConclusionTest(unittest.TestCase):
    def test_success(self):
        self.assertEqual(lgc.select_conclusion([run()], "land-gate"), "success")

    def test_name_filter(self):
        self.assertEqual(
            lgc.select_conclusion([run(name="assemble-release-gate")],
                                  "assemble-release-gate"), "success")
        self.assertEqual(
            lgc.select_conclusion([run(name="assemble-release-gate")],
                                  "land-gate"), "missing")

    def test_no_match_is_missing(self):
        self.assertEqual(lgc.select_conclusion([], "land-gate"), "missing")
        self.assertEqual(
            lgc.select_conclusion([run(slug="other-app")], "land-gate"),
            "missing")
        self.assertEqual(
            lgc.select_conclusion(
                [run(status="in_progress", conclusion=None, completed=None)],
                "land-gate"), "missing")

    def test_latest_completed_wins(self):
        runs = [
            run(id=1, conclusion="failure", completed="2026-12-10T00:01:00Z"),
            run(id=2, conclusion="success", completed="2026-12-10T00:02:00Z"),
        ]
        self.assertEqual(lgc.select_conclusion(runs, "land-gate"), "success")

    def test_tie_broken_by_id(self):
        runs = [
            run(id=7, conclusion="success", completed="2026-12-10T00:01:00Z"),
            run(id=9, conclusion="failure", completed="2026-12-10T00:01:00Z"),
        ]
        self.assertEqual(lgc.select_conclusion(runs, "land-gate"), "failure")
        self.assertEqual(
            lgc.select_conclusion(list(reversed(runs)), "land-gate"), "failure")

    def test_check_suite_binding(self):
        runs = [
            run(id=1, suite=42, conclusion="success"),
            run(id=2, suite=99, conclusion="failure",
                completed="2026-12-10T00:05:00Z"),
        ]
        self.assertEqual(
            lgc.select_conclusion(runs, "land-gate", check_suite_id=42),
            "success")
        self.assertEqual(
            lgc.select_conclusion(runs, "land-gate", check_suite_id=99),
            "failure")
        self.assertEqual(
            lgc.select_conclusion(runs, "land-gate", check_suite_id=7),
            "missing")

    def test_null_conclusion_is_missing(self):
        self.assertEqual(
            lgc.select_conclusion([run(conclusion=None)], "land-gate"),
            "missing")


class DecideAdvanceTest(unittest.TestCase):
    # ci.yml: unit-test-legs job name is "unit-tests (<leg>)".
    LEG = "unit-tests (core-domain)"
    GOOD_FAILED = {LEG, "unit-tests", "land-gate"}
    GOOD_CONCLUSIONS = {
        LEG: "failure",
        "unit-tests": "failure",
        "land-gate": "failure",
        "assemble-release-gate": "success",
        "static-analysis": "success",
        "detekt": "success",
        "lint": "success",
        "blast-radius": "success",
        "quarantine-tests": "success",
        "screenshot-tests": "success",
        "functions-tests": "success",
        "rust-agent-core": "success",
        "core-agent-assemble": "success",
    }

    def test_both_gates_green_advances(self):
        self.assertEqual(
            lgc.decide_advance("success", "success", "success"), "yes")

    def test_land_green_assemble_red_blocks(self):
        self.assertEqual(
            lgc.decide_advance("success", "failure", "failure", False), "no")

    def test_land_red_assemble_green_blocks(self):
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", False), "no")

    def test_missing_gate_blocks(self):
        self.assertEqual(lgc.decide_advance("missing", "success", "success"), "no")
        self.assertEqual(lgc.decide_advance("success", "missing", "success"), "no")

    def test_quarantine_carveout_advances(self):
        # ENC-645: assemble green + only the leg/aggregators red.
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED)), "yes")

    def test_carveout_advances_with_full_conclusions(self):
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED),
                               conclusions=dict(self.GOOD_CONCLUSIONS)), "yes")

    def test_carveout_requires_assemble_success(self):
        # (i) Quarantined, but the release assemble did not succeed.
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED)), "no")
        self.assertEqual(
            lgc.decide_advance("failure", "missing", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED)), "no")
        # Assemble itself in the failed set blocks too (subset rule),
        # even if the scalar gate somehow reads success.
        self.assertEqual(
            lgc.decide_advance(
                "failure", "success", "failure", True,
                failed_jobs=set(self.GOOD_FAILED) | {"assemble-release-gate"}),
            "no")

    def test_carveout_rejects_detekt_or_static_failure(self):
        # (ii) A simultaneous non-test failure is no longer invisible.
        for job in ("detekt", "static-analysis", "lint"):
            with self.subTest(job=job):
                self.assertEqual(
                    lgc.decide_advance(
                        "failure", "success", "failure", True,
                        failed_jobs=set(self.GOOD_FAILED) | {job}), "no")

    def test_carveout_rejects_other_leg_failures(self):
        # (iii) functions-tests, and likewise rust/screenshot/etc.
        for job in ("functions-tests", "rust-agent-core",
                    "screenshot-tests", "core-agent-assemble",
                    "blast-radius", "quarantine-tests"):
            with self.subTest(job=job):
                self.assertEqual(
                    lgc.decide_advance(
                        "failure", "success", "failure", True,
                        failed_jobs=set(self.GOOD_FAILED) | {job}), "no")

    def test_carveout_rejects_unknown_failed_job(self):
        # (v) Unknown failed job names fail closed.
        for failed in ({self.LEG, "some-new-job"},
                       {"some-new-job"},
                       {self.LEG, "unit-tests (app) ", "land-gate"}):
            with self.subTest(failed=failed):
                self.assertEqual(
                    lgc.decide_advance("failure", "success", "failure", True,
                                       failed_jobs=set(failed)), "no")

    def test_carveout_requires_a_failed_leg(self):
        # Aggregator/land-gate failure alone is not attribution.
        for failed in ({"unit-tests", "land-gate"}, {"land-gate"},
                       {"unit-tests"}):
            with self.subTest(failed=failed):
                self.assertEqual(
                    lgc.decide_advance("failure", "success", "failure", True,
                                       failed_jobs=set(failed)), "no")

    def test_carveout_requires_structured_failed_jobs(self):
        # Log attribution alone (pre-ENC-645 behaviour) never advances.
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True), "no")
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set()), "no")

    def test_non_quarantined_failure_blocks(self):
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", False,
                               failed_jobs=set(self.GOOD_FAILED)), "no")
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "failure", False), "no")

    def test_carveout_needs_failure_conclusion(self):
        for conclusion in ("cancelled", "success"):
            with self.subTest(conclusion=conclusion):
                self.assertEqual(
                    lgc.decide_advance("failure", "success", conclusion, True,
                                       failed_jobs=set(self.GOOD_FAILED)), "no")

    def test_carveout_conclusions_require_static_success(self):
        conclusions = dict(self.GOOD_CONCLUSIONS)
        conclusions["static-analysis"] = "failure"
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED),
                               conclusions=conclusions), "no")
        # Missing static-analysis is not success.
        conclusions = dict(self.GOOD_CONCLUSIONS)
        del conclusions["static-analysis"]
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED),
                               conclusions=conclusions), "no")

    def test_carveout_conclusions_reject_other_leg_failure(self):
        # Even if failed_jobs somehow missed it, conclusions veto.
        conclusions = dict(self.GOOD_CONCLUSIONS)
        conclusions["functions-tests"] = "failure"
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED),
                               conclusions=conclusions), "no")

    def test_carveout_conclusions_allow_skipped_other_legs(self):
        conclusions = dict(self.GOOD_CONCLUSIONS)
        conclusions["functions-tests"] = "skipped"
        conclusions["rust-agent-core"] = "skipped"
        self.assertEqual(
            lgc.decide_advance("failure", "success", "failure", True,
                               failed_jobs=set(self.GOOD_FAILED),
                               conclusions=conclusions), "yes")

    def test_carveout_not_consulted_when_gates_green(self):
        self.assertEqual(
            lgc.decide_advance("success", "success", "failure", False), "yes")


class FailedJobsForSuiteTest(unittest.TestCase):
    def test_collects_not_green_latest_per_name(self):
        runs = [
            run(id=1, name="unit-tests (app)", conclusion="failure"),
            run(id=2, name="unit-tests", conclusion="failure"),
            run(id=3, name="land-gate", conclusion="failure"),
            run(id=4, name="detekt", conclusion="success"),
            run(id=5, name="lint", conclusion="skipped"),
            run(id=6, name="functions-tests", conclusion="timed_out"),
        ]
        self.assertEqual(
            lgc.failed_jobs_for_suite(runs, 42),
            {"unit-tests (app)", "unit-tests", "land-gate",
             "functions-tests"})
        self.assertEqual(lgc.latest_conclusions(runs, 42)["lint"], "skipped")

    def test_latest_attempt_wins(self):
        runs = [
            run(id=1, name="detekt", conclusion="failure",
                completed="2026-12-10T00:01:00Z"),
            run(id=2, name="detekt", conclusion="success",
                completed="2026-12-10T00:02:00Z"),
        ]
        self.assertEqual(lgc.failed_jobs_for_suite(runs, 42), set())

    def test_suite_app_and_status_filters(self):
        runs = [
            run(id=1, name="detekt", conclusion="failure", suite=99),
            run(id=2, name="lint", conclusion="failure", slug="other-app"),
            run(id=3, name="blast-radius", status="in_progress",
                conclusion=None, completed=None),
        ]
        self.assertEqual(lgc.failed_jobs_for_suite(runs, 42), set())
        self.assertEqual(lgc.failed_jobs_for_suite(runs), {"detekt"})

    def test_structured_carveout_end_to_end(self):
        # The main() wiring: structured data + attribution -> yes,
        # and the same run plus a detekt failure -> no.
        runs = [
            run(id=1, name="unit-tests (app)", conclusion="failure"),
            run(id=2, name="unit-tests", conclusion="failure"),
            run(id=3, name="land-gate", conclusion="failure"),
            run(id=4, name="assemble-release-gate", conclusion="success"),
            run(id=5, name="static-analysis", conclusion="success"),
            run(id=6, name="detekt", conclusion="success"),
        ]
        self.assertEqual(
            lgc.decide_advance(
                "failure", "success", "failure", True,
                failed_jobs=lgc.failed_jobs_for_suite(runs, 42),
                conclusions=lgc.latest_conclusions(runs, 42)), "yes")
        runs.append(run(id=7, name="detekt", conclusion="failure",
                        completed="2026-12-10T00:03:00Z"))
        runs.append(run(id=8, name="static-analysis", conclusion="failure",
                        completed="2026-12-10T00:04:00Z"))
        self.assertEqual(
            lgc.decide_advance(
                "failure", "success", "failure", True,
                failed_jobs=lgc.failed_jobs_for_suite(runs, 42),
                conclusions=lgc.latest_conclusions(runs, 42)), "no")


class ParsePaginatedTest(unittest.TestCase):
    def test_single_doc(self):
        doc = '{"check_runs": [{"name": "land-gate"}]}'
        self.assertEqual(len(lgc.parse_paginated(doc)), 1)

    def test_concatenated_pages(self):
        page1 = '{"check_runs": [{"name": "a"}]}'
        page2 = '{"check_runs": [{"name": "b"}, {"name": "c"}]}'
        runs = lgc.parse_paginated(page1 + "\n" + page2)
        self.assertEqual([r["name"] for r in runs], ["a", "b", "c"])

    def test_empty_text(self):
        self.assertEqual(lgc.parse_paginated(""), [])


if __name__ == "__main__":
    unittest.main()
