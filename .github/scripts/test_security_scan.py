#!/usr/bin/env python3
"""Stdlib unittest for security_scan.py. Run:
    python3 .github/scripts/test_security_scan.py
(Wired into CI by the script-tests job in security-dependencies.yml.)

Stub scanner executables (a fake `cargo` on PATH, a fake osv-scanner
binary path) emit canned JSON with controllable exit codes, so the
full loop — missing-file, exit-code, parse, output emission — runs
offline against temp dirs.
"""

import json
import os
import stat
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import security_scan as ss

CARGO_JSON = {
    "lockfile": {"dependency-count": 906},
    "vulnerabilities": {
        "count": 2,
        "list": [
            {"advisory": {"id": "RUSTSEC-2026-0001"},
             "package": {"name": "calamine", "version": "0.26.1"}},
            {"advisory": {"id": "RUSTSEC-2026-0002"},
             "package": {"name": "zip", "version": "2.2.0"}},
        ],
    },
    "warnings": {"unmaintained": [{"package": {"name": "x"}}], "unsound": [], "yanked": []},
}
CARGO_CLEAN_JSON = {
    "lockfile": {"dependency-count": 3},
    "vulnerabilities": {"count": 0, "list": []},
    "warnings": {},
}
OSV_FINDINGS_JSON = {
    "results": [{
        "source": {"path": "functions/package-lock.json"},
        "packages": [{
            "package": {"name": "ws", "version": "8.17.0", "ecosystem": "npm"},
            "vulnerabilities": [{"id": "GHSA-abc"}],
        }],
    }],
}
OSV_CLEAN_JSON = {"results": []}


def _write_executable(path, body):
    with open(path, "w") as fh:
        fh.write("#!/usr/bin/env python3\n" + body)
    os.chmod(path, os.stat(path).st_mode | stat.S_IEXEC)


CARGO_STUB = """
import os, sys
if os.environ.get("STUB_STDERR"):
    sys.stderr.write(os.environ["STUB_STDERR"])
fixture = os.environ.get("STUB_JSON")
if fixture:
    with open(fixture, "rb") as fh:
        sys.stdout.buffer.write(fh.read())
sys.exit(int(os.environ.get("STUB_EXIT", "0")))
"""

OSV_STUB = """
import os, sys
out = next(a.split("=", 1)[1] for a in sys.argv[1:] if a.startswith("--output-file="))
fixture = os.environ.get("STUB_JSON")
if fixture:
    with open(fixture, "rb") as src, open(out, "wb") as dst:
        dst.write(src.read())
if os.environ.get("STUB_LOG"):
    sys.stdout.write(os.environ["STUB_LOG"])
sys.exit(int(os.environ.get("STUB_EXIT", "0")))
"""


class ScanTestBase(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="secscan-test-")
        self.workdir = os.path.join(self.tmp, "work")
        self.outdir = os.path.join(self.tmp, "out")
        os.makedirs(self.workdir)
        os.makedirs(self.outdir)
        self.bindir = os.path.join(self.tmp, "bin")
        os.makedirs(self.bindir)
        _write_executable(os.path.join(self.bindir, "cargo"), CARGO_STUB)
        self.osv_bin = os.path.join(self.bindir, "osv-scanner")
        _write_executable(self.osv_bin, OSV_STUB)
        self.output_file = os.path.join(self.tmp, "github-output")
        self.summary_file = os.path.join(self.tmp, "github-summary")
        open(self.output_file, "w").close()
        open(self.summary_file, "w").close()
        self._prev_cwd = os.getcwd()
        os.chdir(self.workdir)

    def tearDown(self):
        os.chdir(self._prev_cwd)

    def write_file(self, relpath, content):
        full = os.path.join(self.workdir, relpath)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        mode = "wb" if isinstance(content, bytes) else "w"
        with open(full, mode) as fh:
            fh.write(content)
        return full

    def fixture(self, name, data):
        path = os.path.join(self.tmp, name)
        text = data if isinstance(data, str) else json.dumps(data)
        with open(path, "w") as fh:
            fh.write(text)
        return path

    def run_main(self, argv, stub_env):
        env = {
            "PATH": self.bindir + os.pathsep + os.environ.get("PATH", ""),
            "GITHUB_OUTPUT": self.output_file,
            "GITHUB_STEP_SUMMARY": self.summary_file,
            "GITHUB_EVENT_NAME": "pull_request",
            "GITHUB_SHA": "testsha",
            "CARGO_AUDIT_VERSION": "0.23.0",
            "OSV_SCANNER_VERSION": "v2.8.1",
        }
        env.update(stub_env)
        with mock.patch.dict(os.environ, env, clear=False):
            with open(self.output_file, "a"):
                pass
            code = ss.main(argv + ["--out-dir", self.outdir])
        return code

    def outputs(self):
        with open(self.output_file) as fh:
            return fh.read()

    def summary(self):
        with open(self.summary_file) as fh:
            return fh.read()


class CargoScanTest(ScanTestBase):
    def test_findings_exit1_counts_and_outputs(self):
        self.write_file("Cargo.lock", "lock")
        fixture = self.fixture("audit.json", CARGO_JSON)
        code = self.run_main(["cargo", "--target", "Cargo.lock"],
                             {"STUB_EXIT": "1", "STUB_JSON": fixture})
        self.assertEqual(code, 0)  # findings never fail the scan step
        out = self.outputs()
        self.assertIn("findings_total=2", out)
        self.assertIn("exec_failed=false", out)
        self.assertIn("RUSTSEC-2026-0001", out)
        self.assertIn("| Cargo.lock | 906 | 2 | 1 | 0 | 0 |", self.summary())
        self.assertIn("**Total advisory instances (crates.io): 2**", self.summary())

    def test_clean_exit0_zero_reported(self):
        self.write_file("Cargo.lock", "lock")
        fixture = self.fixture("audit.json", CARGO_CLEAN_JSON)
        code = self.run_main(["cargo", "--target", "Cargo.lock"],
                             {"STUB_EXIT": "0", "STUB_JSON": fixture})
        self.assertEqual(code, 0)
        self.assertIn("findings_total=0", self.outputs())
        self.assertIn("(no crates.io advisories)", self.outputs())

    def test_exec_failure_exit7_red(self):
        self.write_file("Cargo.lock", "lock")
        code = self.run_main(["cargo", "--target", "Cargo.lock"],
                             {"STUB_EXIT": "7", "STUB_STDERR": "boom"})
        self.assertEqual(code, 1)
        self.assertIn("exec_failed=true", self.outputs())
        self.assertIn("EXEC-FAILED (exit 7)", self.summary())

    def test_missing_lockfile_is_exec_failure(self):
        code = self.run_main(["cargo", "--target", "nope/Cargo.lock"], {})
        self.assertEqual(code, 1)
        self.assertIn("MISSING", self.summary())
        self.assertIn("exec_failed=true", self.outputs())

    def test_unparseable_json_fails_closed(self):
        self.write_file("Cargo.lock", "lock")
        fixture = self.fixture("bad.json", "not json at all")
        code = self.run_main(["cargo", "--target", "Cargo.lock"],
                             {"STUB_EXIT": "1", "STUB_JSON": fixture})
        self.assertEqual(code, 1)
        self.assertIn("UNPARSEABLE", self.summary())
        self.assertIn("findings_total=0", self.outputs())


class OsvScanTest(ScanTestBase):
    def test_findings_and_log_ingestion_proof(self):
        self.write_file("functions/package-lock.json", "{}")
        fixture = self.fixture("osv.json", OSV_FINDINGS_JSON)
        code = self.run_main(
            ["osv", "--osv-bin", self.osv_bin, "--target", "functions/package-lock.json"],
            {"STUB_EXIT": "1", "STUB_JSON": fixture,
             "STUB_LOG": "Scanned x file and found 1105 packages\n"})
        self.assertEqual(code, 0)
        self.assertIn("findings_total=1", self.outputs())
        self.assertIn("GHSA-abc", self.outputs())
        self.assertIn(
            "| functions/package-lock.json | 1105 | 1 | 1 | 1 |", self.summary())

    def test_clean_zero(self):
        self.write_file("relay/package-lock.json", "{}")
        fixture = self.fixture("osv.json", OSV_CLEAN_JSON)
        code = self.run_main(
            ["osv", "--osv-bin", self.osv_bin, "--target", "relay/package-lock.json"],
            {"STUB_EXIT": "0", "STUB_JSON": fixture,
             "STUB_LOG": "found 244 packages\n"})
        self.assertEqual(code, 0)
        self.assertIn("findings_total=0", self.outputs())
        self.assertIn("(no OSV lockfile advisories)", self.outputs())

    def test_missing_target_exec_failure(self):
        code = self.run_main(
            ["osv", "--osv-bin", self.osv_bin, "--target", "gone/package-lock.json"], {})
        self.assertEqual(code, 1)
        self.assertIn("MISSING", self.summary())


class ParserUnitTest(ScanTestBase):
    def test_cargo_parser_missing_count_raises(self):
        path = self.fixture("x.json", {"vulnerabilities": {}})
        with self.assertRaises(ss.ParseError):
            ss.parse_cargo_audit("Cargo.lock", path, os.path.join(self.tmp, "adv.md"))

    def test_osv_parser_log_fallback_question_mark(self):
        path = self.fixture("y.json", OSV_CLEAN_JSON)
        row, count = ss.parse_osv_lockfile(
            "relay/package-lock.json", path,
            os.path.join(self.tmp, "adv.md"), os.path.join(self.tmp, "no-log"))
        self.assertEqual(count, 0)
        self.assertIn("| ? |", row)

    def test_osv_parser_subtracts_filtered_unscannable(self):
        path = self.fixture("z.json", OSV_CLEAN_JSON)
        log = self.fixture("z.log",
                           "found 4 packages\n"
                           "Filtered 2 local/unscannable package/s from the scan.\n")
        row, count = ss.parse_osv_lockfile(
            "scripts/requirements-chat-title.txt", path,
            os.path.join(self.tmp, "adv.md"), log)
        self.assertEqual(count, 0)
        # 4 found - 2 filtered = 2 actually scanned (no PyPI overstatement).
        self.assertIn("| 2 | 0 | 0 | 0 |", row)

    def test_gradle_lockfile_discovery_excludes_third_party(self):
        self.write_file("sub/app.lockfile", "")
        self.write_file("third_party/skip.lockfile", "")
        self.write_file("other.txt", "")
        self.assertEqual(ss._gradle_lockfiles(), ["sub/app.lockfile"])


if __name__ == "__main__":
    unittest.main()
