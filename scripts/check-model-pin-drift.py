#!/usr/bin/env python3
"""Fail when a model_config.json pin drifts from its Hugging Face host (ENC-864).

Usage:
  scripts/check-model-pin-drift.py [--config PATH] [--timeout SECONDS]
  scripts/check-model-pin-drift.py --offline-hf FIXTURE.json [--config PATH]

For every HF-sourced asset (catalog sources ``HF`` and ``HF_PROXY``; the
latter is only a gated *download* path, its metadata is public) this compares
the pinned ``sha256`` + ``sizeInBytes`` against the current LFS metadata from
``GET https://huggingface.co/api/models/<repo>?blobs=true`` (unauthenticated;
set ``HF_TOKEN`` only if a private/gated repo ever needs it). Duplicate
catalog entries for the same repo file are checked once. The two small
non-LFS catalog files (no LFS hash in the API response) are content-hashed
from ``/resolve/main/`` instead, capped at 64 MiB.

Exit codes, kept distinct so CI can tell drift from a broken check:
  0  every pin matches the host
  1  drift: at least one pin mismatches (reported by file name on stdout)
  2  error: network/API failure, bad config, or unknown catalog source
     (reported on stderr; the run proves nothing about drift)

--offline-hf FIXTURE.json skips the network. The fixture maps each repo id to
an HF API-style response (``{"siblings": [{"rfilename": ..., "lfs":
{"sha256": ..., "size": ...}}]}``) or directly to that siblings list. Tests in
scripts/tests/test_check_model_pin_drift.py exercise this mode.
"""

import argparse
import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

HF_API = "https://huggingface.co/api/models/{repo}?blobs=true"
HF_SOURCES = {"HF", "HF_PROXY"}
EXIT_OK, EXIT_DRIFT, EXIT_ERROR = 0, 1, 2


class CheckError(Exception):
    """Network/API/config failure: the check itself could not complete."""


def remote_path(asset):
    parts = [p for p in (asset.get("huggingFacePath") or "").split("/") if p]
    parts.append(asset["fileName"])
    return "/".join(parts)


def collect_targets(config):
    """Unique (repo, remote_path) -> pin set, plus the asset file names."""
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
        targets.setdefault(key, {"pins": set(), "fileNames": set()})
        targets[key]["pins"].add(pin)
        targets[key]["fileNames"].add(asset["fileName"])
    if unknown_sources:
        detail = ", ".join(f"{name} (source={src!r})" for name, src in unknown_sources)
        raise CheckError(f"unsupported catalog source(s), cannot verify: {detail}")
    return targets


def fetch_siblings(repo, timeout, retries=2, opener=None):
    url = HF_API.format(repo=urllib.parse.quote(repo, safe="/"))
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
    raise CheckError(f"HF API fetch failed for {repo}: {last}")


def fixture_siblings(fixture, repo):
    entry = fixture.get(repo)
    if entry is None:
        raise CheckError(f"offline fixture has no entry for repo {repo}")
    return entry["siblings"] if isinstance(entry, dict) else entry


def hash_remote_file(repo, path, timeout, retries=2):
    """SHA-256 of a non-LFS host file's content (small files only; see call site)."""
    quoted = "/".join(urllib.parse.quote(p, safe="") for p in path.split("/"))
    url = f"https://huggingface.co/{urllib.parse.quote(repo, safe='/')}/resolve/main/{quoted}"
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
    raise CheckError(f"content fetch failed for {repo}:{path}: {last}")


MAX_CONTENT_HASH_BYTES = 64 << 20


def current_meta(repo, path, siblings_by_repo, offline, timeout):
    """(sha256, size) currently on the host, or None when the file is absent."""
    sibling = next((s for s in siblings_by_repo[repo] if s.get("rfilename") == path), None)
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
    return hash_remote_file(repo, path, timeout), size


def compare_targets(targets, siblings_by_repo, offline=False, timeout=30.0, meta_for=None):
    """Return (drift_lines, checked_count). Raises CheckError on bad host data."""
    drift = []
    for (repo, path), target in sorted(targets.items()):
        if len(target["pins"]) > 1:
            raise CheckError(f"conflicting pins in catalog for {repo}:{path}: {sorted(target['pins'])}")
        pin_sha, pin_size = next(iter(target["pins"]))
        meta_for = meta_for or (lambda r, p: current_meta(r, p, siblings_by_repo, offline, timeout))
        current = meta_for(repo, path)
        label = f"{sorted(target['fileNames'])[0]} ({repo}:{path})"
        if current is None:
            drift.append(f"DRIFT {label} file missing on host")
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
    parser.add_argument("--timeout", type=float, default=30.0, help="per-request timeout in seconds (default 30)")
    args = parser.parse_args(argv)

    try:
        config = json.loads(Path(args.config).read_text())
        targets = collect_targets(config)
        fixture = json.loads(Path(args.offline_hf).read_text()) if args.offline_hf else None
        siblings_by_repo = {}
        for repo in sorted({repo for repo, _ in targets}):
            siblings_by_repo[repo] = (
                fixture_siblings(fixture, repo) if fixture is not None
                else fetch_siblings(repo, args.timeout)
            )
        drift, checked = compare_targets(
            targets, siblings_by_repo, offline=fixture is not None, timeout=args.timeout)
    except (OSError, json.JSONDecodeError, CheckError) as exc:
        print(f"ERROR: pin-drift check could not complete: {exc}", file=sys.stderr)
        return EXIT_ERROR

    for line in drift:
        print(line)
    if drift:
        print(f"FAIL: {len(drift)} of {checked} unique HF-pinned file(s) drifted from their host.")
        return EXIT_DRIFT
    print(f"OK: all {checked} unique HF-pinned file(s) match their host metadata.")
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main())
