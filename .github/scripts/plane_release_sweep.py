#!/usr/bin/env python3
"""Plane release sweep (ENC-1147): move this release's Plane items
from Merged to Released. Run by the plane-sweep job in
.github/workflows/release.yml after the release job succeeds; that
job passes --from-workflow, and moves are refused without it (the
contract exception in contracts/WORKFLOW.md section 4 covers the
dispatched release only). By hand, only --dry-run is available:
    PLANE_API_KEY=... GH_TOKEN=... plane_release_sweep.py v1.2.3 --dry-run

Steps: resolve the previous published release tag (GitHub Releases
API, publish order, excluding the new tag; --prev-tag overrides);
walk the compare range prev..new extracting ENC keys from commit
subjects and bodies (squash-merged PRs land their title as subject,
carrying "(ENC-X)", and their body, carrying "Fixes [ENC-X]"); for
each key, move the Plane ENC item to Released ONLY from Merged.

Idempotent (already-Released reports as skipped). --dry-run prints
without changing anything. A per-item API error logs and continues;
a missing PLANE_API_KEY or unresolvable range exits nonzero.
Stdlib only. Tests: test_plane_release_sweep.py beside this file.
"""

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

PLANE_BASE = "https://api.plane.so"
WORKSPACE_SLUG = "shippopotamus-labs"
ENC_PROJECT_ID = "1d1cb556-4b1b-4a9e-8cc9-67ee8998b218"
MERGED_STATE_ID = "74b8b595-0986-4ba3-aec7-b5601e70ee22"
RELEASED_STATE_ID = "09de7080-33fe-436e-8089-22e3e248a78b"

GITHUB_API = "https://api.github.com"
DEFAULT_REPO = "shippopotamuslabs/enclave"

# The two forms the house convention actually lands (ENC-1147):
# "Fixes [ENC-1147]" in a PR body, and the "(ENC-1147)" suffix in a
# PR-title subject (a squash merge appends " (#<pr>)" after it).
# Mere references ("See (ENC-9)", "Does not fix [ENC-9]") never match.
BODY_KEY_PATTERN = re.compile(r"Fixes\s*\[ENC-(\d+)\]")
SUBJECT_KEY_PATTERN = re.compile(r"\(ENC-(\d+)\)(?:\s*\(#\d+\))?\s*$")


class SweepFailure(Exception):
    """Total failure: the sweep cannot run at all."""


def extract_keys(messages):
    """Sorted unique ENC sequence numbers landed by commit messages.

    Each message splits into subject (first line) and body: the body
    yields keys only from "Fixes [ENC-X]" lines, the subject only
    from its trailing "(ENC-X)" suffix.
    """
    found = set()
    for message in messages:
        if not message:
            continue
        subject, _, body = message.partition("\n")
        match = SUBJECT_KEY_PATTERN.search(subject)
        if match:
            found.add(int(match.group(1)))
        for match in BODY_KEY_PATTERN.finditer(body):
            found.add(int(match.group(1)))
    return sorted(found)


def decide_action(state_id, state_names):
    """Gate: only Merged moves. Returns (action, reason)."""
    if state_id == MERGED_STATE_ID:
        return ("move", "Merged -> Released")
    if state_id == RELEASED_STATE_ID:
        return ("skip", "already Released")
    name = state_names.get(state_id, state_id)
    return ("skip", f"state is {name}, not Merged")


class Http:
    """Minimal JSON HTTP client; transport is injectable for tests."""

    def __init__(self, opener=None):
        self._opener = opener or urllib.request.build_opener()

    def request(self, method, url, headers=None, body=None):
        data = None
        req_headers = dict(headers or {})
        if body is not None:
            data = json.dumps(body).encode()
            req_headers["Content-Type"] = "application/json"
        req = urllib.request.Request(url, data=data, method=method)
        for name, value in req_headers.items():
            req.add_header(name, value)
        try:
            with self._opener.open(req, timeout=30) as response:
                raw = response.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as err:
            detail = err.read().decode("utf-8", "replace")[:500]
            raise SweepFailure(f"HTTP {err.code} for {url}: {detail}") from err
        except urllib.error.URLError as err:
            raise SweepFailure(f"request failed for {url}: {err}") from err
        if not raw:
            return {}
        try:
            return json.loads(raw)
        except ValueError as err:
            raise SweepFailure(
                f"non-JSON response for {url}: {raw[:200]}"
            ) from err


class GitHub:
    def __init__(self, http, repo, token):
        self._http = http
        self._repo = repo
        self._token = token

    def _get(self, path):
        headers = {"Accept": "application/vnd.github+json"}
        if self._token:
            headers["Authorization"] = f"Bearer {self._token}"
        return self._http.request(
            "GET", f"{GITHUB_API}/repos/{self._repo}{path}", headers=headers
        )

    def previous_release_tag(self, new_tag):
        """Most recently published non-draft release other than new_tag.

        Same predecessor rule scripts/previous-release.sh owns for
        the release-notes step (publish order, drafts excluded, the
        new tag excluded); the two implementations must not drift —
        PreviousReleaseTagTest pins these semantics here.
        """
        releases = []
        page = 1
        while True:
            batch = self._get(f"/releases?per_page=100&page={page}")
            if not isinstance(batch, list):
                raise SweepFailure("unexpected releases response from GitHub")
            releases.extend(batch)
            if len(batch) < 100:
                break
            page += 1
        # Only releases published no later than the new tag count as
        # its predecessor: re-running an older release (or dispatching
        # a hotfix on an older line) must not pick a newer release and
        # walk a backwards range.
        new_entry = next(
            (r for r in releases if r.get("tag_name") == new_tag), None
        )
        new_published_at = (new_entry or {}).get("published_at") or ""
        published = [
            r
            for r in releases
            if not r.get("draft")
            and r.get("tag_name") != new_tag
            and (not new_published_at
                 or (r.get("published_at") or "") <= new_published_at)
        ]
        if not published:
            raise SweepFailure(
                f"no published release before {new_tag}; cannot resolve range"
            )
        published.sort(key=lambda r: r.get("published_at") or "")
        return published[-1]["tag_name"]

    def range_texts(self, prev_tag, new_tag):
        """Commit subjects and bodies across prev..new (compare API)."""
        base = urllib.parse.quote(prev_tag, safe="")
        head = urllib.parse.quote(new_tag, safe="")
        payload = self._get(f"/compare/{base}...{head}")
        commits = payload.get("commits")
        if not isinstance(commits, list):
            raise SweepFailure("unexpected compare response from GitHub")
        total = payload.get("total_commits", len(commits))
        if total != len(commits):
            raise SweepFailure(
                f"compare range {prev_tag}..{new_tag} has {total} commits "
                f"but the API returned {len(commits)}; range too large to sweep"
            )
        return [
            (entry.get("commit") or {}).get("message") or "" for entry in commits
        ]


class Plane:
    def __init__(self, http, api_key):
        self._http = http
        self._headers = {"X-API-Key": api_key}
        self._project_url = (
            f"{PLANE_BASE}/api/v1/workspaces/{WORKSPACE_SLUG}"
            f"/projects/{ENC_PROJECT_ID}"
        )

    def state_names(self):
        payload = self._http.request(
            "GET", f"{self._project_url}/states/", headers=self._headers
        )
        results = payload.get("results", payload) if isinstance(payload, dict) \
            else payload
        if not isinstance(results, list):
            return {}
        return {
            entry["id"]: entry.get("name", entry["id"])
            for entry in results
            if isinstance(entry, dict) and entry.get("id")
        }

    def fetch_all_items(self):
        """Map sequence_id -> item dict for every item in the project.

        The Plane API has no lookup by sequence_id, so resolving the
        handful of keys a release carries means one full scan; the
        name keeps that cost explicit at the call site.
        """
        items = {}
        cursor = None
        seen_cursors = set()
        while True:
            query = "per_page=100"
            if cursor:
                query += f"&cursor={urllib.parse.quote(cursor, safe='')}"
            payload = self._http.request(
                "GET", f"{self._project_url}/issues/?{query}", headers=self._headers
            )
            for entry in payload.get("results", []):
                items[entry["sequence_id"]] = entry
            if payload.get("next_page_results") and payload.get("next_cursor"):
                cursor = payload["next_cursor"]
                if cursor in seen_cursors:
                    raise SweepFailure(
                        "Plane issues pagination returned a repeating cursor"
                    )
                seen_cursors.add(cursor)
            else:
                return items

    def move_to_released(self, item_id):
        return self._http.request(
            "PATCH",
            f"{self._project_url}/work-items/{item_id}/",
            headers=self._headers,
            body={"state": RELEASED_STATE_ID},
        )


def run_sweep(new_tag, prev_tag, repo, plane_key, gh_token, dry_run,
              from_workflow=False, http=None):
    """Execute the sweep; print one line per key. Returns exit code."""
    if not plane_key:
        print("error: PLANE_API_KEY is not set", file=sys.stderr)
        return 2
    if not dry_run and not from_workflow:
        print("error: moves are refused outside the release workflow; "
              "pass --from-workflow (workflow) or --dry-run (by hand)",
              file=sys.stderr)
        return 2
    http = http or Http()
    github = GitHub(http, repo, gh_token)
    plane = Plane(http, plane_key)

    try:
        if prev_tag is None:
            prev_tag = github.previous_release_tag(new_tag)
        texts = github.range_texts(prev_tag, new_tag)
    except SweepFailure as err:
        print(f"error: cannot resolve range {prev_tag}..{new_tag}: {err}",
              file=sys.stderr)
        return 2

    keys = extract_keys(texts)
    print(f"range {prev_tag}..{new_tag}: {len(keys)} ENC key(s) found")
    if not keys:
        return 0

    try:
        items = plane.fetch_all_items()
    except SweepFailure as err:
        print(f"error: cannot read Plane project: {err}", file=sys.stderr)
        return 2
    try:
        state_names = plane.state_names()
    except SweepFailure:
        # Display names only: a failed lookup must not fail a sweep
        # whose gate compares state IDs. Reasons fall back to raw IDs.
        state_names = {}

    moved = 0
    failed = 0
    for seq in keys:
        label = f"ENC-{seq}"
        item = items.get(seq)
        if item is None:
            print(f"{label}: skipped (not found in Plane ENC project)")
            continue
        action, reason = decide_action(item.get("state"), state_names)
        if action == "skip":
            print(f"{label}: skipped ({reason})")
            continue
        if dry_run:
            print(f"{label}: would move ({reason})")
            moved += 1
            continue
        try:
            plane.move_to_released(item["id"])
        except SweepFailure as err:
            print(f"{label}: error ({err}); continuing")
            failed += 1
            continue
        print(f"{label}: moved ({reason})")
        moved += 1

    verb = "would move" if dry_run else "moved"
    print(f"done: {moved} item(s) {verb}, {failed} error(s), "
          f"{len(keys)} key(s) seen")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", help="new release tag, e.g. v1.2.3")
    parser.add_argument("--prev-tag", default=None,
                        help="previous tag (default: resolve from Releases)")
    parser.add_argument("--repo",
                        default=os.environ.get("GITHUB_REPOSITORY", DEFAULT_REPO),
                        help="owner/repo (default: $GITHUB_REPOSITORY or enclave)")
    parser.add_argument("--dry-run", action="store_true",
                        help="print what would move; change nothing")
    parser.add_argument("--from-workflow", action="store_true",
                        help="assert the release-workflow context; "
                             "required for any non-dry-run move")
    args = parser.parse_args(argv)
    return run_sweep(
        new_tag=args.tag,
        prev_tag=args.prev_tag,
        repo=args.repo,
        plane_key=os.environ.get("PLANE_API_KEY", ""),
        gh_token=os.environ.get("GH_TOKEN", ""),
        dry_run=args.dry_run,
        from_workflow=args.from_workflow,
    )


if __name__ == "__main__":
    sys.exit(main())
