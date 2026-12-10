#!/usr/bin/env python3
"""Stdlib unittest for digest_tickets.py parsing/payload."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import digest_tickets as dt

SAMPLE = """<!-- chomp:digest range=abc123..def456789012 -->
## Chomp digest — landed commits

### Landed commits
- `def456789012` feat(x): thing (ENC-777)

### Persistence / rules surfaces touched
- `core/data/schemas/EnclaveDatabase/9.json`

### Goldens re-recorded
- (none)
"""


class ParseTest(unittest.TestCase):
    def test_parse(self):
        parsed = dt.parse_digest(SAMPLE)
        self.assertEqual(parsed["head"], "def456789012")
        self.assertEqual(parsed["surfaces"],
                         ["core/data/schemas/EnclaveDatabase/9.json"])
        self.assertEqual(parsed["landed_tickets"], ["ENC-777"])

    def test_payload_none_without_surfaces(self):
        text = SAMPLE.replace("core/data/schemas/EnclaveDatabase/9.json", "(none)")
        parsed = dt.parse_digest(text)
        self.assertEqual(parsed["surfaces"], [])
        self.assertIsNone(dt.build_payload(parsed))

    def test_payload_shape(self):
        payload = dt.build_payload(dt.parse_digest(SAMPLE))
        self.assertIn("ENC-777", payload["description"])
        self.assertIn("def456789012", payload["title"])


if __name__ == "__main__":
    unittest.main()