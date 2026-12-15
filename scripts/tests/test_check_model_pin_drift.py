#!/usr/bin/env python3
"""Offline tests for scripts/check-model-pin-drift.py (ENC-864, ENC-869).

Run: python3 -m unittest discover -s scripts/tests -v
No network: host metadata comes from inline fixtures via --offline-hf.
"""

import importlib.util
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "check-model-pin-drift.py"
spec = importlib.util.spec_from_file_location("pin_drift", SCRIPT)
pin_drift = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pin_drift)

SHA_A = "a" * 64
SHA_B = "b" * 64
REV_A = "a" * 40
REV_B = "b" * 40


def siblings(*entries):
    return {"siblings": list(entries)}


def lfs(name, sha, size):
    return {"rfilename": name, "size": size, "lfs": {"sha256": sha, "size": size}}


def asset(file_name, sha=SHA_A, size=100, source="HF", repo="owner/repo", path=None, revision=REV_A):
    entry = {
        "huggingFaceModelName": repo,
        "fileName": file_name,
        "sha256": sha,
        "sizeInBytes": size,
        "source": source,
    }
    if path:
        entry["huggingFacePath"] = path
    if revision is not None:
        entry["huggingFaceRevision"] = revision
    return entry


class CollectTargetsTest(unittest.TestCase):
    def test_dedupes_duplicate_catalog_entries(self):
        config = {"assets": [asset("m.zip"), asset("m.zip")]}
        targets = pin_drift.collect_targets(config)
        self.assertEqual(list(targets), [("owner/repo", "m.zip")])

    def test_unknown_source_is_an_error_not_silently_skipped(self):
        config = {"assets": [asset("m.zip", source="S3")]}
        with self.assertRaises(pin_drift.CheckError):
            pin_drift.collect_targets(config)

    def test_hf_proxy_is_hf_sourced(self):
        config = {"assets": [asset("m.zip", source="HF_PROXY")]}
        self.assertEqual(len(pin_drift.collect_targets(config)), 1)

    def test_hugging_face_path_prefixes_remote_path(self):
        config = {"assets": [asset("model.onnx", path="onnx")]}
        self.assertIn(("owner/repo", "onnx/model.onnx"), pin_drift.collect_targets(config))

    def test_conflicting_revisions_are_an_error(self):
        config = {"assets": [asset("m.zip", revision=REV_A), asset("m.zip", revision=REV_B)]}
        targets = pin_drift.collect_targets(config)
        with self.assertRaises(pin_drift.CheckError):
            pin_drift.compare_targets(targets, {}, offline=True)


class CompareTargetsTest(unittest.TestCase):
    def compare(self, config_assets, by_repo):
        targets = pin_drift.collect_targets({"assets": config_assets})
        return pin_drift.compare_targets(targets, by_repo, offline=True)

    def test_clean_match_reports_no_drift(self):
        drift, checked = self.compare([asset("m.zip")], {"owner/repo": [lfs("m.zip", SHA_A, 100)]})
        self.assertEqual((drift, checked), ([], 1))

    def test_hash_and_size_drift_reported_by_file_name(self):
        drift, _ = self.compare([asset("m.zip")], {"owner/repo": [lfs("m.zip", SHA_B, 101)]})
        self.assertEqual(len(drift), 1)
        self.assertIn("m.zip", drift[0])
        self.assertIn(f"sha256 pin={SHA_A} current={SHA_B}", drift[0])
        self.assertIn("sizeInBytes pin=100 current=101", drift[0])

    def test_missing_host_file_is_drift(self):
        drift, _ = self.compare([asset("m.zip")], {"owner/repo": []})
        self.assertIn("missing on host", drift[0])

    def test_non_lfs_fixture_sha256_is_used(self):
        entry = {"rfilename": "vocab.txt", "size": 5, "sha256": SHA_A}
        drift, _ = self.compare([asset("vocab.txt", size=5)], {"owner/repo": [entry]})
        self.assertEqual(drift, [])

    def test_unpinned_asset_is_drift(self):
        drift, _ = self.compare([asset("m.zip", revision=None)], {"owner/repo": [lfs("m.zip", SHA_A, 100)]})
        self.assertEqual(len(drift), 1)
        self.assertIn("missing huggingFaceRevision", drift[0])

    def test_branch_revision_is_drift(self):
        drift, _ = self.compare([asset("m.zip", revision="main")], {"owner/repo": [lfs("m.zip", SHA_A, 100)]})
        self.assertEqual(len(drift), 1)
        self.assertIn("not an immutable commit pin", drift[0])

    def test_default_branch_drift_does_not_affect_pinned_revision(self):
        # Fixture is revision-keyed: at the pinned revision blobs match, at a
        # later revision (default-branch drift) they do not. The check must
        # consult only the pinned revision and pass.
        fixture = {
            REV_A: siblings(lfs("m.zip", SHA_A, 100)),
            REV_B: siblings(lfs("m.zip", SHA_B, 999)),
        }
        targets = pin_drift.collect_targets({"assets": [asset("m.zip", revision=REV_A)]})
        by_key = {
            ("owner/repo", REV_A): fixture[REV_A]["siblings"],
            ("owner/repo", REV_B): fixture[REV_B]["siblings"],
        }
        drift, checked = pin_drift.compare_targets(targets, by_key, offline=True)
        self.assertEqual((drift, checked), ([], 1))

    def test_pin_against_wrong_revision_blobs_is_drift(self):
        # Pinned revision's blobs differ from the pin: drift even though some
        # other revision might match.
        by_key = {("owner/repo", REV_B): [lfs("m.zip", SHA_A, 100)]}
        targets = pin_drift.collect_targets({"assets": [asset("m.zip", revision=REV_B)]})
        drift, _ = pin_drift.compare_targets(
            targets, {("owner/repo", REV_B): [lfs("m.zip", SHA_B, 100)]}, offline=True)
        self.assertEqual(len(drift), 1)
        self.assertIn("sha256 pin=", drift[0])


class CliOfflineTest(unittest.TestCase):
    def run_cli(self, config_assets, fixture):
        with tempfile.TemporaryDirectory() as tmp:
            cfg = Path(tmp) / "model_config.json"
            fx = Path(tmp) / "hf.json"
            cfg.write_text(json.dumps({"assets": config_assets}))
            fx.write_text(json.dumps(fixture))
            return subprocess.run(
                [sys.executable, str(SCRIPT), "--config", str(cfg), "--offline-hf", str(fx)],
                capture_output=True, text=True)

    def test_clean_exit_0(self):
        result = self.run_cli([asset("m.zip")], {"owner/repo": siblings(lfs("m.zip", SHA_A, 100))})
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_drift_exit_1(self):
        result = self.run_cli([asset("m.zip")], {"owner/repo": siblings(lfs("m.zip", SHA_B, 100))})
        self.assertEqual(result.returncode, 1)
        self.assertIn("DRIFT m.zip", result.stdout)

    def test_missing_repo_in_fixture_exit_2_distinguishable_from_drift(self):
        result = self.run_cli([asset("m.zip")], {})
        self.assertEqual(result.returncode, 2)
        self.assertIn("ERROR", result.stderr)

    def test_unpinned_exit_1(self):
        result = self.run_cli(
            [asset("m.zip", revision=None)],
            {"owner/repo": siblings(lfs("m.zip", SHA_A, 100))})
        self.assertEqual(result.returncode, 1)
        self.assertIn("missing huggingFaceRevision", result.stdout)

    def test_branch_revision_exit_1(self):
        result = self.run_cli(
            [asset("m.zip", revision="main")],
            {"owner/repo": siblings(lfs("m.zip", SHA_A, 100))})
        self.assertEqual(result.returncode, 1)
        self.assertIn("not an immutable commit pin", result.stdout)

    def test_declared_fixture_revision_mismatch_exit_1(self):
        fixture = {"owner/repo": {"revision": REV_B, "siblings": [lfs("m.zip", SHA_A, 100)]}}
        result = self.run_cli([asset("m.zip", revision=REV_A)], fixture)
        self.assertEqual(result.returncode, 1)
        self.assertIn("fixture=", result.stdout)

    def test_revision_keyed_fixture_clean_exit_0(self):
        fixture = {"owner/repo": {
            REV_A: siblings(lfs("m.zip", SHA_A, 100)),
            REV_B: siblings(lfs("m.zip", SHA_B, 100)),
        }}
        result = self.run_cli([asset("m.zip", revision=REV_A)], fixture)
        self.assertEqual(result.returncode, 0, result.stderr)


if __name__ == "__main__":
    unittest.main()
