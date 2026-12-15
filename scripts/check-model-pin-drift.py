#!/usr/bin/env python3
"""Fail when a model_config.json pin drifts from its pinned HF revision (ENC-869).

Usage:
  scripts/check-model-pin-drift.py [--config PATH] [--gemma-ts PATH] [--timeout SECONDS]
  scripts/check-model-pin-drift.py --offline-hf FIXTURE.json [--config PATH] [--gemma-ts PATH]

For every HF-sourced asset (catalog sources ``HF`` and ``HF_PROXY``; the
latter is only a gated *download* path, its metadata is public) this compares
the pinned ``sha256`` + ``sizeInBytes`` against LFS metadata at the asset's
pinned revision (``huggingFaceRevision``, an immutable HF repo commit) from
``GET https://huggingface.co/api/models/<repo>/revision/<rev>?blobs=true``
(unauthenticated; set ``HF_TOKEN`` only if a private/gated repo ever needs
it). The default branch is never consulted, so an upstream re-publish cannot
drift a pin silently. An HF asset with no revision pin, or a revision that is
not a 40-hex commit sha (i.e. its URL would resolve to a branch), is drift.
Duplicate catalog entries for the same repo file are checked once. Small
non-LFS catalog files (no LFS hash in the API response) are content-hashed
from ``/resolve/<rev>/``, capped at 64 MiB.

Server-side Gemma pin: when the catalog contains an ``HF_PROXY`` asset, this
also reads ``GEMMA_HF_REPO`` / ``GEMMA_HF_REVISION`` from
``functions/src/models/gemmaDownloadUrl.ts`` (override with ``--gemma-ts``;
default is that path relative to this script) and requires the TS revision to
equal each HF_PROXY asset's catalog ``huggingFaceRevision`` (and the TS repo
to equal the asset's ``huggingFaceModelName``). This is a local file check, so
it runs in both online and ``--offline-hf`` modes; a catalog with no HF_PROXY
asset skips it (synthetic/test catalogs keep passing). A missing TS file or
constant, conflicting duplicate constants, or any mismatch is drift (exit 1),
not an error: the pins on disk demonstrably disagree or are absent.

Exit codes, kept distinct so CI can tell drift from a broken check:
  0  every pin matches its pinned revision
  1  drift: missing/non-commit revision, a pin mismatches the pinned
     revision, or the Gemma TS pin diverges from / is missing beside an
     HF_PROXY catalog asset (reported by file name on stdout)
  2  error: network/API failure, bad config, or unknown catalog source
     (reported on stderr; the run proves nothing about drift)

--offline-hf FIXTURE.json skips the network. The fixture maps each repo id to
an HF API-style response (``{"siblings": [...]}``) or directly to that
siblings list; that entry is then taken to represent the asset's pinned
revision. A fixture entry may instead declare its revision —
``{"revision": "<sha>", "siblings": [...]}`` — in which case an asset pinning
a different revision is drift. A fixture entry may also map revision ->
response (``{"<sha>": {"siblings": [...]}}``); the asset's pinned revision
selects the entry, and a missing revision key is an error. Tests in
scripts/tests/test_check_model_pin_drift.py exercise this mode.
"""

import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

HF_API_REVISION = "https://huggingface.co/api/models/{repo}/revision/{rev}?blobs=true"
HF_SOURCES = {"HF", "HF_PROXY"}
EXIT_OK, EXIT_DRIFT, EXIT_ERROR = 0, 1, 2
COMMIT_RE = re.compile(r"^[0-9a-f]{40}$")
DEFAULT_GEMMA_TS = (
    Path(__file__).resolve().parent.parent / "functions/src/models/gemmaDownloadUrl.ts"
)
GEMMA_CONST_RE = re.compile(
    r"\bexport\s+const\s+(GEMMA_HF_REPO|GEMMA_HF_REVISION)\s*=\s*(['\"])([^'\"]+)\2\s*;"
)


class CheckError(Exception):
    """Network/API/config failure: the check itself could not complete."""


def remote_path(asset):
    parts = [p for p in (asset.get("huggingFacePath") or "").split("/") if p]
    parts.append(asset["fileName"])
    return "/".join(parts)


def collect_targets(config):
    """Unique (repo, remote_path) -> pin/revision set, plus the asset file names."""
    targets = {}
    unknown_sources = []
    for asset in config.get("assets", []):
        source = asset.get("source")
        if source not in HF_SOURCES:
            unknown_sources.append((asset.get("fileName"), source))
            continue
        repo = asset.get("huggingFaceModelName")
        if not repo or not asset.get("fileName") or not asset.get("sha256"):
            raise CheckError(f"asset missing repo/fileName/sha256: {asset.get('fileName')!r}")
        key = (repo, remote_path(asset))
        pin = (asset["sha256"].lower(), asset.get("sizeInBytes"))
        revision = (asset.get("huggingFaceRevision") or "").strip().lower() or None
        targets.setdefault(key, {"pins": set(), "revisions": set(), "fileNames": set()})
        targets[key]["pins"].add(pin)
        targets[key]["revisions"].add(revision)
        targets[key]["fileNames"].add(asset["fileName"])
    if unknown_sources:
        detail = ", ".join(f"{name} (source={src!r})" for name, src in unknown_sources)
        raise CheckError(f"unsupported catalog source(s), cannot verify: {detail}")
    return targets


def parse_gemma_ts_pins(text):
    """({name: value}, {conflicting names}) for GEMMA_HF_* string constants."""
    pins = {}
    conflicts = set()
    for name, _quote, value in GEMMA_CONST_RE.findall(text):
        normalized = value.strip()
        if name in pins and pins[name] != normalized:
            conflicts.add(name)
        pins[name] = normalized
    return pins, conflicts


def gemma_ts_drift(config, gemma_ts_path):
    """Drift lines comparing the TS Gemma pin against HF_PROXY catalog assets.

    Empty when the catalog has no HF_PROXY asset (the server-side pin does not
    apply) or when every HF_PROXY asset matches. Missing/unreadable TS file,
    missing/conflicting constants, and mismatches are drift, not errors.
    """
    proxy_assets = [
        asset for asset in config.get("assets", []) if asset.get("source") == "HF_PROXY"
    ]
    if not proxy_assets:
        return []
    try:
        text = Path(gemma_ts_path).read_text()
    except OSError as exc:
        return [
            f"DRIFT GEMMA_HF_REVISION ({gemma_ts_path}) missing/unreadable: {exc}"
        ]
    pins, conflicts = parse_gemma_ts_pins(text)
    revision = pins.get("GEMMA_HF_REVISION", "").lower() or None
    if "GEMMA_HF_REVISION" in conflicts or revision is None:
        return [
            f"DRIFT GEMMA_HF_REVISION ({gemma_ts_path}) missing or unparseable"
        ]
    repo_pin = pins.get("GEMMA_HF_REPO") or None
    if "GEMMA_HF_REPO" in conflicts or repo_pin is None:
        return [f"DRIFT GEMMA_HF_REPO ({gemma_ts_path}) missing or unparseable"]
    drift = []
    seen = set()
    for asset in proxy_assets:
        identity = (
            asset.get("fileName"),
            asset.get("huggingFaceModelName"),
            asset.get("huggingFaceRevision"),
        )
        if identity in seen:
            continue
        seen.add(identity)
        label = asset.get("fileName")
        catalog_repo = (asset.get("huggingFaceModelName") or "").strip() or None
        if catalog_repo != repo_pin:
            drift.append(
                f"DRIFT {label} GEMMA_HF_REPO={repo_pin} "
                f"catalog huggingFaceModelName={catalog_repo!r}"
            )
        catalog_revision = (
            (asset.get("huggingFaceRevision") or "").strip().lower() or None
        )
        if catalog_revision is None:
            drift.append(
                f"DRIFT {label} catalog huggingFaceRevision missing; "
                f"cannot match GEMMA_HF_REVISION={revision}"
            )
        elif catalog_revision != revision:
            drift.append(
                f"DRIFT {label} GEMMA_HF_REVISION={revision} "
                f"catalog huggingFaceRevision={catalog_revision}"
            )
    return drift


def fetch_siblings(repo, revision, timeout, retries=2, opener=None):
    url = HF_API_REVISION.format(
        repo=urllib.parse.quote(repo, safe="/"),
        rev=urllib.parse.quote(revision, safe=""),
    )
    headers = {"Accept": "application/json"}
    if os.environ.get("HF_TOKEN"):
        headers["Authorization"] = f"Bearer {os.environ['HF_TOKEN']}"
    last = None
    for attempt in range(retries + 1):
        try:
            request = urllib.request.Request(url, headers=headers)
            with (opener or urllib.request.urlopen)(request, timeout=timeout) as response:
                return json.load(response).get("siblings", [])
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            last = exc
            if attempt < retries:
                time.sleep(2**attempt)
    raise CheckError(f"HF API fetch failed for {repo}@{revision}: {last}")


def fixture_siblings(fixture, repo, revision):
    """(siblings, declared_revision_or_None) for repo at the requested revision."""
    entry = fixture.get(repo)
    if entry is None:
        raise CheckError(f"offline fixture has no entry for repo {repo}")
    if isinstance(entry, dict) and "siblings" in entry:
        declared = entry.get("revision")
        return entry["siblings"], (declared.lower() if declared else None)
    if isinstance(entry, dict):
        # Revision-keyed mapping; asset revision selects the entry.
        if revision not in entry:
            raise CheckError(f"offline fixture for repo {repo} has no entry for revision {revision}")
        nested = entry[revision]
        return (nested["siblings"] if isinstance(nested, dict) else nested), revision
    # Legacy shape: bare siblings list represents the pinned revision.
    return entry, None


def hash_remote_file(repo, revision, path, timeout, retries=2):
    """SHA-256 of a non-LFS host file's content at a revision (small files only)."""
    quoted = "/".join(urllib.parse.quote(p, safe="") for p in path.split("/"))
    url = (
        f"https://huggingface.co/{urllib.parse.quote(repo, safe='/')}"
        f"/resolve/{urllib.parse.quote(revision, safe='')}/{quoted}"
    )
    headers = {}
    if os.environ.get("HF_TOKEN"):
        headers["Authorization"] = f"Bearer {os.environ['HF_TOKEN']}"
    last = None
    for attempt in range(retries + 1):
        try:
            digest = hashlib.sha256()
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=timeout) as response:
                while chunk := response.read(1 << 20):
                    digest.update(chunk)
            return digest.hexdigest()
        except (urllib.error.URLError, TimeoutError) as exc:
            last = exc
            if attempt < retries:
                time.sleep(2**attempt)
    raise CheckError(f"content fetch failed for {repo}@{revision}:{path}: {last}")


MAX_CONTENT_HASH_BYTES = 64 << 20


def current_meta(repo, revision, path, siblings, offline, timeout):
    """(sha256, size) on the host at the pinned revision, or None when absent."""
    sibling = next((s for s in siblings if s.get("rfilename") == path), None)
    if sibling is None:
        return None
    if sibling.get("lfs"):
        return sibling["lfs"]["sha256"].lower(), sibling["lfs"]["size"]
    # Non-LFS files carry no content hash in the API; fixtures may supply one.
    if sibling.get("sha256") and sibling.get("size"):
        return sibling["sha256"].lower(), sibling["size"]
    if offline:
        raise CheckError(f"host file {repo}:{path} has no LFS sha256/size metadata and fixture supplies no sha256")
    size = sibling.get("size")
    if not size or size > MAX_CONTENT_HASH_BYTES:
        raise CheckError(f"non-LFS host file {repo}:{path} (size={size}) is too large to content-hash")
    return hash_remote_file(repo, revision, path, timeout), size


def _resolve_siblings(siblings_by_key, declared_by_key, repo, revision):
    """Accept (repo, revision)-keyed or legacy repo-keyed sibling maps."""
    if (repo, revision) in siblings_by_key:
        return siblings_by_key[(repo, revision)], declared_by_key.get((repo, revision))
    if repo in siblings_by_key:
        return siblings_by_key[repo], declared_by_key.get(repo)
    raise CheckError(f"no host metadata supplied for {repo}@{revision}")


def compare_targets(targets, siblings_by_key, offline=False, timeout=30.0, declared_by_key=None, meta_for=None):
    """Return (drift_lines, checked_count). Raises CheckError on bad host data."""
    declared_by_key = declared_by_key or {}
    drift = []
    for (repo, path), target in sorted(targets.items()):
        if len(target["pins"]) > 1:
            raise CheckError(f"conflicting pins in catalog for {repo}:{path}: {sorted(target['pins'])}")
        revisions = target["revisions"]
        if len(revisions) > 1:
            raise CheckError(f"conflicting revisions in catalog for {repo}:{path}: {sorted(str(r) for r in revisions)}")
        revision = next(iter(revisions)) if revisions else None
        label = f"{sorted(target['fileNames'])[0]} ({repo}:{path})"
        if revision is None:
            drift.append(f"DRIFT {label} missing huggingFaceRevision pin (would resolve to default branch)")
            continue
        if not COMMIT_RE.match(revision):
            drift.append(f"DRIFT {label} huggingFaceRevision {revision!r} is not an immutable commit pin")
            continue
        pin_sha, pin_size = next(iter(target["pins"]))
        if meta_for is not None:
            current = meta_for(repo, revision, path)
            declared = None
        else:
            siblings, declared = _resolve_siblings(siblings_by_key, declared_by_key, repo, revision)
            current = current_meta(repo, revision, path, siblings, offline, timeout)
        if declared is not None and declared != revision:
            drift.append(f"DRIFT {label} revision pin={revision} fixture={declared}")
            continue
        if current is None:
            drift.append(f"DRIFT {label} file missing on host at revision {revision}")
            continue
        cur_sha, cur_size = current
        problems = []
        if cur_sha != pin_sha:
            problems.append(f"sha256 pin={pin_sha} current={cur_sha}")
        if pin_size is not None and cur_size != pin_size:
            problems.append(f"sizeInBytes pin={pin_size} current={cur_size}")
        if problems:
            drift.append(f"DRIFT {label} " + "; ".join(problems))
    return drift, len(targets)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--config", default=str(Path(__file__).resolve().parent.parent / "model_config.json"))
    parser.add_argument("--offline-hf", help="fixture JSON mapping repo -> HF API response/siblings; skips network")
    parser.add_argument("--gemma-ts", default=str(DEFAULT_GEMMA_TS),
                        help="gemmaDownloadUrl.ts holding the server-side Gemma pin (default: %(default)s)")
    parser.add_argument("--timeout", type=float, default=30.0, help="per-request timeout in seconds (default 30)")
    args = parser.parse_args(argv)

    try:
        config = json.loads(Path(args.config).read_text())
        targets = collect_targets(config)
        fixture = json.loads(Path(args.offline_hf).read_text()) if args.offline_hf else None
        siblings_by_key = {}
        declared_by_key = {}
        # Only revisions that are valid commit pins need host metadata; missing
        # or non-commit revisions are reported as drift by compare_targets.
        needed = sorted({
            (repo, next(iter(t["revisions"])))
            for (repo, _), t in targets.items()
            if len(t["revisions"]) == 1
            and next(iter(t["revisions"])) is not None
            and COMMIT_RE.match(next(iter(t["revisions"])))
        })
        for repo, revision in needed:
            if fixture is not None:
                siblings, declared = fixture_siblings(fixture, repo, revision)
            else:
                siblings, declared = fetch_siblings(repo, revision, args.timeout), None
            siblings_by_key[(repo, revision)] = siblings
            declared_by_key[(repo, revision)] = declared
        drift, checked = compare_targets(
            targets, siblings_by_key, offline=fixture is not None,
            timeout=args.timeout, declared_by_key=declared_by_key)
        # Local TS-vs-catalog check: runs online and offline alike.
        drift = drift + gemma_ts_drift(config, args.gemma_ts)
    except (OSError, json.JSONDecodeError, CheckError) as exc:
        print(f"ERROR: pin-drift check could not complete: {exc}", file=sys.stderr)
        return EXIT_ERROR

    for line in drift:
        print(line)
    if drift:
        print(f"FAIL: {len(drift)} drift finding(s) across {checked} unique HF-pinned file(s).")
        return EXIT_DRIFT
    print(f"OK: all {checked} unique HF-pinned file(s) match their pinned revision metadata.")
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main())
