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
        out = mr._heuristic_offender([commit("aaa", ["a.kt"])], ["a.kt"])
        self.assertEqual(out["sha"], "aaa")
        self.assertEqual(out["confidence"], "exact")

    def test_newest_touching_implicated(self):
        commits = [
            commit("aaa", ["feature/chat/Foo.kt"]),
            commit("bbb", ["README.md"]),
            commit("ccc", ["feature/chat/Foo.kt", "x.kt"]),
        ]
        out = mr._heuristic_offender(commits, ["feature/chat/Foo.kt"])
        self.assertEqual(out["sha"], "ccc")

    def test_fallback_newest(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"])]
        out = mr._heuristic_offender(commits, ["zzz.kt"])
        self.assertEqual(out["sha"], "bbb")
        self.assertEqual(out["confidence"], "unproven-newest")
        self.assertEqual(out["mode"], "single")

    def test_fallback_never_returns_range_without_proof(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"]) ]
        out = mr._heuristic_offender(commits, ["zzz.kt"], base="base0")
        self.assertEqual(out["mode"], "single")
        self.assertEqual(out["range_base"], "")
        self.assertEqual(out["confidence"], "unproven-newest")

    def test_implicated_single_mode(self):
        commits = [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"]) ]
        out = mr._heuristic_offender(commits, ["b.kt"], base="base0")
        self.assertEqual(out["mode"], "single")
        self.assertEqual(out["sha"], "bbb")


class ImplicatedTest(unittest.TestCase):
    def test_exact_path_intersection(self):
        log = "FAILED feature/chat/src/main/kotlin/com/x/Foo.kt:12 AssertionError"
        known = ["feature/chat/src/main/kotlin/com/x/Foo.kt", "README.md"]
        self.assertEqual(mr.parse_implicated(log, known),
                         ["feature/chat/src/main/kotlin/com/x/Foo.kt"])




def _git(repo, *args):
    import subprocess
    return subprocess.run(["git", "-C", repo, *args], check=True,
                          capture_output=True, text=True)


def _init_repo(td):
    repo = os.path.join(td, "repo")
    os.makedirs(repo)
    _git(repo, "init", "-q", "-b", "main")
    _git(repo, "config", "user.email", "t@example.invalid")
    _git(repo, "config", "user.name", "Test")
    return repo


def _commit(repo, files, message):
    for path, content in files.items():
        full = os.path.join(repo, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w") as fh:
            fh.write(content)
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", message)
    return _git(repo, "rev-parse", "HEAD").stdout.strip()


class ShapeTest(unittest.TestCase):
    def test_consistent_shape_both_modes(self):
        single = mr._heuristic_offender([commit("aaa", ["a.kt"])], ["a.kt"])
        rng = mr._heuristic_offender(
            [commit("aaa", ["a.kt"]), commit("bbb", ["b.kt"])], ["zzz.kt"], base="base0")
        for out in (single, rng):
            for key in ("sha", "subject", "mode", "range_base", "basis",
                        "confidence", "landed_tickets"):
                self.assertIn(key, out)
        self.assertEqual(single["range_base"], "")


class BisectTest(unittest.TestCase):
    def test_bisect_isolates_first_failing(self):
        import tempfile
        with tempfile.TemporaryDirectory() as td:
            repo = _init_repo(td)
            base = _commit(repo, {"f.txt": "good\n"}, "base (ENC-900)")
            _commit(repo, {"f.txt": "good1\n"}, "good change (ENC-901)")
            bad = _commit(repo, {"f.txt": "bad\n"}, "bad change (ENC-902)")
            head = _commit(repo, {"f.txt": "bad2\n"}, "bad follow (ENC-903)")
            commits = mr.range_commits(repo, base, head)
            offender, steps = mr.bisect_range(
                repo, base, head, "grep -q good f.txt", commits)
            self.assertEqual(offender["sha"], bad)
            self.assertEqual(offender["mode"], "single")
            self.assertTrue(any(s["label"] == "base" for s in steps))

    def test_collision_proven_mode_range(self):
        import tempfile
        with tempfile.TemporaryDirectory() as td:
            repo = _init_repo(td)
            base = _commit(repo, {"f.txt": "base\n"}, "base (ENC-900)")
            _commit(repo, {"a.txt": "A\n"}, "add A (ENC-901)")
            head = _commit(repo, {"b.txt": "B\n"}, "add B (ENC-902)")
            cmd = "if test -f a.txt && test -f b.txt; then exit 1; else exit 0; fi"
            commits = mr.range_commits(repo, base, head)
            offender, _steps = mr.bisect_range(repo, base, head, cmd, commits)
            self.assertEqual(offender["mode"], "range")
            self.assertEqual(offender["confidence"], "bisect-collision")
            self.assertEqual(set(offender["landed_tickets"]), {"ENC-901", "ENC-902"})


class RelandTest(unittest.TestCase):
    def test_reland_keeps_only_passing(self):
        import argparse
        import tempfile
        with tempfile.TemporaryDirectory() as td:
            repo = _init_repo(td)
            base = _commit(repo, {"f.txt": "good\n"}, "base (ENC-900)")
            c1 = _commit(repo, {"f.txt": "good1\n", "g.txt": "good\n"}, "clean (ENC-901)")
            c2 = _commit(repo, {"f.txt": "bad\n"}, "bad (ENC-902)")
            c3 = _commit(repo, {"h.txt": "good3\n"}, "clean2 (ENC-903)")
            _git(repo, "checkout", "-f", base, "--quiet")
            out = os.path.join(td, "reland.json")
            args = argparse.Namespace(
                repo=repo, range_base=base, head=c3,
                test_cmd="grep -q good f.txt || test -f h.txt",
                log_file="", out=out)
            self.assertEqual(mr.cmd_reland(args), 0)
            import json as _json
            result = _json.load(open(out))
            self.assertEqual(result["relanded"], [c1, c3])
            self.assertEqual(result["skipped"][0]["sha"], c2)


class AttributedTicketsTest(unittest.TestCase):
    def test_tickets_from_attributed_classes(self):
        entries = [
            {"test": "com/example/GatedTest.class", "ticket": "ENC-999"},
            {"test": "com/example/OtherTest.class", "ticket": "ENC-998"},
        ]
        verdict = {"quarantined_classes": ["com.example.GatedTest"]}
        self.assertEqual(mr.attributed_tickets(verdict, entries), ["ENC-999"])




class DeriveTestCmdTest(unittest.TestCase):
    def test_screenshot_job_derives_validate_task(self):
        log = "===== job 1 screenshot-tests =====\nSome golden mismatch FAILED\n"
        cmd, _classes = mr.derive_test_cmd(".", log)
        self.assertEqual(cmd, "./gradlew validateDebugScreenshotTest")

    def test_multi_class_same_module_derives_one_command(self):
        import tempfile
        with tempfile.TemporaryDirectory() as td:
            repo = _init_repo(td)
            pkg = os.path.join(repo, "core", "ui", "src", "test", "kotlin", "com", "example")
            os.makedirs(pkg)
            for name in ("AlphaTest", "BetaTest"):
                with open(os.path.join(pkg, name + ".kt"), "w") as fh:
                    fh.write("package com.example\nclass " + name + " {}\n")
            with open(os.path.join(repo, "settings.gradle.kts"), "w") as fh:
                fh.write('include(":core:ui")\n')
            log = ("com.example.AlphaTest > a FAILED\n"
                   "com.example.BetaTest > b FAILED\n")
            cmd, classes = mr.derive_test_cmd(repo, log)
            self.assertIsNotNone(cmd)
            self.assertIn(":core:ui:testFastDebugUnitTest", cmd)
            self.assertIn('--tests "com.example.AlphaTest"', cmd)
            self.assertIn('--tests "com.example.BetaTest"', cmd)




class RevertTest(unittest.TestCase):
    def test_revert_commit_excludes_untracked_intermediates(self):
        import argparse, tempfile
        with tempfile.TemporaryDirectory() as td:
            repo = _init_repo(td)
            _commit(repo, {"f.txt": "one\n"}, "base (ENC-900)")
            bad = _commit(repo, {"f.txt": "two\n"}, "bad landing (ENC-901)")
            with open(os.path.join(repo, "offender.json"), "w") as fh:
                fh.write("{}\n")
            args = argparse.Namespace(repo=repo, sha=bad, range_base="",
                                      branch="", message="revert it")
            self.assertEqual(mr.cmd_revert(args), 0)
            files = _git(repo, "show", "--name-only", "--format=",
                         "HEAD").stdout.split()
            self.assertEqual(files, ["f.txt"])
            self.assertTrue(os.path.exists(os.path.join(repo, "offender.json")))
            status = _git(repo, "status", "--porcelain").stdout
            self.assertIn("?? offender.json", status)


if __name__ == "__main__":
    unittest.main()