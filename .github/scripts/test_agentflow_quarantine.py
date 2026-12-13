#!/usr/bin/env python3
"""Stdlib unittest for agentflow_quarantine.py. Run:
    python3 .github/scripts/test_agentflow_quarantine.py
(Wired into CI by the quarantine-tests job in ci.yml.)
"""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_quarantine as aq

SAMPLE = json.dumps({
    "version": 1,
    "quarantined": [
        {"test": "com/example/GatedTest.class", "module": ":core:infrastructure:data",
         "scope": "land_gate", "ticket": "ENC-999", "reason": "flaky"},
        {"test": "com/example/DeadTest.class", "module": ":core:infrastructure:agent",
         "scope": "land_gate", "ticket": "ENC-216", "reason": "arch"},
    ],
})


class ParseTest(unittest.TestCase):
    def test_parses_entries(self):
        entries = aq.load_quarantine(SAMPLE)
        self.assertEqual(len(entries), 2)
        self.assertEqual(entries[0]["ticket"], "ENC-999")

    def test_missing_ticket_rejected(self):
        bad = SAMPLE.replace('"ENC-999"', '""')
        with self.assertRaises(ValueError):
            aq.load_quarantine(bad)

    def test_bad_scope_rejected(self):
        bad = SAMPLE.replace("land_gate", "sometimes", 1)
        with self.assertRaises(ValueError):
            aq.load_quarantine(bad)

    def test_injection_chars_rejected(self):
        for evil in ('com/example/Evil".class', "com/example/Evil'.class",
                     "com/example/$x.class"):
            doc = json.loads(SAMPLE)
            doc["quarantined"][0]["test"] = evil if "$" not in evil else evil
            # $ is allowed by the pattern charset but rendered single-quoted;
            # quotes/backslashes must be rejected outright.
            if '"' in evil or "'" in evil:
                with self.assertRaises(ValueError):
                    aq.load_quarantine(json.dumps(doc))

    def test_bad_module_rejected(self):
        doc = json.loads(SAMPLE)
        doc["quarantined"][0]["module"] = "core:data\"); evil("
        with self.assertRaises(ValueError):
            aq.load_quarantine(json.dumps(doc))


class RenderTest(unittest.TestCase):
    def setUp(self):
        self.entries = aq.load_quarantine(SAMPLE)

    def test_pull_request_excludes_all(self):
        script = aq.render_excludes(self.entries, "pull_request")
        self.assertIn("GatedTest.class", script)
        self.assertIn("DeadTest.class", script)

    def test_push_excludes_all(self):
        # ENC-528: land-gate legs exclude quarantined tests on push
        # too; the quarantine-tests sidecar runs them non-blocking.
        script = aq.render_excludes(self.entries, "push")
        self.assertIn("GatedTest.class", script)
        self.assertIn("DeadTest.class", script)

    def test_no_fork_every_in_generator_output(self):
        script = aq.render_excludes(self.entries, "pull_request")
        self.assertNotIn("forkEvery", script)

    def test_single_quoted_strings(self):
        script = aq.render_excludes(self.entries, "pull_request")
        self.assertIn("':core:infrastructure:data'", script)


class CheckAgainstRepoTest(unittest.TestCase):
    def test_real_target_passes_and_typo_fails(self):
        with tempfile.TemporaryDirectory() as root:
            os.makedirs(os.path.join(root, "core", "infrastructure", "agent", "src", "test", "kotlin", "com", "example"))
            with open(os.path.join(root, "settings.gradle.kts"), "w") as fh:
                fh.write('include(":core:infrastructure:agent")\n')
            with open(os.path.join(root, "core", "infrastructure", "agent", "src", "test", "kotlin", "com", "example", "DeadTest.kt"), "w") as fh:
                fh.write("package com.example\nclass DeadTest {}\n")
            good = [{"test": "com/example/DeadTest.class", "module": ":core:infrastructure:agent",
                     "scope": "land_gate", "ticket": "ENC-216"}]
            aq.check_against_repo(good, root)
            bad = [dict(good[0], test="com/example/GhostTest.class")]
            with self.assertRaises(ValueError):
                aq.check_against_repo(bad, root)


class SidecarTest(unittest.TestCase):
    def test_fqcn_conversion(self):
        import run_quarantined as rq
        entry = {"test": "com/example/DeadTest.class", "module": ":core:infrastructure:agent",
                 "scope": "land_gate", "ticket": "ENC-216"}
        self.assertEqual(rq.fqcn_of(entry), "com.example.DeadTest")

    def test_parse_failed_names(self):
        import run_quarantined as rq
        output = ("RustThingTest > initializationError FAILED\n"
                  "OtherTest > does work FAILED\n"
                  "FineTest > ok PASSED\n")
        self.assertEqual(rq.parse_failed_simple_names(output),
                         {"RustThingTest", "OtherTest"})

    def test_attribute(self):
        import run_quarantined as rq
        entries = aq.load_quarantine(SAMPLE)
        by_fqcn = {f: (t, s) for f, t, s in rq.attribute(entries, {"DeadTest"}, False)}
        self.assertEqual(by_fqcn["com.example.DeadTest"], ("ENC-216", "FAIL"))
        self.assertEqual(by_fqcn["com.example.GatedTest"], ("ENC-999", "UNKNOWN"))
        ok = {s for _, _, s in rq.attribute(entries, set(), True)}
        self.assertEqual(ok, {"PASS"})


if __name__ == "__main__":
    unittest.main()