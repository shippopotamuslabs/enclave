#!/usr/bin/env python3
"""Post or update the Chomp digest comment on a tracking issue.

Split out of digest_tickets.py (ENC-507): posting (GitHub) and
Linear ticket filing are disjoint concerns with disjoint
credentials, so they are separate scripts invoked as separate
workflow steps. This script uses the caller workflow token
(GITHUB_TOKEN env, issues:write job permission) because the Chomp
app token minted inside the reusable digest workflow lacks
Issues:write on this repo (CHOMP-83).

Transport is injectable for tests: post_digest_comment takes an
optional request_fn with the same signature as _api_request.
"""

import argparse
import json
import os
import sys
import urllib.request

DIGEST_MARKER = "chomp:digest"


def select_marker_comment(comments, marker=DIGEST_MARKER):
    """First issue comment containing the digest marker, or None."""
    for c in comments:
        if marker in (c.get("body") or ""):
            return c
    return None


def _api_request(method, url, token, payload=None):
    data = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=30) as resp:
        raw = resp.read().decode()
        return json.loads(raw) if raw else {}


def post_digest_comment(issue_number, body, token, repo,
                        api_url="https://api.github.com",
                        request_fn=None):
    """Update-or-create the digest comment. Returns updated/created."""
    request = request_fn or _api_request
    comments = []
    page = 1
    while True:
        batch = request(
            "GET",
            f"{api_url}/repos/{repo}/issues/{issue_number}/comments?per_page=100&page={page}",
            token)
        comments.extend(batch)
        if len(batch) < 100:
            break
        page += 1
    existing = select_marker_comment(comments)
    if existing:
        request("PATCH",
                f"{api_url}/repos/{repo}/issues/comments/{existing['id']}",
                token, {"body": body})
        return "updated"
    request("POST",
            f"{api_url}/repos/{repo}/issues/{issue_number}/comments",
            token, {"body": body})
    return "created"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--digest", required=True)
    parser.add_argument("--issue", required=True, type=int)
    parser.add_argument("--token-env", default="GITHUB_TOKEN")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", ""))
    parser.add_argument("--api-url", default=os.environ.get("GITHUB_API_URL", "https://api.github.com"))
    args = parser.parse_args(argv)

    token = os.environ.get(args.token_env, "")
    if not token or not args.repo:
        print("ERROR: token env var and --repo/GITHUB_REPOSITORY are required", file=sys.stderr)
        return 2
    with open(args.digest, encoding="utf-8") as fh:
        body = fh.read()
    action = post_digest_comment(args.issue, body, token, args.repo, args.api_url)
    print(f"digest comment {action} on issue #{args.issue}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())