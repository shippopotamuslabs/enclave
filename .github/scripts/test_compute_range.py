#!/usr/bin/env python3
"""Stdlib unittest for compute-range.sh (ENC-532).

Builds a throwaway git repo with a local bare origin carrying a
main branch and a verified ref, then runs the script for each
range-resolution case: ancestor before, bogus before,
non-ancestor before, and the zero-before verified fallback
(present and missing).
"""

import json
import os
import subprocess
import sys
import tempfile
import unittest

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "compute-range.sh")
ZERO = "0" * 40
BOGUS = "deadbeef" * 5
# Fixed off-hours dates keep every seeded commit pushable anywhere.
DATES = {
    "GIT_AUTHOR_DATE": "2026-12-12T12:00:00-05:00",
    "GIT_COMMITTER_DATE": "2026-12-12T12:00:00-05:00",
}


def git(cwd, *args, check=True):
    env = dict(os.environ)
    env.update(DATES)
    result = subprocess.run(
        ["git", *args], cwd=cwd, env=env, capture_output=True, text=True
    )
    if check and result.returncode != 0:
        raise AssertionError(f"git {' '.join(args)} failed: {result.stderr}")
    return result


class ComputeRangeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="compute-range-test-")
        cls.seed = os.path.join(cls.tmp, "seed")
        cls.bare = os.path.join(cls.tmp, "origin.git")
        cls.clone = os.path.join(cls.tmp, "clone")
        os.makedirs(cls.seed)
        git(cls.seed, "init", "-q", "-b", "main")
        git(cls.seed, "config", "user.email", "t@t.t")
        git(cls.seed, "config", "user.name", "t")
        cls.shas = []
        for i in (1, 2, 3):
            with open(os.path.join(cls.seed, "f"), "a", encoding="utf-8") as fh:
                fh.write(f"{i}\n")
            git(cls.seed, "add", ".")
            git(cls.seed, "commit", "-qm", f"c{i}")
            cls.shas.append(git(cls.seed, "rev-parse", "HEAD").stdout.strip())
        git(cls.tmp, "init", "-q", "--bare", cls.bare)
        git(cls.seed, "push", "-q", cls.bare, "main")
        git(cls.seed, "push", "-q", cls.bare, f"{cls.shas[0]}:refs/heads/verified")
        git(cls.tmp, "clone", "-q", cls.bare, cls.clone)
        git(cls.clone, "config", "user.email", "t@t.t")
        git(cls.clone, "config", "user.name", "t")
        git(cls.clone, "checkout", "-q", "main")

    def run_script(self, before):
        out = os.path.join(self.tmp, "github-output.txt")
        with open(out, "w", encoding="utf-8"):
            pass
        env = dict(os.environ)
        env.update(DATES)
        env["BEFORE"] = before
        env["GITHUB_OUTPUT"] = out
        result = subprocess.run(
            ["bash", SCRIPT], cwd=self.clone, env=env,
            capture_output=True, text=True,
        )
        outputs = {}
        with open(out, encoding="utf-8") as fh:
            for line in fh:
                if "=" in line:
                    key, value = line.strip().split("=", 1)
                    outputs[key] = value
        return result, outputs

    def test_ancestor_before(self):
        result, outputs = self.run_script(self.shas[1])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(outputs["ranges"]),
                         [{"base": self.shas[1], "head": self.shas[2]}])
        self.assertNotIn("count", outputs)

    def test_bogus_before_fails_loudly(self):
        result, _ = self.run_script(BOGUS)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("not a reachable commit", result.stderr)

    def test_non_ancestor_before_fails_loudly(self):
        git(self.clone, "checkout", "-q", "-b", "side", self.shas[0])
        with open(os.path.join(self.clone, "g"), "w", encoding="utf-8") as fh:
            fh.write("side\n")
        git(self.clone, "add", "g")
        git(self.clone, "commit", "-qm", "side")
        side = git(self.clone, "rev-parse", "HEAD").stdout.strip()
        git(self.clone, "checkout", "-q", "main")
        result, _ = self.run_script(side)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("not an ancestor", result.stderr)

    def test_zero_before_uses_verified(self):
        result, outputs = self.run_script(ZERO)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(outputs["ranges"]),
                         [{"base": self.shas[0], "head": self.shas[1]},
                          {"base": self.shas[1], "head": self.shas[2]}])

    def test_zero_before_empty_span_emits_no_ranges(self):
        git(self.seed, "push", "-q", self.bare,
            f"{self.shas[2]}:refs/heads/verified")
        try:
            result, outputs = self.run_script(ZERO)
        finally:
            git(self.seed, "push", "-q", "-f", self.bare,
                f"{self.shas[0]}:refs/heads/verified")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(outputs["ranges"]), [])

    def test_zero_before_merge_landing_uses_first_parent(self):
        # A merge landing in the sweep span pairs with its first
        # parent; the reusable workflow filters it to a no-op.
        try:
            git(self.clone, "checkout", "-q", "-b", "side2", self.shas[1])
            with open(os.path.join(self.clone, "h"), "w",
                      encoding="utf-8") as fh:
                fh.write("side\n")
            git(self.clone, "add", "h")
            git(self.clone, "commit", "-qm", "side2")
            git(self.clone, "checkout", "-q", "main")
            git(self.clone, "merge", "-q", "--no-ff", "-m",
                "merge side2", "side2")
            merge_sha = git(self.clone, "rev-parse", "HEAD").stdout.strip()
            result, outputs = self.run_script(ZERO)
            self.assertEqual(result.returncode, 0, result.stderr)
            ranges = json.loads(outputs["ranges"])
            self.assertEqual(ranges[-1],
                             {"base": self.shas[2], "head": merge_sha})
        finally:
            git(self.clone, "checkout", "-q", "main")
            git(self.clone, "reset", "-q", "--hard", self.shas[2])
            git(self.clone, "branch", "-q", "-D", "side2", check=False)

    def test_zero_before_missing_verified_fails_loudly(self):
        git(self.tmp, "--git-dir", self.bare,
            "update-ref", "-d", "refs/heads/verified")
        try:
            result, _ = self.run_script(ZERO)
        finally:
            git(self.seed, "push", "-q", self.bare,
                f"{self.shas[0]}:refs/heads/verified")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("verified ref missing", result.stderr)


if __name__ == "__main__":
    unittest.main()
