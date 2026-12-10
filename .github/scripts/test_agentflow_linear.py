#!/usr/bin/env python3
"""Stdlib unittest for agentflow_linear.py pure helpers."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_linear as al


class ParseKeysTest(unittest.TestCase):
    def test_extracts_ordered_unique(self):
        subjects = [
            "fix(data): thing (ENC-496)",
            "docs: no ticket here",
            "feat(x): other (ENC-502) and again ENC-496",
        ]
        self.assertEqual(al.parse_ticket_keys(subjects), ["ENC-496", "ENC-502"])

    def test_empty(self):
        self.assertEqual(al.parse_ticket_keys([]), [])


if __name__ == "__main__":
    unittest.main()