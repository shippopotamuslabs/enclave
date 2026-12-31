#!/usr/bin/env python3
"""CPD clone baseline gate (ENC-1057). Stdlib only.

Reads the PMD CPD XML report from the cpdCheck task (70-token floor)
and compares clone signatures against the checked-in baseline
(config/cpd-baseline.txt). A clone whose signature is not in the
baseline fails the gate; clones already in the baseline stay frozen
(they are drained opportunistically, never edited by hand here).

A signature is the SHA-256 of the whitespace-normalized clone text
(the report's <codefragment>), so it survives line-number shifts and
reindentation. File paths in the baseline are informational only and
never part of the signature.

Regenerate the baseline after an intentional change:

    ./gradlew cpdUpdateBaseline

Check (what CI runs):

    ./gradlew cpdBaselineCheck
"""

import argparse
import hashlib
import os
import sys
import xml.etree.ElementTree as ET

BASELINE_HEADER = """\
# CPD clone baseline (ENC-1057): clones at the 70-token floor that
# existed when the baseline gate landed. The gate fails on any clone
# whose signature is not listed here; listed clones are frozen, not
# approved style -- drain them opportunistically.
#
# Regenerate after an intentional change:  ./gradlew cpdUpdateBaseline
# Signature = SHA-256 of the clone text with whitespace collapsed,
# so line-number shifts and reindentation do not change it. The
# tokens= and path fields are informational only.
# Format: <64-hex signature>  tokens=<n>  <path> [<path> ...]
"""


def normalize_fragment(text):
    """Collapse every whitespace run to one space and strip the ends."""
    return " ".join((text or "").split())


def signature_for(text):
    return hashlib.sha256(normalize_fragment(text).encode("utf-8")).hexdigest()


def _local(tag):
    return tag.rsplit("}", 1)[-1]


def _relativize(path, repo_root):
    if repo_root:
        rel = os.path.relpath(path, repo_root)
        if not rel.startswith(".." + os.sep):
            return rel.replace(os.sep, "/")
    return path


def parse_report(report_path, repo_root=None):
    """Map signature -> {tokens, paths, preview} for every duplication."""
    tree = ET.parse(report_path)
    entries = {}
    for dup in tree.getroot().iter():
        if _local(dup.tag) != "duplication":
            continue
        fragment = None
        paths = []
        for child in dup:
            if _local(child.tag) == "codefragment":
                fragment = child.text or ""
            elif _local(child.tag) == "file":
                paths.append(_relativize(child.get("path", ""), repo_root))
        if fragment is None:
            raise ValueError(f"duplication without codefragment in {report_path}")
        sig = signature_for(fragment)
        try:
            tokens = int(dup.get("tokens", "0"))
        except ValueError:
            tokens = 0
        entry = entries.setdefault(
            sig,
            {
                "tokens": tokens,
                "paths": set(),
                "preview": normalize_fragment(fragment)[:160],
            },
        )
        entry["tokens"] = max(entry["tokens"], tokens)
        entry["paths"].update(p for p in paths if p)
    return entries


def load_baseline(baseline_path):
    """Return the set of signatures listed in a baseline file."""
    sigs = set()
    with open(baseline_path, encoding="utf-8") as fh:
        for lineno, line in enumerate(fh, 1):
            stripped = line.strip()
            if not stripped or stripped.startswith("#"):
                continue
            sig = stripped.split()[0]
            if len(sig) != 64 or any(c not in "0123456789abcdef" for c in sig):
                raise ValueError(
                    f"{baseline_path}:{lineno}: not a 64-hex signature: {sig!r}"
                )
            sigs.add(sig)
    return sigs


def format_baseline(entries):
    lines = [BASELINE_HEADER]
    for sig in sorted(entries):
        entry = entries[sig]
        paths = sorted(entry["paths"])
        for path in paths:
            if " " in path or "\t" in path:
                raise ValueError(f"path contains whitespace: {path!r}")
        suffix = ("  " + " ".join(paths)) if paths else ""
        lines.append(f"{sig}  tokens={entry['tokens']}{suffix}\n")
    return "".join(lines)


def write_baseline(baseline_path, entries):
    with open(baseline_path, "w", encoding="utf-8") as fh:
        fh.write(format_baseline(entries))


def find_new(entries, baseline_sigs):
    """Signatures present in the report but absent from the baseline."""
    return sorted(sig for sig in entries if sig not in baseline_sigs)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--report", required=True, help="CPD XML report (cpdCheck)")
    parser.add_argument("--baseline", required=True, help="baseline file path")
    parser.add_argument("--repo-root", default=os.getcwd(),
                        help="prefix stripped from report file paths (default: cwd)")
    parser.add_argument("--write", action="store_true",
                        help="rewrite the baseline from the report instead of checking")
    args = parser.parse_args(argv)

    try:
        entries = parse_report(args.report, args.repo_root)
    except (OSError, ET.ParseError, ValueError) as exc:
        print(f"cpd baseline: cannot read report {args.report}: {exc}", file=sys.stderr)
        return 2

    if args.write:
        try:
            write_baseline(args.baseline, entries)
        except (OSError, ValueError) as exc:
            print(f"cpd baseline: cannot write {args.baseline}: {exc}", file=sys.stderr)
            return 2
        print(f"cpd baseline: wrote {len(entries)} signatures to {args.baseline}")
        return 0

    try:
        baseline_sigs = load_baseline(args.baseline)
    except (OSError, ValueError) as exc:
        print(f"cpd baseline: cannot read baseline {args.baseline}: {exc}", file=sys.stderr)
        return 2

    new_sigs = find_new(entries, baseline_sigs)
    removed = len(baseline_sigs) - len(baseline_sigs & set(entries))
    if removed:
        print(f"cpd baseline: {removed} baselined clone(s) no longer present "
              "(drained clones are fine; regenerate the baseline to drop them)")
    if new_sigs:
        print(f"cpd gate FAILED: {len(new_sigs)} clone(s) at the 70-token floor "
              f"are not in {args.baseline}:", file=sys.stderr)
        for sig in new_sigs:
            entry = entries[sig]
            print(f"  {sig} tokens={entry['tokens']}", file=sys.stderr)
            for path in sorted(entry["paths"]):
                print(f"    {path}", file=sys.stderr)
            print(f"    {entry['preview']}...", file=sys.stderr)
        print("New duplication is not allowed. Refactor the clone, or, if it is "
              "intentional, regenerate the baseline with: ./gradlew cpdUpdateBaseline",
              file=sys.stderr)
        return 1
    print(f"cpd gate passed: {len(entries)} clone(s) at the 70-token floor, "
          f"all present in {args.baseline} ({len(baseline_sigs)} baselined)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
