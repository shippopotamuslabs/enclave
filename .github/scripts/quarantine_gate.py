#!/usr/bin/env python3
"""Attribute CI failures to quarantine entries (ENC-502/ENC-504).

Contracts/AGENTFLOW.md sections 5-7: a post-merge failure wholly
attributed to quarantined tests neither blocks `verified`
advancement nor triggers main-red; it is reported against the
entry's fix ticket. This gate is the shared attribution logic used
by verified.yml (advance decision) and main-red.yml (skip
decision), so the two automations cannot drift apart.

Stdlib only. Reads the same JSON list as agentflow_quarantine.py.
"""

import argparse
import json
import os
import re
import sys

def load_entries(text):
    """Entries from the quarantine JSON (same format as ENC-498)."""
    doc = json.loads(text)
    entries = doc.get("quarantined") if isinstance(doc, dict) else None
    if not isinstance(entries, list):
        raise ValueError("quarantine document must contain a 'quarantined' list")
    return [e for e in entries if isinstance(e, dict) and e.get("test")] 

GRADLE_FAILED_RE = re.compile(r"^([A-Za-z_][\w.]*?(?:Test|Tests))\s*[>\s]")
KT_PATH_RE = re.compile(r"([\w./-]+\.kt):\d+\s*\|")
DOTTED_RE = re.compile(r"\b([a-z][\w]*(?:\.[a-zA-Z_][\w]*)+?(?:Test|Tests))\b")


def _class_from_kt_path(path):
    parts = path.split("/")
    if "kotlin" in parts:
        parts = parts[parts.index("kotlin") + 1:]
    name = parts[-1][:-3] if parts else ""
    return ".".join(parts[:-1] + [name]) if parts[:-1] else name


def parse_failed_classes(log_text):
    """Dotted test-class names implicated by failed-test log lines."""
    found = set()
    for line in log_text.splitlines():
        is_failure = (
            "FAILED" in line
            or "AssertionFailedError" in line
            or "failures" in line.lower()
        )
        if not is_failure:
            continue
        m = GRADLE_FAILED_RE.match(line.strip())
        if m:
            found.add(m.group(1))
        for kt in KT_PATH_RE.findall(line):
            found.add(_class_from_kt_path(kt))
        for dotted in DOTTED_RE.findall(line):
            found.add(dotted)
    return found


def quarantined_classes(entries):
    out = set()
    for entry in entries:
        test = entry["test"]
        if test.endswith(".class"):
            out.add(test[:-len(".class")].replace("/", "."))
    return out


def verdict(log_text, entries):
    failed = parse_failed_classes(log_text)
    quarantined = quarantined_classes(entries)
    attributed = failed & quarantined
    unattributed = failed - quarantined
    return {
        "failed_classes": sorted(failed),
        "quarantined_classes": sorted(attributed),
        "unattributed_classes": sorted(unattributed),
        "all_quarantined": bool(failed) and not unattributed,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--quarantine", default=".github/agentflow-quarantine.json")
    parser.add_argument("--log-file", required=True)
    parser.add_argument("--verdict-only", action="store_true",
                        help="print only true/false for all_quarantined")
    args = parser.parse_args(argv)

    entries = []
    if os.path.exists(args.quarantine):
        with open(args.quarantine, encoding="utf-8") as fh:
            entries = load_entries(fh.read())
    else:
        print(f"warning: quarantine file {args.quarantine} not found; no entries", file=sys.stderr)
    with open(args.log_file, encoding="utf-8", errors="replace") as fh:
        result = verdict(fh.read(), entries)
    if args.verdict_only:
        print("true" if result["all_quarantined"] else "false")
    else:
        print(json.dumps(result, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())