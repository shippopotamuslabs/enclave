#!/usr/bin/env python3
"""Stdlib unittest for classify.py. Run: python3 test_classify.py"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import classify as cl

CONFIG = {
    "harness_paths": ["contracts/**", ".github/**", "core/testing/**"],
    "tier2_paths": ["firestore.rules", "**/EnclaveDatabaseMigrations.kt"],
    "golden_paths": ["**/src/screenshotTestDebug/reference/**"],
    "submodule_tier2_paths": ["third_party/agent_core"],
    "submodule_paths": ["third_party/agent_core", "third_party/whisper.cpp"],
}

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
        # Regression: tier2_paths / submodule_tier2_paths contain digits;
        # a letter-only key regex silently merged them into prior lists.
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

    def test_golden_with_source_inherits(self):
        g = "core/ui/src/screenshotTestDebug/reference/x/Shot_0.png"
        s = "core/ui/src/main/kotlin/com/example/Card.kt"
        self.assertEqual(self.tier([g, s], INTERNAL_DIFF.replace("Foo.kt", "Card.kt")), 0)
        self.assertEqual(self.tier([g, s], COMPOSABLE_DIFF), 1)

    def test_mixed_takes_highest(self):
        files = ["README.md", "contracts/ARCHITECTURE_RULES.md"]
        self.assertEqual(self.tier(files), 2)

    def test_test_only_outside_core_testing_tier0(self):
        f = "feature/chat/src/test/kotlin/com/example/FooTest.kt"
        diff = "+++ b/" + f + "\n+fun doThing() { }\n"
        self.assertEqual(self.tier([f], diff), 0)


if __name__ == "__main__":
    unittest.main()