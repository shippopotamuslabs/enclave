#!/usr/bin/env python3
"""Stdlib unittest for compute-range.sh (ENC-532).

Builds a throwaway git repo with a local bare origin carrying a
main branch and a verified ref, then runs the script for each
range-resolution case: ancestor before, bogus before,
non-ancestor before, and the zero-before verified fallback
(present and missing).
"""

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
        self.assertEqual(outputs["base"], self.shas[1])
        self.assertEqual(outputs["head"], self.shas[2])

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
        self.assertEqual(outputs["base"], self.shas[0])
        self.assertEqual(outputs["head"], self.shas[2])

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
