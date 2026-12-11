#!/usr/bin/env python3
"""Stdlib unittest for quarantine_gate.py attribution logic."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import quarantine_gate as qg

ENTRIES = [
    {"test": "com/example/GatedTest.class", "module": ":core:infrastructure:data",
     "scope": "land_gate", "ticket": "ENC-999"},
    {"test": "com/example/OtherTest.class", "module": ":core:infrastructure:data",
     "scope": "land_gate", "ticket": "ENC-998"},
]

GRADLE_LOG = "com.example.GatedTest > does thing FAILED\n"
JUNIT_LOG = "core/infrastructure/data/src/test/kotlin/com/example/GatedTest.kt:42 | org.opentest4j.AssertionFailedError: x\n"
MIXED_LOG = GRADLE_LOG + "com.example.RealTest > breaks FAILED\n"


class VerdictTest(unittest.TestCase):
    def test_gradle_line_attributed(self):
        v = qg.verdict(GRADLE_LOG, ENTRIES)
        self.assertTrue(v["all_quarantined"])

    def test_junit_path_line_attributed(self):
        v = qg.verdict(JUNIT_LOG, ENTRIES)
        self.assertIn("com.example.GatedTest", v["failed_classes"])
        self.assertTrue(v["all_quarantined"])

    def test_mixed_not_all_quarantined(self):
        v = qg.verdict(MIXED_LOG, ENTRIES)
        self.assertFalse(v["all_quarantined"])
        self.assertEqual(v["unattributed_classes"], ["com.example.RealTest"])

    def test_no_failures_not_all_quarantined(self):
        v = qg.verdict("BUILD SUCCESSFUL\n", ENTRIES)
        self.assertFalse(v["all_quarantined"])
        self.assertEqual(v["failed_classes"], [])

    def test_non_test_failure_lines_yield_no_classes(self):
        # ENC-645: a detekt-style failure names no *Test class, so
        # this layer alone sees no failures and never attributes.
        v = qg.verdict("> Task :app:detekt FAILED\nBUILD FAILED\n", ENTRIES)
        self.assertEqual(v["failed_classes"], [])
        self.assertFalse(v["all_quarantined"])

    def test_mixed_non_test_line_invisible_to_this_layer(self):
        # Documented limitation (ENC-645): log attribution only
        # extracts *Test classes, so a simultaneous non-test
        # failure is invisible here. land_gate_check.py now
        # guards the carve-out with structured check-run data
        # (failed_jobs_for_suite); this layer stays a necessary,
        # not sufficient, condition.
        v = qg.verdict(GRADLE_LOG + "> Task :app:detekt FAILED\n", ENTRIES)
        self.assertEqual(v["failed_classes"], ["com.example.GatedTest"])
        self.assertTrue(v["all_quarantined"])


if __name__ == "__main__":
    unittest.main()