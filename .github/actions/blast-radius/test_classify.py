#!/usr/bin/env python3
"""Stdlib unittest for classify.py. Run: python3 test_classify.py
(Wired into the blast-radius CI job; loads the shipped
.github/agentflow.yml when present (post ENC-500 merge / trusted
extraction via AGENTFLOW_CONFIG), else a minimal fixture.)"""

import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import classify as cl

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
SCRIPT = os.path.join(HERE, "classify.py")

FALLBACK_CONFIG = {
    "harness_paths": ["contracts/**", ".github/**", "core/testing/**"],
    "tier2_paths": ["firestore.rules", "**/EnclaveDatabaseMigrations.kt"],
    "golden_paths": ["**/src/screenshotTestDebug/reference/**"],
    "submodule_tier2_paths": ["third_party/agent_core"],
    "submodule_paths": ["third_party/agent_core", "third_party/whisper.cpp"],
}


def load_config():
    env_path = os.environ.get("AGENTFLOW_CONFIG", "")
    candidates = [env_path] if env_path else [
        os.path.join(REPO_ROOT, ".github", "agentflow.yml")]
    for path in candidates:
        if path and os.path.exists(path):
            with open(path, encoding="utf-8") as fh:
                return cl.parse_config(fh.read())
    return dict(FALLBACK_CONFIG)


CONFIG = load_config()

INTERNAL_DIFF = """+++ b/feature/chat/src/main/kotlin/com/example/Foo.kt
@@ -1 +1 @@
-private fun helper() { return 1 }
+private fun helper() { return 2 }
"""

EXPORTED_DIFF = """+++ b/core/domain/src/main/kotlin/com/example/Api.kt
@@ -1 +1 @@
+fun doThing() { }
"""

COMPOSABLE_DIFF = """+++ b/core/ui/src/main/kotlin/com/example/Card.kt
@@ -1 +1 @@
+@Composable
+fun Card() { }
"""


class ParseConfigTest(unittest.TestCase):
    def test_digit_bearing_keys_parse(self):
        text = """version: 1
tier2_paths:
  - "x/**"
submodule_tier2_paths:
  - "third_party/agent_core"
submodule_paths:
  - "third_party/whisper.cpp"
"""
        cfg = cl.parse_config(text)
        self.assertEqual(cfg["tier2_paths"], ["x/**"])
        self.assertEqual(cfg["submodule_tier2_paths"], ["third_party/agent_core"])
        self.assertEqual(cfg["submodule_paths"], ["third_party/whisper.cpp"])

    def test_yaml_forms(self):
        text = """harness_paths:
  - 'contracts/**'
  - ".github/**" # workflows
  - config/**
inline_paths: ["a/**", 'b/**']
"""
        cfg = cl.parse_config(text)
        self.assertEqual(cfg["harness_paths"], ["contracts/**", ".github/**", "config/**"])
        self.assertEqual(cfg["inline_paths"], ["a/**", "b/**"])

    def test_unparsable_under_key_raises(self):
        with self.assertRaises(ValueError):
            cl.parse_config("harness_paths:\n  contracts/**\n")

    def test_validate_rejects_empty(self):
        with self.assertRaises(ValueError):
            cl.validate_config({})


class RealConfigTest(unittest.TestCase):
    def test_shipped_config_when_present(self):
        path = os.environ.get("AGENTFLOW_CONFIG") or os.path.join(
            REPO_ROOT, ".github", "agentflow.yml")
        if not os.path.exists(path):
            self.skipTest("canonical agentflow.yml not present yet (lands with ENC-500)")
        with open(path, encoding="utf-8") as fh:
            cfg = cl.parse_config(fh.read())
        cl.validate_config(cfg)
        tier, _ = cl.classify(["contracts/AGENTFLOW.md"], "", cfg)
        self.assertEqual(tier, 2)


class ClassifyTest(unittest.TestCase):
    def tier(self, files, diff=""):
        return cl.classify(files, diff, CONFIG)[0]

    def test_contracts_is_tier2(self):
        self.assertEqual(self.tier(["contracts/AGENTFLOW.md"]), 2)

    def test_agentflow_yml_is_tier2(self):
        self.assertEqual(self.tier([".github/agentflow.yml"]), 2)

    def test_docs_is_tier0(self):
        self.assertEqual(self.tier(["README.md"]), 0)

    def test_internal_only_is_tier0(self):
        files = ["feature/chat/src/main/kotlin/com/example/Foo.kt"]
        self.assertEqual(self.tier(files, INTERNAL_DIFF), 0)

    def test_exported_domain_is_tier1(self):
        files = ["core/domain/src/main/kotlin/com/example/Api.kt"]
        self.assertEqual(self.tier(files, EXPORTED_DIFF), 1)

    def test_new_composable_is_tier1(self):
        files = ["core/ui/src/main/kotlin/com/example/Card.kt"]
        self.assertEqual(self.tier(files, COMPOSABLE_DIFF), 1)

    def test_migration_is_tier2(self):
        f = "core/data/src/main/kotlin/com/example/EnclaveDatabaseMigrations.kt"
        self.assertEqual(self.tier([f]), 2)

    def test_agentcore_pin_tier2_whisper_pin_tier1(self):
        self.assertEqual(self.tier(["third_party/agent_core"]), 2)
        self.assertEqual(self.tier(["third_party/whisper.cpp"]), 1)

    def test_standalone_golden_tier2(self):
        f = "core/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        self.assertEqual(self.tier([f]), 2)

    def test_golden_with_main_source_inherits(self):
        g = "core/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        s = "core/ui/src/main/kotlin/com/example/Card.kt"
        self.assertEqual(self.tier([g, s], INTERNAL_DIFF.replace("Foo.kt", "Card.kt")), 0)
        self.assertEqual(self.tier([g, s], COMPOSABLE_DIFF), 1)

    def test_golden_with_test_only_touch_still_tier2(self):
        g = "core/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        t = "core/ui/src/test/kotlin/com/example/CardTest.kt"
        self.assertEqual(self.tier([g, t]), 2)

    def test_mixed_takes_highest(self):
        files = ["README.md", "contracts/ARCHITECTURE_RULES.md"]
        self.assertEqual(self.tier(files), 2)

    def test_test_only_outside_core_testing_tier0(self):
        f = "feature/chat/src/test/kotlin/com/example/FooTest.kt"
        diff = "+++ b/" + f + "\n+fun doThing() { }\n"
        self.assertEqual(self.tier([f], diff), 0)

    def test_override_const_generic_receiver_detected(self):
        cases = [
            "+        override fun doThing() { }",
            "+    override suspend fun doThing() { }",
            "+const val MAX = 3",
            "+fun <T> wrap(value: T) = value",
            "+fun String.shout() = this",
        ]
        for line in cases:
            diff = "+++ b/core/domain/src/main/kotlin/com/example/Api.kt\n@@ -1 +1 @@\n" + line + "\n"
            self.assertEqual(self.tier(["core/domain/src/main/kotlin/com/example/Api.kt"], diff), 1, line)

    def test_continuation_param_counts_body_does_not(self):
        header_ctx = " override fun update(\n"
        param = "+    newParam: Int,\n"
        diff = ("+++ b/core/data/src/main/kotlin/com/example/Repo.kt\n"
                "@@ -1,3 +1,3 @@\n" + header_ctx + param + " ) { }\n")
        self.assertEqual(self.tier(["core/data/src/main/kotlin/com/example/Repo.kt"], diff), 1)
        body_diff = ("+++ b/core/data/src/main/kotlin/com/example/Repo.kt\n"
                     "@@ -1,3 +1,3 @@\n fun doThing() {\n+    return 2\n }\n")
        self.assertEqual(self.tier(["core/data/src/main/kotlin/com/example/Repo.kt"], body_diff), 0)

    def test_deleted_exported_file_counts(self):
        diff = ("diff --git a/core/domain/src/main/kotlin/com/example/Api.kt "
                "b/core/domain/src/main/kotlin/com/example/Api.kt\n"
                "--- a/core/domain/src/main/kotlin/com/example/Api.kt\n"
                "+++ /dev/null\n"
                "@@ -1 +0 @@\n"
                "-fun doThing() { }\n")
        f = "core/domain/src/main/kotlin/com/example/Api.kt"
        self.assertEqual(self.tier([f], diff), 1)


class CliTest(unittest.TestCase):
    def run_cli(self, config_text, files, diff_text):
        with tempfile.TemporaryDirectory() as td:
            cfg = os.path.join(td, "agentflow.yml")
            fl = os.path.join(td, "files.txt")
            df = os.path.join(td, "diff.patch")
            with open(cfg, "w") as fh:
                fh.write(config_text)
            with open(fl, "w") as fh:
                fh.write("\n".join(files) + "\n")
            with open(df, "w") as fh:
                fh.write(diff_text)
            out = subprocess.run(
                [sys.executable, SCRIPT, "--config", cfg,
                 "--files-from", fl, "--diff-from", df],
                capture_output=True, text=True, check=True)
            return out.stdout

    def test_files_from_mode(self):
        cfg = json.dumps(FALLBACK_CONFIG)
        # classify.py parses YAML subset; JSON is valid subset-compatible
        # only for list values in block form, so use block form here.
        block = "".join(
            f"{k}:\n" + "".join(f'  - "{v}"\n' for v in vs)
            for k, vs in FALLBACK_CONFIG.items())
        out = self.run_cli(block, ["core/domain/src/main/kotlin/com/example/Api.kt"], EXPORTED_DIFF)
        self.assertIn("tier=1", out)

    def test_empty_config_fails_safe_tier2(self):
        out = self.run_cli("", ["contracts/AGENTFLOW.md"], "")
        self.assertIn("tier=2", out)
        self.assertIn("fail-safe", out)

    def test_bad_base_fails_safe_tier2(self):
        out = subprocess.run(
            [sys.executable, SCRIPT, "--repo", REPO_ROOT,
             "--config", os.path.join(REPO_ROOT, ".github", "agentflow.yml"),
             "--base", "deadbeefdeadbeefdeadbeefdeadbeefdeadbeef", "--head", "HEAD"],
            capture_output=True, text=True)
        # config may be absent pre-ENC-500; either way tier must be 2.
        self.assertIn("tier=2", out.stdout)


if __name__ == "__main__":
    unittest.main()