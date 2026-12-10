#!/usr/bin/env python3
"""Deterministic blast-radius classifier (ENC-499, contracts/AGENTFLOW.md §2).

Tiers come only from paths (.github/agentflow.yml, read from the
trusted base ref by the CI job), exported-symbol diffs in Kotlin
sources, and submodule pins. No model judgment.

Rules (highest tier wins):
  Tier 2: harness or tier2 path match; agent_core/docgen_core pin;
          standalone golden re-record (goldens with no accompanying
          main-source change in the same diff).
  Tier 1: other submodule/included-build touch; exported-symbol
          change (added/removed non-private declaration, including
          signature continuation lines) in a main Kotlin source;
          any added @Composable.
  Tier 0: everything else (internal logic, test-only outside
          core/testing, docs).

Fail-safe: a missing/invalid/partial config or a failed git diff
emits tier 2 rather than under-classifying.

Usage:
  classify.py --config .github/agentflow.yml --base <sha> --head <sha>
  classify.py --config .github/agentflow.yml --base <ref> --working-tree
    (working-tree mode collects tracked + untracked changes against
    base and builds the Kotlin diff internally; scripts/gland,
    ENC-503, is its caller.)
Output: stdout lines `tier=N`, `reason=...`; also appends `tier=N`
to $GITHUB_OUTPUT when set. Exit 0 on any classification (including
fail-safe tier 2).
"""

import argparse
import fnmatch
import os
import re
import subprocess
import sys

ZERO_SHA = "0" * 40
EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"
REQUIRED_KEYS = (
    "harness_paths",
    "tier2_paths",
    "golden_paths",
    "submodule_tier2_paths",
    "submodule_paths",
)

_MODS = (
    "public|private|internal|protected|open|abstract|final|data|sealed|"
    "enum|annotation|value|external|inline|suspend|operator|infix|const|"
    "lateinit|override|inner"
)
DECL_RE = re.compile(
    r"^[ ]{0,16}(?P<mods>(?:(?:" + _MODS + r")\s+)*)"
    r"(?:class|interface|object|val|var|typealias)\s+([A-Za-z_]\w*)"
)
FUN_RE = re.compile(
    r"^[ ]{0,16}(?P<mods>(?:(?:" + _MODS + r")\s+)*)"
    r"fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?,\[\]\s]+?\.\s*)?([A-Za-z_]\w*)"
)
DIFF_GIT_RE = re.compile(r"^diff --git a/(.*) b/(.*)$")


def parse_config(text):
    """Parse the agentflow.yml subset: `key:` + list items (quoted,
    single-quoted, bare, trailing comments, or inline [a, b] lists).
    Raises ValueError on a line under a list key that cannot be parsed.
    """
    config = {}
    current = None
    for lineno, raw in enumerate(text.splitlines(), 1):
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        item = re.match(
            r"^-\s+(?:\"([^\"]*)\"|'([^']*)'|(\S+))(?:\s+#.*)?\s*$", stripped)
        if item:
            if current is None:
                raise ValueError(f"line {lineno}: list item outside a key")
            value = next(g for g in item.groups() if g is not None)
            config[current].append(value)
            continue
        inline = re.match(r"^([A-Za-z0-9_]+):\s*\[(.*)\]\s*(?:#.*)?$", stripped)
        if inline:
            current = inline.group(1)
            values = []
            for m in re.finditer(r"\"([^\"]*)\"|'([^']*)'|([^,\s]+)", inline.group(2)):
                values.append(next(g for g in m.groups() if g is not None))
            config[current] = values
            continue
        key = re.match(r"^([A-Za-z0-9_]+):\s*(?:#.*)?$", stripped)
        if key:
            current = key.group(1)
            config[current] = []
            continue
        scalar = re.match(r"^([A-Za-z0-9_]+):\s*\S+", stripped)
        if scalar:
            current = None
            config.setdefault(scalar.group(1), [])
            continue
        if current is not None:
            raise ValueError(f"line {lineno}: cannot parse under {current}: {raw!r}")
    return config


def validate_config(config):
    missing = [k for k in REQUIRED_KEYS if not config.get(k)]
    if missing:
        raise ValueError(f"config missing/empty required keys: {missing}")


def _matches(path, patterns):
    return any(fnmatch.fnmatch(path, pat) for pat in patterns)


def _under(path, prefixes):
    return any(
        path == prefix.rstrip("/") or path.startswith(prefix.rstrip("/") + "/")
        for prefix in prefixes
    )


def _decl_header(body):
    """(is_header, is_private) for a diff content line (prefix stripped)."""
    m = FUN_RE.match(body) or DECL_RE.match(body)
    if not m:
        return False, False
    mods = (m.group("mods") or "").split()
    return True, "private" in mods


def exported_changes(diff_text):
    """Return (files_with_exported_change, files_with_new_composable).

    Tracks declaration headers (changed or context) so signature
    continuation lines count, attributes deletions via the
    `diff --git` header, and stops at the opening brace of a body.
    """
    exported_files = set()
    composable_files = set()
    current_file = None
    in_signature = False
    for line in diff_text.splitlines():
        if line.startswith("diff --git "):
            m = DIFF_GIT_RE.match(line)
            if m:
                current_file = m.group(2)  # b-path; deletions handled below
                if line.endswith("+++ /dev/null") or m.group(2) == "/dev/null":
                    current_file = m.group(1)
            in_signature = False
            continue
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            in_signature = False
            continue
        if line.startswith("+++ /dev/null"):
            continue  # current_file holds the a-path from diff --git
        if line.startswith("@@"):
            in_signature = False
            continue
        if current_file is None or current_file == "/dev/null":
            continue
        if "/src/test/" in current_file or "/src/androidTest/" in current_file:
            continue
        if not current_file.endswith(".kt"):
            continue
        if "screenshotTest" in current_file:
            continue
        if not line or line[0] not in "+- ":
            continue
        body = line[1:]
        if line.startswith("+") and "@Composable" in line:
            composable_files.add(current_file)
        is_header, is_private = _decl_header(body)
        changed = line[0] in "+-"
        if is_header:
            in_signature = not is_private
            if changed and not is_private:
                exported_files.add(current_file)
        elif in_signature and changed:
            exported_files.add(current_file)
        if in_signature and body.rstrip().endswith("{"):
            in_signature = False
    return exported_files, composable_files


def parse_diff_statuses(diff_text):
    """{path: 'A'|'M'|'D'|'R'} from a unified diff.

    Sections come from `diff --git a/<old> b/<new>` headers;
    `new file mode` marks additions and `deleted file mode`
    deletions. A `+++ b/<path>` header with no preceding
    diff --git header is a fabricated added-file block (gland's
    working-tree untracked synthesis) and counts as 'A'. Files
    with no status information default to 'M' at call sites.
    """
    statuses = {}
    current = None
    for line in diff_text.splitlines():
        m = DIFF_GIT_RE.match(line)
        if m:
            current = m.group(2)
            statuses[current] = "M"
            continue
        if line.startswith("new file mode"):
            if current:
                statuses[current] = "A"
            continue
        if line.startswith("deleted file mode"):
            if current:
                statuses[current] = "D"
            continue
        if line.startswith(("rename from ", "rename to ")):
            if current:
                statuses[current] = "R"
            continue
        if line.startswith("+++ b/"):
            path = line[6:].strip()
            if path not in statuses:
                statuses[path] = "A"
                current = path
            continue
        if line.startswith("+++ /dev/null"):
            continue
    return statuses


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
    harness_exempt = config.get("harness_exempt_paths", [])
    tier2 = config.get("tier2_paths", [])
    goldens = config.get("golden_paths", [])
    sub_tier2 = config.get("submodule_tier2_paths", [])
    submodules = config.get("submodule_paths", [])

    golden_files = [f for f in files if _matches(f, goldens)]
    # Accompanying source means main-source Kotlin only: test or
    # screenshot-test touches must not defeat standalone-golden Tier 2.
    source_files = [
        f for f in files
        if f.endswith(".kt") and "/src/main/" in f and not _matches(f, goldens)
    ]
    statuses = parse_diff_statuses(diff_text)
    for f in files:
        # Status-aware core/testing exception (ENC-531): purely
        # additive changes (new fake files) are not harness Tier 2;
        # they classify by the normal exported-symbol rules below.
        # Modifications/deletions of existing fixtures stay Tier 2.
        is_testing_add = (
            f.startswith("core/support/testing/") and statuses.get(f) == "A")
        # Harness-exempt exact paths from the data file (ENC-587):
        # contracts/AGENTFLOW.md itself is not harness Tier 2, so
        # amendments to the landing contract classify like any
        # other change (typically Tier 0 for a wording/process
        # amendment); every other contracts/** path stays Tier 2.
        is_harness_exempt = _matches(f, harness_exempt)
        if _matches(f, harness) and not is_testing_add and not is_harness_exempt:
            bump(2, f"harness path: {f}")
        elif _matches(f, tier2):
            bump(2, f"tier2 path: {f}")
        if _under(f, sub_tier2):
            bump(2, f"tier2 submodule pin: {f}")
        elif _under(f, submodules):
            bump(1, f"submodule/included-build touch: {f}")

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


def working_tree_changes(repo, base):
    # (files, kt_diff) for working tree (incl. untracked) vs base.
    # Used by scripts/gland to classify pending changes before
    # it commits them. Untracked .kt files are appended as
    # synthetic added files.
    files = set()
    out = subprocess.run(["git", "-C", repo, "diff", "--name-only", base],
                         capture_output=True, text=True, check=True).stdout
    files.update(ln.strip() for ln in out.splitlines() if ln.strip())
    ahead = subprocess.run(
        ["git", "-C", repo, "diff", "--name-only", f"{base}..HEAD"],
        capture_output=True, text=True, check=False).stdout
    files.update(ln.strip() for ln in ahead.splitlines() if ln.strip())
    untracked = subprocess.run(
        ["git", "-C", repo, "ls-files", "--others", "--exclude-standard"],
        capture_output=True, text=True, check=True).stdout.splitlines()
    untracked = [ln.strip() for ln in untracked if ln.strip()]
    files.update(untracked)
    patch = subprocess.run(
        ["git", "-C", repo, "diff", base, "--", "*.kt"],
        capture_output=True, text=True, check=True).stdout
    for rel in untracked:
        if rel.endswith(".kt"):
            full = os.path.join(repo, rel)
            if os.path.isfile(full):
                with open(full, encoding="utf-8", errors="replace") as fh:
                    patch += "+++ b/" + rel + chr(10)
                    patch += "".join("+" + ln + chr(10) for ln in fh)
    return sorted(files), patch


def git_diff(repo, base, head):
    if not base or base == ZERO_SHA:
        try:
            base = subprocess.run(
                ["git", "-C", repo, "rev-parse", f"{head}~1"],
                capture_output=True, text=True, check=True,
            ).stdout.strip()
        except subprocess.CalledProcessError:
            base = EMPTY_TREE  # root commit: diff against the empty tree
    names = subprocess.run(
        ["git", "-C", repo, "diff", "--name-only", base, head],
        capture_output=True, text=True, check=True,
    ).stdout.splitlines()
    diff = subprocess.run(
        ["git", "-C", repo, "diff", base, head, "--", "*.kt"],
        capture_output=True, text=True, check=True,
    ).stdout
    return [n.strip() for n in names if n.strip()], diff


def _emit(tier, reasons):
    print(f"tier={tier}")
    for reason in reasons:
        print(f"reason={reason}")
    github_output = os.environ.get("GITHUB_OUTPUT")
    if github_output:
        with open(github_output, "a", encoding="utf-8") as fh:
            fh.write(f"tier={tier}\n")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", default=".github/agentflow.yml")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--base", default="")
    parser.add_argument("--head", default="HEAD")
    parser.add_argument("--working-tree", action="store_true",
                        help="classify working-tree changes (incl. untracked) against --base")
    args = parser.parse_args(argv)

    try:
        if not os.path.exists(args.config):
            raise ValueError(f"config not found: {args.config}")
        with open(args.config, encoding="utf-8") as fh:
            config = parse_config(fh.read())
        validate_config(config)
        if args.working_tree:
            files, diff_text = working_tree_changes(args.repo, args.base or "origin/main")
        else:
            files, diff_text = git_diff(args.repo, args.base, args.head)
        tier, reasons = classify(files, diff_text, config)
    except Exception as exc:  # fail safe: never under-classify on error
        tier, reasons = 2, [f"fail-safe tier 2: {exc}"]
    _emit(tier, reasons)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())