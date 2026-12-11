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

def load_config():
    # The shipped canonical config is the fixture: missing/partial
    # config must fail here, not silently fall back to a hand copy.
    path = os.environ.get("AGENTFLOW_CONFIG") or os.path.join(
        REPO_ROOT, ".github", "agentflow.yml")
    if not os.path.exists(path):
        raise RuntimeError(f"shipped agentflow.yml not found at {path}")
    with open(path, encoding="utf-8") as fh:
        cfg = cl.parse_config(fh.read())
    cl.validate_config(cfg)
    return cfg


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

COMPOSABLE_DIFF = """+++ b/core/presentation/ui/src/main/kotlin/com/example/Card.kt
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
    def test_shipped_config_loads_and_classifies(self):
        with open(os.environ.get("AGENTFLOW_CONFIG") or os.path.join(
                REPO_ROOT, ".github", "agentflow.yml"), encoding="utf-8") as fh:
            cfg = cl.parse_config(fh.read())
        cl.validate_config(cfg)
        tier, _ = cl.classify(["contracts/AGENTFLOW.md"], "", cfg)
        # ENC-587: this contract file itself is not harness Tier 2.
        self.assertEqual(tier, 0)
        tier, _ = cl.classify(["contracts/DATA_LAYER_RULES.md"], "", cfg)
        self.assertEqual(tier, 2)


class ClassifyTest(unittest.TestCase):
    def tier(self, files, diff=""):
        return cl.classify(files, diff, CONFIG)[0]

    def test_agentflow_contract_is_tier0(self):
        # ENC-587: amendments to the landing contract itself classify
        # like other docs; other contract paths stay Tier 2. The
        # exemption is data-driven: without the exempt entry the
        # same path tiers 2 again.
        self.assertEqual(self.tier(["contracts/AGENTFLOW.md"]), 0)
        cfg = dict(CONFIG)
        cfg.pop("harness_exempt_paths", None)
        self.assertEqual(cl.classify(["contracts/AGENTFLOW.md"], "", cfg)[0], 2)

    def test_other_contracts_is_tier2(self):
        self.assertEqual(self.tier(["contracts/DATA_LAYER_RULES.md"]), 2)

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
        files = ["core/presentation/ui/src/main/kotlin/com/example/Card.kt"]
        self.assertEqual(self.tier(files, COMPOSABLE_DIFF), 1)

    def test_migration_is_tier2(self):
        f = "core/infrastructure/data/src/main/kotlin/com/example/EnclaveDatabaseMigrations.kt"
        self.assertEqual(self.tier([f]), 2)

    def test_agentcore_pin_tier2_whisper_pin_tier1(self):
        self.assertEqual(self.tier(["third_party/agent_core"]), 2)
        self.assertEqual(self.tier(["third_party/whisper.cpp"]), 1)

    def test_standalone_golden_tier2(self):
        f = "core/presentation/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        self.assertEqual(self.tier([f]), 2)

    def test_golden_with_main_source_inherits(self):
        g = "core/presentation/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        s = "core/presentation/ui/src/main/kotlin/com/example/Card.kt"
        self.assertEqual(self.tier([g, s], INTERNAL_DIFF.replace("Foo.kt", "Card.kt")), 0)
        self.assertEqual(self.tier([g, s], COMPOSABLE_DIFF), 1)

    def test_golden_with_test_only_touch_still_tier2(self):
        g = "core/presentation/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        t = "core/presentation/ui/src/test/kotlin/com/example/CardTest.kt"
        self.assertEqual(self.tier([g, t]), 2)

    def test_mixed_takes_highest(self):
        files = ["README.md", "contracts/ARCHITECTURE_RULES.md"]
        self.assertEqual(self.tier(files), 2)


    def test_core_testing_addition_tier1(self):
        f = "core/support/testing/src/main/kotlin/com/example/FakeThing.kt"
        diff = ("diff --git a/" + f + " b/" + f + "\n"
                "new file mode 100644\n"
                "--- /dev/null\n"
                "+++ b/" + f + "\n"
                "+package com.example\n"
                "+class FakeThing {\n")
        self.assertEqual(self.tier([f], diff), 1)

    def test_core_testing_addition_fabricated_patch_tier1(self):
        f = "core/support/testing/src/main/kotlin/com/example/FakeThing.kt"
        diff = "+++ b/" + f + "\n+class FakeThing {\n"
        self.assertEqual(self.tier([f], diff), 1)

    def test_core_testing_modification_tier2(self):
        f = "core/support/testing/src/main/kotlin/com/example/FakeThing.kt"
        diff = ("diff --git a/" + f + " b/" + f + "\n"
                "--- a/" + f + "\n"
                "+++ b/" + f + "\n"
                "@@ -1 +1 @@\n"
                "-class FakeThing {\n"
                "+class FakeThingRenamed {\n")
        self.assertEqual(self.tier([f], diff), 2)

    def test_core_testing_deletion_tier2(self):
        f = "core/support/testing/src/main/kotlin/com/example/FakeThing.kt"
        diff = ("diff --git a/" + f + " b/" + f + "\n"
                "deleted file mode 100644\n"
                "--- a/" + f + "\n"
                "+++ /dev/null\n"
                "@@ -1 +0 @@\n"
                "-class FakeThing {\n")
        self.assertEqual(self.tier([f], diff), 2)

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
        diff = ("+++ b/core/infrastructure/data/src/main/kotlin/com/example/Repo.kt\n"
                "@@ -1,3 +1,3 @@\n" + header_ctx + param + " ) { }\n")
        self.assertEqual(self.tier(["core/infrastructure/data/src/main/kotlin/com/example/Repo.kt"], diff), 1)
        body_diff = ("+++ b/core/infrastructure/data/src/main/kotlin/com/example/Repo.kt\n"
                     "@@ -1,3 +1,3 @@\n fun doThing() {\n+    return 2\n }\n")
        self.assertEqual(self.tier(["core/infrastructure/data/src/main/kotlin/com/example/Repo.kt"], body_diff), 0)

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
    def run_cli(self, config_text):
        with tempfile.TemporaryDirectory() as td:
            cfg = os.path.join(td, "agentflow.yml")
            with open(cfg, "w") as fh:
                fh.write(config_text)
            out = subprocess.run(
                [sys.executable, SCRIPT, "--repo", REPO_ROOT,
                 "--config", cfg, "--base", "HEAD~1", "--head", "HEAD"],
                capture_output=True, text=True, check=True)
            return out.stdout

    def test_empty_config_fails_safe_tier2(self):
        out = self.run_cli("")
        self.assertIn("tier=2", out)
        self.assertIn("fail-safe", out)

    def test_working_tree_mode_temp_repo(self):
        import subprocess as _sp
        with tempfile.TemporaryDirectory() as td:
            def git(*a):
                _sp.run(["git", "-C", td, *a], check=True, capture_output=True, text=True)
            git("init", "-q", "-b", "main")
            git("config", "user.email", "t@example.invalid")
            git("config", "user.name", "Test")
            cfg = os.path.join(td, "agentflow.yml")
            with open(cfg, "w") as fh:
                fh.write(
                    "harness_paths:\n  - \"contracts/**\"\n"
                    "tier2_paths:\n  - \"firestore.rules\"\n"
                    "golden_paths:\n  - \"**/src/screenshotTestDebug/reference/**\"\n"
                    "submodule_tier2_paths:\n  - \"third_party/agent_core\"\n"
                    "submodule_paths:\n  - \"third_party/whisper.cpp\"\n")
            with open(os.path.join(td, "README.md"), "w") as fh:
                fh.write("base\n")
            git("add", "-A")
            git("commit", "-qm", "base")
            os.makedirs(os.path.join(td, "contracts"))
            with open(os.path.join(td, "contracts", "X.md"), "w") as fh:
                fh.write("x\n")
            out = _sp.run([sys.executable, SCRIPT, "--repo", td, "--config", cfg,
                           "--base", "HEAD", "--working-tree"],
                          capture_output=True, text=True, check=True)
            self.assertIn("tier=2", out.stdout)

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