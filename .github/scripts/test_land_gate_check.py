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
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "failure", True), "yes")

    def test_non_quarantined_failure_blocks(self):
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "failure", False), "no")

    def test_carveout_needs_failure_conclusion(self):
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "cancelled", True), "no")
        self.assertEqual(
            lgc.decide_advance("failure", "failure", "success", True), "no")

    def test_carveout_not_consulted_when_gates_green(self):
        self.assertEqual(
            lgc.decide_advance("success", "success", "failure", False), "yes")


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
