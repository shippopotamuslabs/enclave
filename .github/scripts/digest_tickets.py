#!/usr/bin/env python3
"""Digest finding -> fix-forward Linear ticket (ENC-505).

Parses a Chomp digest (CHOMP-82 output) for persistence/rules
surfaces and re-recorded goldens. If any are present, files ONE
Linear Todo ticket (parent ENC-497, explicit Todo state) per digest
run, deduplicated against open digest tickets by landed commit sha,
summarizing the surfaces and the landed tickets in range.

Failure is visible: a missing Linear key, an unresolvable parent or
Todo state, or an invalid digest head fails the run (exit non-zero)
after writing a status payload artifact; the workflow uploads that
artifact either way so a red run still shows what was attempted.
With --dry-run it writes the would-be payload and exits 0.
"""

import argparse
import json
import os
import re
import sys
import urllib.request

DIGEST_MARKER = "chomp:digest"

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_linear as al

SECTIONS = (
    "### Persistence / rules surfaces touched",
    "### Goldens re-recorded",
)
HEAD_RE = re.compile(r"range=\S*?\.\.([0-9a-fA-F]{7,40})\b")
BACKTICK_BULLET_RE = re.compile(r"^-\s+`([^`]+)`")
PLAIN_BULLET_RE = re.compile(r"^-\s+(\S+)")
SHA_RE = re.compile(r"\b([0-9a-f]{7,40})\b")


def _bullet_value(line):
    m = BACKTICK_BULLET_RE.match(line)
    if m:
        return m.group(1).strip()
    m = PLAIN_BULLET_RE.match(line)
    if m and ("/" in m.group(1) or "." in m.group(1) or m.group(1) == "(none)"):
        return m.group(1).strip("`")
    return None


def parse_digest(text):
    """Single-pass parse: surfaces, landed tickets/commits, head, warnings."""
    surfaces = []
    landed_lines = []
    warnings = []
    section = None
    section_bullets = 0
    section_got_value = False
    head = ""
    m = HEAD_RE.search(text)
    if m:
        head = m.group(1)

    def close_section():
        if section in SECTIONS and section_bullets and not section_got_value:
            warnings.append(f"section {section!r} had bullets but no parseable surface")

    for line in text.splitlines():
        if line.startswith("### "):
            close_section()
            section = line.strip()
            section_bullets = 0
            section_got_value = False
            continue
        if section == "### Landed commits":
            landed_lines.append(line)
            continue
        if section in SECTIONS and line.startswith("-"):
            section_bullets += 1
            value = _bullet_value(line)
            if value == "(none)":
                section_got_value = True  # explicit empty, not a parse miss
            elif value:
                surfaces.append(value)
                section_got_value = True
    close_section()
    landed_commits = []
    for line in landed_lines:
        sm = re.search(r"`([0-9a-f]{7,40})`", line)
        if sm:
            landed_commits.append(sm.group(1))
    return {
        "head": head,
        "surfaces": surfaces,
        "landed_tickets": al.parse_ticket_keys(landed_lines),
        "landed_commits": landed_commits,
        "landed_lines": [ln for ln in landed_lines if ln.startswith("- ")],
        "warnings": warnings,
    }


def build_payload(parsed):
    if not parsed["surfaces"]:
        return None
    title = f"Digest fix-forward review: surfaces in {parsed['head'][:12]}"
    lines = [
        "Chomp digest (contracts/AGENTFLOW.md §8) touched persistence/"
        "rules surfaces or re-recorded goldens in this landing range:",
        "",
    ]
    lines += [f"- `{s}`" for s in parsed["surfaces"]]
    lines += [
        "",
        f"Landed tickets in range: {', '.join(parsed['landed_tickets']) or '(none parsed)'}",
        f"Digest range head: {parsed['head']}",
        "",
        "Landed commits:",
    ]
    lines += parsed["landed_lines"] or ["- (none parsed)"]
    lines += [
        "",
        "Fix-forward work lands by its own tier; linked landed tickets keep their status.",
    ]
    return {"title": title, "description": "\n".join(lines) + "\n"}


def is_duplicate_ticket(existing_description, parsed):
    """True if an open digest ticket already covers a landed commit."""
    if not parsed["landed_commits"]:
        return False
    existing_shas = set(SHA_RE.findall(existing_description or ""))
    # Digest lines carry short shas; overlap if either is a prefix.
    return any(
        cand.startswith(sha) or sha.startswith(cand)
        for sha in parsed["landed_commits"]
        for cand in existing_shas
    )


def find_duplicate(client, parsed):
    for ticket in client.search_open_issues("Digest fix-forward review"):
        if is_duplicate_ticket(ticket.get("description"), parsed):
            return ticket.get("identifier")
    return None


def _write_out(path, payload):
    if path:
        with open(path, "w", encoding="utf-8") as fh:
            json.dump(payload, fh, indent=2)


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


def post_digest_comment(issue_number, body, token, repo, api_url="https://api.github.com"):
    """Update-or-create the digest comment on the tracking issue.

    Runs with the caller workflow GITHUB_TOKEN (issues:write job
    permission): the Chomp app token minted inside the reusable
    workflow lacks Issues:write on this repo (CHOMP-83), so the
    reusable workflow is artifact-only and posting lives here.
    Returns "updated" or "created".
    """
    comments = []
    page = 1
    while True:
        batch = _api_request(
            "GET",
            f"{api_url}/repos/{repo}/issues/{issue_number}/comments?per_page=100&page={page}",
            token)
        comments.extend(batch)
        if len(batch) < 100:
            break
        page += 1
    existing = select_marker_comment(comments)
    if existing:
        _api_request("PATCH",
                     f"{api_url}/repos/{repo}/issues/comments/{existing['id']}",
                     token, {"body": body})
        return "updated"
    _api_request("POST",
                 f"{api_url}/repos/{repo}/issues/{issue_number}/comments",
                 token, {"body": body})
    return "created"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--digest", required=True)
    parser.add_argument("--out-json", default="")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--parent", default="ENC-497")
    parser.add_argument("--post-to-issue", type=int, default=0,
                        help="post/update the digest comment on this issue via GITHUB_TOKEN, then exit")
    args = parser.parse_args(argv)

    if args.post_to_issue:
        with open(args.digest, encoding="utf-8") as fh:
            body = fh.read()
        token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN", "")
        repo = os.environ.get("GITHUB_REPOSITORY", "")
        if not token or not repo:
            print("ERROR: GITHUB_TOKEN/GITHUB_REPOSITORY required to post digest comment", file=sys.stderr)
            return 2
        api_url = os.environ.get("GITHUB_API_URL", "https://api.github.com")
        action = post_digest_comment(args.post_to_issue, body, token, repo, api_url)
        print(f"digest comment {action} on issue #{args.post_to_issue}")
        return 0

    with open(args.digest, encoding="utf-8") as fh:
        parsed = parse_digest(fh.read())
    for warning in parsed["warnings"]:
        print(f"WARNING: {warning}", file=sys.stderr)
    payload = build_payload(parsed)
    if payload is None:
        print("digest: no surfaces; no ticket filed")
        _write_out(args.out_json, {"status": "no-surfaces"})
        return 0
    print(f"digest: {len(parsed['surfaces'])} surface(s) -> ticket payload:")
    print(payload["title"])
    if not parsed["head"]:
        print("ERROR: digest has no valid head sha in range marker; refusing to file under unknown", file=sys.stderr)
        payload.update({"status": "failed-invalid-head"})
        _write_out(args.out_json, payload)
        return 2
    if args.dry_run:
        payload["status"] = "dry-run"
        _write_out(args.out_json, payload)
        print("dry-run: ticket not filed")
        return 0
    client = al.client_or_none()
    if client is None:
        payload["status"] = "failed-no-linear-key"
        _write_out(args.out_json, payload)
        print("ERROR: LINEAR_API_KEY not set; refusing to lose digest findings silently", file=sys.stderr)
        return 2
    try:
        duplicate = find_duplicate(client, parsed)
        if duplicate:
            payload.update({"status": "duplicate-skipped", "identifier": duplicate})
            _write_out(args.out_json, payload)
            print(f"duplicate of open ticket {duplicate}; skipping create")
            return 0
        identifier = client.create_ticket(
            payload["title"], payload["description"], args.parent, state_name="Todo")
    except Exception as exc:  # visible failure, artifact records it
        payload.update({"status": "failed", "error": str(exc)})
        _write_out(args.out_json, payload)
        print(f"ERROR: filing digest ticket failed: {exc}", file=sys.stderr)
        return 1
    payload.update({"status": "created", "identifier": identifier})
    _write_out(args.out_json, payload)
    print(f"created {identifier}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())