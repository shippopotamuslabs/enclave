#!/usr/bin/env python3
"""Stdlib unittest for cpd_baseline.py. Run:
    python3 .github/scripts/test_cpd_baseline.py
(Wired into CI by the cpd job in ci.yml, ENC-1057.)
"""

import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cpd_baseline as cb

FRAGMENT = "fun a() {\n    val x = 1\n    return x\n}\n"


def report_xml(*dups):
    body = "".join(
        '<duplication lines="4" tokens="70">'
        f'<file path="/repo/{path}" line="1" endline="4"/>'
        f"<codefragment>{text}</codefragment>"
        "</duplication>"
        for path, text in dups
    )
    return (
        '<pmd-cpd xmlns="https://pmd-code.org/schema/cpd-report">'
        f"{body}</pmd-cpd>"
    )


def parse(text, repo_root="/repo"):
    with tempfile.NamedTemporaryFile(
        "w", suffix=".xml", delete=False
    ) as fh:
        fh.write(report_xml(*text))
        name = fh.name
    try:
        return cb.parse_report(name, repo_root)
    finally:
        os.unlink(name)


class SignatureTest(unittest.TestCase):
    def test_whitespace_and_line_shift_do_not_change_signature(self):
        shifted = "\n\n   fun a() { val x = 1\n\n return x   }\n"
        self.assertEqual(cb.signature_for(FRAGMENT), cb.signature_for(shifted))

    def test_content_change_changes_signature(self):
        changed = FRAGMENT.replace("val x = 1", "val x = 2")
        self.assertNotEqual(cb.signature_for(FRAGMENT), cb.signature_for(changed))


class GateTest(unittest.TestCase):
    def test_baselined_clone_passes(self):
        entries = parse([("A.kt", FRAGMENT), ("B.kt", FRAGMENT)])
        self.assertEqual(cb.find_new(entries, set(entries)), [])

    def test_new_clone_is_reported(self):
        entries = parse([("A.kt", FRAGMENT), ("B.kt", FRAGMENT)])
        baseline = {cb.signature_for("unrelated clone text")}
        self.assertEqual(list(entries), cb.find_new(entries, baseline))

    def test_paths_are_repo_relative(self):
        entries = parse([("feature/A.kt", FRAGMENT), ("feature/B.kt", FRAGMENT)])
        (entry,) = entries.values()
        self.assertEqual(entry["paths"], {"feature/A.kt", "feature/B.kt"})

    def test_write_then_load_roundtrip(self):
        entries = parse([("A.kt", FRAGMENT), ("B.kt", FRAGMENT)])
        with tempfile.TemporaryDirectory() as td:
            path = os.path.join(td, "baseline.txt")
            cb.write_baseline(path, entries)
            self.assertEqual(cb.load_baseline(path), set(entries))

    def test_malformed_baseline_line_rejected(self):
        with tempfile.NamedTemporaryFile("w", delete=False) as fh:
            fh.write("not-a-signature tokens=70\n")
            name = fh.name
        try:
            with self.assertRaises(ValueError):
                cb.load_baseline(name)
        finally:
            os.unlink(name)


if __name__ == "__main__":
    unittest.main()
