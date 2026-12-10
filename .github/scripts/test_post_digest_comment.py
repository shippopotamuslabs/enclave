#!/usr/bin/env python3
"""Stdlib unittest for post_digest_comment.py (injected transport)."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import post_digest_comment as pdc


class SelectMarkerTest(unittest.TestCase):
    def test_first_match(self):
        comments = [{"id": 1, "body": "hello"},
                    {"id": 2, "body": "<!-- chomp:digest range=x --> body"},
                    {"id": 3, "body": "chomp:digest again"}]
        self.assertEqual(pdc.select_marker_comment(comments)["id"], 2)
        self.assertIsNone(pdc.select_marker_comment([{"id": 1, "body": "x"}]))


class PostDigestCommentTest(unittest.TestCase):
    def _fake(self, existing):
        calls = []

        def fake(method, url, token, payload=None):
            calls.append((method, url, payload))
            if method == "GET":
                return existing
            return {}

        return fake, calls

    def test_updates_existing(self):
        fake, calls = self._fake([{"id": 42, "body": "old <!-- chomp:digest -->"}])
        action = pdc.post_digest_comment(164, "new body", "tok", "o/r", request_fn=fake)
        self.assertEqual(action, "updated")
        self.assertEqual(calls[-1][0], "PATCH")
        self.assertIn("/issues/comments/42", calls[-1][1])

    def test_creates_when_absent(self):
        fake, calls = self._fake([])
        action = pdc.post_digest_comment(164, "new body", "tok", "o/r", request_fn=fake)
        self.assertEqual(action, "created")
        self.assertEqual(calls[-1][0], "POST")
        self.assertIn("/issues/164/comments", calls[-1][1])


if __name__ == "__main__":
    unittest.main()