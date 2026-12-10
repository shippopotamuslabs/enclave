#!/usr/bin/env python3
"""Deterministic blast-radius classifier (ENC-499, contracts/AGENTFLOW.md §2).

Tiers come only from paths (.github/agentflow.yml), exported-symbol
diffs in Kotlin sources, and submodule pins. No model judgment.

Rules (highest tier wins):
  Tier 2: harness or tier2 path match; agent_core/docgen_core pin;
          standalone golden re-record (goldens with no accompanying
          Kotlin source change in the same diff).
  Tier 1: other submodule/included-build touch; exported-symbol
          change (added/removed non-private declaration) in a main
          Kotlin source; any added @Composable.
  Tier 0: everything else (internal logic, test-only outside
          core/testing, docs).

A missing config fails safe to Tier 2 rather than under-classifying.

Usage:
  classify.py --config .github/agentflow.yml --base <sha> --head <sha>
  classify.py --config FILE --files-from LIST --diff-from PATCH
Output: stdout lines `tier=N`, `reason=...`; also appends `tier=N`
to $GITHUB_OUTPUT when set. Exit 0 on a successful classification.
"""

import argparse
import fnmatch
import os
import re
import subprocess
import sys

ZERO_SHA = "0" * 40

EXPORTED_RE = re.compile(
    r"^[+-][ ]{0,4}"
    r"(?:@\w+(?:\([^)]*\))?\s+)*"
    r"(?P<vis>public\s+|internal\s+|protected\s+)?"
    r"(?:open\s+|abstract\s+|final\s+|data\s+|sealed\s+|enum\s+|"
    r"annotation\s+|value\s+|external\s+|inline\s+|suspend\s+)*"
    r"(class|interface|object|fun|val|var|typealias)\s+([A-Za-z_]\w*)"
)


def parse_config(text):
    """Parse the agentflow.yml subset: `key:` then `- "pattern"` lines."""
    config = {}
    current = None
    for raw in text.splitlines():
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        item = re.match(r'^-\s+"?([^"]+?)"?\s*$', stripped)
        key = re.match(r"^([A-Za-z0-9_]+):\s*(.*)$", stripped)
        if item and current is not None:
            config[current].append(item.group(1))
        elif key and not stripped.startswith("-"):
            current = key.group(1)
            config[current] = []
        # scalar keys (version:) are ignored
    return config


def _matches(path, patterns):
    return any(fnmatch.fnmatch(path, pat) for pat in patterns)


def _under(path, prefixes):
    return any(
        path == prefix.rstrip("/") or path.startswith(prefix.rstrip("/") + "/")
        for prefix in prefixes
    )


def exported_changes(diff_text):
    """Return (files_with_exported_change, files_with_new_composable)."""
    exported_files = set()
    composable_files = set()
    current_file = None
    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            continue
        if current_file is None or current_file == "/dev/null":
            continue
        if "/src/test/" in current_file or "/src/androidTest/" in current_file:
            continue
        if not current_file.endswith(".kt"):
            continue
        if "screenshotTest" in current_file:
            continue
        if line.startswith("+") and not line.startswith("+++"):
            if "@Composable" in line:
                composable_files.add(current_file)
        match = EXPORTED_RE.match(line)
        if match and "private" not in line.split(match.group(2))[0]:
            exported_files.add(current_file)
    return exported_files, composable_files


def classify(files, diff_text, config):
    """Return (tier:int, reasons:list[str])."""
    tier = 0
    reasons = []

    def bump(level, reason):
        nonlocal tier
        if reason not in reasons:
            reasons.append(reason)
        tier = max(tier, level)

    harness = config.get("harness_paths", [])
    tier2 = config.get("tier2_paths", [])
    goldens = config.get("golden_paths", [])
    sub_tier2 = config.get("submodule_tier2_paths", [])
    submodules = config.get("submodule_paths", [])

    golden_files = [f for f in files if _matches(f, goldens)]
    source_files = [
        f for f in files
        if f.endswith(".kt") and f not in golden_files
        and not _matches(f, goldens)
    ]
    for f in files:
        if _matches(f, harness):
            bump(2, f"harness path: {f}")
        elif _matches(f, tier2):
            bump(2, f"tier2 path: {f}")
        if _under(f, sub_tier2):
            bump(2, f"tier2 submodule pin: {f}")
        elif _under(f, submodules):
            bump(1, f"submodule/included-build touch: {f}")

    # Goldens refinement: standalone re-record is Tier 2; goldens with
    # their UI source inherit that change's tier (no bump here).
    if golden_files and not source_files:
        bump(2, f"standalone golden re-record: {golden_files[0]}")

    exported_files, composable_files = exported_changes(diff_text)
    for f in sorted(exported_files):
        bump(1, f"exported-symbol change: {f}")
    for f in sorted(composable_files):
        bump(1, f"new composable: {f}")

    if not reasons:
        reasons.append("no tier-raising signals; default tier 0")
    return tier, reasons


def git_diff(repo, base, head):
    if not base or base == ZERO_SHA:
        base = subprocess.run(
            ["git", "-C", repo, "rev-parse", f"{head}~1"],
            capture_output=True, text=True, check=True,
        ).stdout.strip()
    names = subprocess.run(
        ["git", "-C", repo, "diff", "--name-only", base, head],
        capture_output=True, text=True, check=True,
    ).stdout.splitlines()
    diff = subprocess.run(
        ["git", "-C", repo, "diff", base, head, "--", "*.kt"],
        capture_output=True, text=True, check=True,
    ).stdout
    return [n.strip() for n in names if n.strip()], diff


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=".github/agentflow.yml")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--base", default="")
    parser.add_argument("--head", default="HEAD")
    parser.add_argument("--files-from", default="")
    parser.add_argument("--diff-from", default="")
    args = parser.parse_args(argv)

    if not os.path.exists(args.config):
        # Fail safe: never under-classify on missing harness data.
        tier, reasons = 2, [f"missing config {args.config}; failing safe to tier 2"]
        files = []
    else:
        with open(args.config, encoding="utf-8") as fh:
            config = parse_config(fh.read())
        if args.files_from:
            with open(args.files_from, encoding="utf-8") as fh:
                files = [ln.strip() for ln in fh if ln.strip()]
            diff_text = ""
            if args.diff_from:
                with open(args.diff_from, encoding="utf-8") as fh:
                    diff_text = fh.read()
        else:
            files, diff_text = git_diff(args.repo, args.base, args.head)
        tier, reasons = classify(files, diff_text, config)

    print(f"tier={tier}")
    for reason in reasons:
        print(f"reason={reason}")
    github_output = os.environ.get("GITHUB_OUTPUT")
    if github_output:
        with open(github_output, "a", encoding="utf-8") as fh:
            fh.write(f"tier={tier}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())