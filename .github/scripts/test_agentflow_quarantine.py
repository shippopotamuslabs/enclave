#!/usr/bin/env python3
"""Stdlib unittest for agentflow_quarantine.py. Run:
    python3 .github/scripts/test_agentflow_quarantine.py
"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_quarantine as aq

SAMPLE = """
version: 1
quarantined:
  - test: "com/example/GatedTest.class"
    module: ":core:data"
    scope: land_gate
    ticket: "ENC-999"
    reason: "flaky under PR load"
  - test: "com/example/DeadTest.class"
    module: ":core:agent"
    scope: all
    ticket: "ENC-216"
    reason: "cannot load on this arch"
"""


class ParseTest(unittest.TestCase):
    def test_parses_entries(self):
        entries = aq.parse_quarantine(SAMPLE)
        self.assertEqual(len(entries), 2)
        self.assertEqual(entries[0]["ticket"], "ENC-999")

    def test_missing_ticket_rejected(self):
        bad = SAMPLE.replace('ticket: "ENC-999"', 'note: "x"')
        with self.assertRaises(ValueError):
            aq.parse_quarantine(bad)

    def test_bad_scope_rejected(self):
        bad = SAMPLE.replace("scope: land_gate", "scope: sometimes")
        with self.assertRaises(ValueError):
            aq.parse_quarantine(bad)


class RenderTest(unittest.TestCase):
    def setUp(self):
        self.entries = aq.parse_quarantine(SAMPLE)

    def test_pull_request_excludes_both_scopes(self):
        script = aq.render_init_script(self.entries, "pull_request")
        self.assertIn("GatedTest.class", script)
        self.assertIn("DeadTest.class", script)

    def test_push_excludes_only_all_scope(self):
        script = aq.render_init_script(self.entries, "push")
        self.assertNotIn("GatedTest.class", script)
        self.assertIn("DeadTest.class", script)

    def test_fork_every_preserved(self):
        script = aq.render_init_script(self.entries, "push")
        self.assertIn('project.path == ":core:data"', script)
        self.assertIn("testTask.forkEvery = 1", script)


if __name__ == "__main__":
    unittest.main()