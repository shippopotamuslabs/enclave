#!/usr/bin/env python3
"""Stdlib unittest for main_red.py (pure selection + implicated parsing)."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import main_red as mr


def commit(sha, files, subject="x (ENC-1)"):
    return {"sha": sha, "subject": subject, "files": files}


class SelectTest(unittest.TestCase):
    def test_single_commit_exact(self):
        out = mr.select_offender([commit("aaa", ["a.kt"])], ["a.kt"])
        self.assertEqual(out["sha"], "aaa")
        self.assertEqual(out["confidence"], "exact")

    def test_newest_touching_implicated(self):
        commits = [
            commit("aaa", ["feature/chat/Foo.kt"]),
            commit("bbb", ["README.md"]),
            commit("ccc", ["feature/chat/Foo.kt", "x.kt"]),
        ]
        out = mr.select_offender(commits, ["feature/chat/Foo.kt"])
        self.assertEqual(out["sha"], "ccc")

    def test_fallback_newest(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"])]
        out = mr.select_offender(commits, ["zzz.kt"])
        self.assertEqual(out["sha"], "bbb")
        self.assertEqual(out["confidence"], "fallback-range")
        self.assertEqual(out["mode"], "range")

    def test_fallback_range_mode(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"]) ]
        out = mr.select_offender(commits, ["zzz.kt"], base="base0")
        self.assertEqual(out["mode"], "range")
        self.assertEqual(out["range_base"], "base0")
        self.assertEqual(out["confidence"], "fallback-range")

    def test_implicated_single_mode(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"]) ]
        out = mr.select_offender(commits, ["b.kt"], base="base0")
        self.assertEqual(out["mode"], "single")
        self.assertEqual(out["sha"], "bbb")


class ImplicatedTest(unittest.TestCase):
    def test_exact_path_intersection(self):
        log = "FAILED feature/chat/src/main/kotlin/com/x/Foo.kt:12 AssertionError"
        known = ["feature/chat/src/main/kotlin/com/x/Foo.kt", "README.md"]
        self.assertEqual(mr.parse_implicated(log, known),
                         ["feature/chat/src/main/kotlin/com/x/Foo.kt"])


if __name__ == "__main__":
    unittest.main()