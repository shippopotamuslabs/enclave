#!/usr/bin/env python3
"""Stdlib unittest for security_catalog_scan.py. Run:
    python3 .github/scripts/test_security_catalog_scan.py
(Wired into CI by the script-tests job in security-dependencies.yml.)
Offline: the OSV transport is a stub opener.
"""

import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import security_catalog_scan as cat

SAMPLE_CATALOG = {
    "versions": {"hilt": "2.57", "junit": "5.11.0"},
    "libraries": {
        "hilt-android": {"group": "com.google.dagger", "name": "hilt-android",
                         "version": {"ref": "hilt"}},
        "junit-jupiter": {"module": "org.junit.jupiter:junit-jupiter",
                          "version": {"ref": "junit"}},
        "customview": {"group": "androidx.customview", "name": "customview-poolingcontainer",
                       "version": "1.1.0"},
        "compose-ui": {"group": "androidx.compose.ui", "name": "ui-tooling"},
        "launcher": {"module": "org.junit.platform:junit-platform-launcher"},
        "weird": "not-a-table",
        "string-lib": "org.example:string-lib:1.2.3",
        "string-noversion": "org.example:nover",
    },
    "plugins": {
        "android-application": {"id": "com.android.application", "version": "9.5.3"},
        "hilt": {"id": "com.google.dagger.hilt.android", "version": "2.61"},
    },
}


def stub_opener_factory(hits_by_coord):
    def opener(url, payload):
        results = []
        for q in payload["queries"]:
            coord = q["package"]["name"]
            ids = hits_by_coord.get(coord, [])
            results.append({"vulns": [{"id": i} for i in ids]})
        return {"results": results}
    return opener


class BuildQueriesTest(unittest.TestCase):
    def test_shapes(self):
        queries, skipped, libraries = cat.build_queries(SAMPLE_CATALOG)
        self.assertEqual(len(libraries), 8)
        by_name = {q["package"]["name"]: q["version"] for q in queries}
        self.assertEqual(by_name, {
            "com.google.dagger:hilt-android": "2.57",
            "org.junit.jupiter:junit-jupiter": "5.11.0",
            "androidx.customview:customview-poolingcontainer": "1.1.0",
            "org.example:string-lib": "1.2.3",
        })
        self.assertTrue(all(q["package"]["ecosystem"] == "Maven" for q in queries))
        skipped_text = "\n".join(skipped)
        self.assertIn("compose-ui", skipped_text)
        self.assertIn("launcher", skipped_text)
        self.assertIn("weird", skipped_text)
        # String form without version: accurate reason, not queried.
        self.assertIn("string-noversion (string form without version", skipped_text)
        # Every [plugins] entry named in skipped, never silent.
        self.assertIn("plugin:android-application", skipped_text)
        self.assertIn("plugin:hilt", skipped_text)
        self.assertEqual(sum(1 for s in skipped if s.startswith("plugin:")), 2)

    def test_fetch_affected_counts_instances(self):
        queries, _, _ = cat.build_queries(SAMPLE_CATALOG)
        opener = stub_opener_factory({"com.google.dagger:hilt-android": ["GHSA-1", "GHSA-2"]})
        instances, affected = cat.fetch_affected(queries, opener)
        self.assertEqual(instances, 2)
        self.assertEqual(affected, [("com.google.dagger:hilt-android", "2.57", ["GHSA-1", "GHSA-2"])])


class MainTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="seccat-test-")
        self.catalog_path = os.path.join(self.tmp, "libs.versions.toml")
        with open(self.catalog_path, "w") as fh:
            fh.write(
                "[versions]\nhilt = \"2.57\"\n"
                "[libraries]\n"
                "hilt-android = { group = \"com.google.dagger\", name = \"hilt-android\", version.ref = \"hilt\" }\n"
                "compose-ui = { group = \"androidx.compose.ui\", name = \"ui-tooling\" }\n"
                "[plugins]\n"
                "hilt = { id = \"com.google.dagger.hilt.android\", version.ref = \"hilt\" }\n"
            )
        self.summary = os.path.join(self.tmp, "summary.md")
        self.output = os.path.join(self.tmp, "output")
        open(self.summary, "w").close()
        open(self.output, "w").close()

    def run_main(self, opener):
        env = {"GITHUB_STEP_SUMMARY": self.summary, "GITHUB_OUTPUT": self.output,
               "GITHUB_EVENT_NAME": "schedule", "GITHUB_SHA": "abc"}
        with mock.patch.dict(os.environ, env, clear=False):
            return cat.main(["--catalog", self.catalog_path], opener=opener)

    def test_clean_run_zero(self):
        code = self.run_main(stub_opener_factory({}))
        self.assertEqual(code, 0)
        out = open(self.output).read()
        self.assertIn("findings_total=0", out)
        self.assertIn("exec_failed=false", out)
        self.assertIn("(no Gradle catalog advisories)", out)
        summary = open(self.summary).read()
        self.assertIn("| Queried against OSV (Maven) | 1 |", summary)
        # 1 versionless library + 1 named [plugins] entry.
        self.assertIn("| Skipped (no declared version) | 2 |", summary)
        self.assertIn("plugin:hilt", summary)

    def test_findings_run(self):
        opener = stub_opener_factory({"com.google.dagger:hilt-android": ["GHSA-9"]})
        code = self.run_main(opener)
        self.assertEqual(code, 0)
        self.assertIn("findings_total=1", open(self.output).read())
        self.assertIn("GHSA-9", open(self.output).read())

    def test_retry_recovers_and_persistent_failure_raises(self):
        import io, json as _json

        class FakeResp(io.BytesIO):
            def __enter__(self):
                return self
            def __exit__(self, *a):
                return False

        attempts = {"n": 0}
        def flaky_open(req, timeout=None):
            attempts["n"] += 1
            if attempts["n"] < 3:
                raise OSError("blip")
            return FakeResp(_json.dumps({"results": []}).encode())

        sleeps = []
        result = cat._urlopen_opener("https://example.invalid/q", {"queries": []},
                                     _open=flaky_open, _sleep=sleeps.append)
        self.assertEqual(result, {"results": []})
        self.assertEqual(attempts["n"], 3)
        self.assertEqual(len(sleeps), 2)

        def dead_open(req, timeout=None):
            raise OSError("down")
        with self.assertRaises(OSError):
            cat._urlopen_opener("https://example.invalid/q", {"queries": []},
                                _open=dead_open, _sleep=lambda s: None)

    def test_transport_failure_is_execution_failure(self):
        def boom(url, payload):
            raise OSError("network down")
        code = self.run_main(boom)
        self.assertEqual(code, 1)
        self.assertIn("exec_failed=true", open(self.output).read())
        self.assertIn("EXECUTION FAILURE", open(self.summary).read())


if __name__ == "__main__":
    unittest.main()
