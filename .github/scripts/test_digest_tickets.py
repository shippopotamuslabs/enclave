#!/usr/bin/env python3
"""Stdlib unittest for digest_tickets.py parsing/payload/dedup."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import digest_tickets as dt

FULL_SHA = "def45678901234567890123456789012345678"
SAMPLE = """<!-- chomp:digest range=abc123..def45678901234567890123456789012345678 -->
## Chomp digest — landed commits

### Landed commits
- `def456789012` feat(x): thing (ENC-777)

### Exported symbols changed
- (none detected)

### Persistence / rules surfaces touched
- `core/data/schemas/EnclaveDatabase/9.json` (schema bump)

### Goldens re-recorded
- (none)
"""


class ParseTest(unittest.TestCase):
    def test_parse(self):
        parsed = dt.parse_digest(SAMPLE)
        self.assertEqual(parsed["head"], FULL_SHA)
        self.assertIn("core/data/schemas/EnclaveDatabase/9.json", parsed["surfaces"])
        self.assertEqual(parsed["landed_tickets"], ["ENC-777"])
        self.assertEqual(parsed["landed_commits"], ["def456789012"])

    def test_plain_bullet_surface(self):
        text = SAMPLE.replace("- `core/data/schemas/EnclaveDatabase/9.json` (schema bump)",
                              "- core/data/schemas/EnclaveDatabase/9.json")
        parsed = dt.parse_digest(text)
        self.assertIn("core/data/schemas/EnclaveDatabase/9.json", parsed["surfaces"])

    def test_payload_none_without_surfaces(self):
        text = SAMPLE.replace("core/data/schemas/EnclaveDatabase/9.json", "(none)")
        parsed = dt.parse_digest(text)
        self.assertEqual(parsed["surfaces"], [])
        self.assertIsNone(dt.build_payload(parsed))

    def test_payload_shape(self):
        payload = dt.build_payload(dt.parse_digest(SAMPLE))
        self.assertIn("ENC-777", payload["description"])
        self.assertIn("def456789012", payload["title"])

    def test_invalid_head_empty(self):
        text = SAMPLE.replace("range=abc123..def45678901234567890123456789012345678", "range=abc..xyz")
        parsed = dt.parse_digest(text)
        self.assertEqual(parsed["head"], "")

    def test_duplicate_detection_by_landed_sha(self):
        parsed = dt.parse_digest(SAMPLE)
        existing = f"Landed commits:\n- `{FULL_SHA}` feat(x): thing (ENC-777)\n"
        self.assertTrue(dt.is_duplicate_ticket(existing, parsed))
        self.assertFalse(dt.is_duplicate_ticket("unrelated ticket body", parsed))




class PostDigestCommentTest(unittest.TestCase):
    def test_select_marker_first_match(self):
        comments = [{"id": 1, "body": "hello"},
                    {"id": 2, "body": "<!-- chomp:digest range=x --> body"},
                    {"id": 3, "body": "chomp:digest again"}]
        self.assertEqual(dt.select_marker_comment(comments)["id"], 2)
        self.assertIsNone(dt.select_marker_comment([{"id": 1, "body": "x"}]))

    def test_post_updates_existing(self):
        calls = []

        def fake(method, url, token, payload=None):
            calls.append((method, url, payload))
            if method == "GET":
                return [{"id": 42, "body": "old <!-- chomp:digest -->"}]
            return {}

        orig = dt._api_request
        dt._api_request = fake
        try:
            action = dt.post_digest_comment(164, "new body", "tok", "o/r")
        finally:
            dt._api_request = orig
        self.assertEqual(action, "updated")
        self.assertEqual(calls[-1][0], "PATCH")
        self.assertIn("/issues/comments/42", calls[-1][1])

    def test_post_creates_when_absent(self):
        calls = []

        def fake(method, url, token, payload=None):
            calls.append((method, url, payload))
            return [] if method == "GET" else {}

        orig = dt._api_request
        dt._api_request = fake
        try:
            action = dt.post_digest_comment(164, "new body", "tok", "o/r")
        finally:
            dt._api_request = orig
        self.assertEqual(action, "created")
        self.assertEqual(calls[-1][0], "POST")
        self.assertIn("/issues/164/comments", calls[-1][1])


if __name__ == "__main__":
    unittest.main()