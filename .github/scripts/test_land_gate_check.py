#!/usr/bin/env python3
"""Stdlib unittest for land_gate_check.py selection logic."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import land_gate_check as lgc


def run(name="land-gate", slug="github-actions", status="completed",
        conclusion="success", completed="2026-12-10T00:01:00Z"):
    return {"name": name, "app": {"slug": slug}, "status": status,
            "conclusion": conclusion, "completed_at": completed}


class SelectConclusionTest(unittest.TestCase):
    def test_success(self):
        self.assertEqual(lgc.select_conclusion([run()]), "success")

    def test_failure(self):
        self.assertEqual(
            lgc.select_conclusion([run(conclusion="failure")]), "failure")

    def test_no_land_gate_is_missing(self):
        self.assertEqual(
            lgc.select_conclusion([run(name="detekt")]), "missing")

    def test_empty_is_missing(self):
        self.assertEqual(lgc.select_conclusion([]), "missing")

    def test_other_app_ignored(self):
        self.assertEqual(
            lgc.select_conclusion([run(slug="some-other-app")]), "missing")

    def test_in_progress_ignored(self):
        self.assertEqual(
            lgc.select_conclusion(
                [run(status="in_progress", conclusion=None,
                     completed=None)]),
            "missing")

    def test_latest_completed_wins(self):
        runs = [
            run(conclusion="failure", completed="2026-12-10T00:01:00Z"),
            run(conclusion="success", completed="2026-12-10T00:02:00Z"),
        ]
        self.assertEqual(lgc.select_conclusion(runs), "success")

    def test_newer_in_progress_does_not_shadow_completed(self):
        runs = [
            run(conclusion="success", completed="2026-12-10T00:01:00Z"),
            run(status="queued", conclusion=None, completed=None),
        ]
        self.assertEqual(lgc.select_conclusion(runs), "success")

    def test_null_conclusion_is_missing(self):
        self.assertEqual(
            lgc.select_conclusion([run(conclusion=None)]), "missing")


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
