#!/usr/bin/env python3
"""Linear status automation for AgentFlow (ENC-502/504/505).

Stdlib only. Used by workflows; also runnable locally:

  agentflow_linear.py verified-move --repo . --from <sha> --to <sha>
  agentflow_linear.py reopen --ticket ENC-123 --comment-file TEXT.md
  agentflow_linear.py comment --ticket ENC-123 --body "..."
  agentflow_linear.py create-ticket --title "..." --description-file F.md

Lifecycle (contracts/AGENTFLOW.md §9): when `verified` advances past
a landing commit, its ticket moves Merged -> Verified. The Verified
workflow state does not exist in Linear yet (ENC-508 browser work);
until it does, this posts a "verified at <sha>" comment and leaves
the ticket at Merged — the contract's recorded interim behavior.

Without LINEAR_API_KEY every command warns and exits 0 so workflows
degrade to artifacts instead of failing red.
"""

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.request

TEAM_ID = "da239a98-6b73-4fdf-821e-f72b8e885cd4"  # Enclave (ENC)
API_URL = "https://api.linear.app/graphql"
TICKET_KEY_RE = re.compile(r"\b(ENC-\d+)\b")


def parse_ticket_keys(subjects):
    """Ordered unique ENC keys from commit subjects, first-seen order."""
    seen = []
    for subject in subjects:
        for key in TICKET_KEY_RE.findall(subject):
            if key not in seen:
                seen.append(key)
    return seen


def subjects_in_range(repo, base, head):
    rng = f"{head}~1..{head}" if not base else f"{base}..{head}"
    out = subprocess.run(
        ["git", "-C", repo, "log", "--format=%s", rng],
        capture_output=True, text=True, check=True,
    ).stdout
    return [ln.strip() for ln in out.splitlines() if ln.strip()]


class LinearClient:
    def __init__(self, api_key):
        self.api_key = api_key

    def graphql(self, query, variables=None):
        payload = json.dumps({"query": query, "variables": variables or {}}).encode()
        req = urllib.request.Request(API_URL, data=payload, method="POST")
        req.add_header("Authorization", self.api_key)
        req.add_header("Content-Type", "application/json")
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = json.loads(resp.read().decode())
        if data.get("errors"):
            raise RuntimeError(f"Linear GraphQL errors: {data['errors']}")
        return data["data"]

    def issue_uuid(self, key):
        m = re.match(r"ENC-(\d+)$", key)
        if not m:
            raise ValueError(f"bad ticket key {key!r}")
        data = self.graphql(
            """query($num: Float!) { issues(filter: {number: {eq: $num}, team: {id: {eq: $team}}}, first: 1) { nodes { id identifier } } }""".replace("$team", '"%s"' % TEAM_ID),
            {"num": float(m.group(1))},
        )
        nodes = data["issues"]["nodes"]
        return nodes[0]["id"] if nodes else None

    def state_id(self, name):
        data = self.graphql(
            """query($name: String!) { workflowStates(filter: {team: {id: {eq: $team}}, name: {eq: $name}}, first: 1) { nodes { id } } }""".replace("$team", '"%s"' % TEAM_ID),
            {"name": name},
        )
        nodes = data["workflowStates"]["nodes"]
        return nodes[0]["id"] if nodes else None

    def comment(self, issue_uuid, body):
        self.graphql(
            "mutation($issueId: String!, $body: String!) { commentCreate(input: {issueId: $issueId, body: $body}) { success } }",
            {"issueId": issue_uuid, "body": body},
        )

    def set_state(self, issue_uuid, state_id):
        self.graphql(
            "mutation($id: String!, $stateId: String!) { issueUpdate(id: $id, input: {stateId: $stateId}) { success } }",
            {"id": issue_uuid, "stateId": state_id},
        )

    def search_open_issues(self, title_contains):
        data = self.graphql(
            '''query($title: String!) { issues(filter: {team: {id: {eq: $team}}, title: {contains: $title}, state: {type: {nin: [completed, canceled]}}}, first: 20, orderBy: createdAt) { nodes { id identifier title description state { name } } } }'''.replace("$team", '"%s"' % TEAM_ID),
            {"title": title_contains},
        )
        return data["issues"]["nodes"]

    def create_ticket(self, title, description, parent_key=None, state_name=None):
        variables = {"input": {"teamId": TEAM_ID, "title": title, "description": description}}
        if parent_key:
            parent_uuid = self.issue_uuid(parent_key)
            if not parent_uuid:
                raise RuntimeError(f"parent ticket {parent_key} not found; refusing to file orphaned ticket")
            variables["input"]["parentId"] = parent_uuid
        if state_name:
            state_uuid = self.state_id(state_name)
            if not state_uuid:
                raise RuntimeError(f"state {state_name!r} not found for team; refusing to guess default state")
            variables["input"]["stateId"] = state_uuid
        data = self.graphql(
            "mutation($input: IssueCreateInput!) { issueCreate(input: $input) { success issue { identifier } } }",
            variables,
        )
        return data["issueCreate"]["issue"]["identifier"]


def client_or_none():
    key = os.environ.get("LINEAR_API_KEY", "")
    if not key:
        print("WARNING: LINEAR_API_KEY not set; skipping Linear automation", file=sys.stderr)
        return None
    return LinearClient(key)


_client_or_none = client_or_none


def cmd_verified_move(args):
    keys = parse_ticket_keys(subjects_in_range(args.repo, args.from_sha, args.to))
    client = _client_or_none()
    if client is None:
        print(f"verified-move would touch: {keys}")
        return 0
    verified_state = client.state_id("Verified")
    for key in keys:
        uuid = client.issue_uuid(key)
        if not uuid:
            print(f"{key}: not found, skipping")
            continue
        if verified_state:
            client.set_state(uuid, verified_state)
            client.comment(uuid, f"Verified at {args.to} (`verified` advanced past this landing).")
            print(f"{key}: Merged -> Verified")
        else:
            # Interim behavior (contracts/AGENTFLOW.md §9): state does
            # not exist yet; comment and leave at Merged.
            client.comment(uuid, f"verified at {args.to}")
            print(f"{key}: verified-state absent; comment posted, left at Merged")
    return 0


def _read_body(args):
    if args.body:
        return args.body
    with open(args.comment_file, encoding="utf-8") as fh:
        return fh.read()


def cmd_comment(args):
    client = _client_or_none()
    if client is None:
        return 0
    uuid = client.issue_uuid(args.ticket)
    if uuid:
        client.comment(uuid, _read_body(args))
    return 0


def cmd_reopen(args):
    client = _client_or_none()
    if client is None:
        return 0
    uuid = client.issue_uuid(args.ticket)
    if not uuid:
        return 0
    client.comment(uuid, _read_body(args))
    in_progress = client.state_id("In Progress")
    if in_progress:
        client.set_state(uuid, in_progress)
        print(f"{args.ticket}: reopened to In Progress")
    return 0


def cmd_create_ticket(args):
    client = _client_or_none()
    if client is None:
        print(f"would create ticket: {args.title}")
        return 0
    desc = ""
    if args.description_file:
        with open(args.description_file, encoding="utf-8") as fh:
            desc = fh.read()
    identifier = client.create_ticket(args.title, desc, args.parent, state_name=args.state)
    print(identifier)
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("verified-move")
    p.add_argument("--repo", default=".")
    p.add_argument("--from", dest="from_sha", default="")
    p.add_argument("--to", required=True)
    p.set_defaults(func=cmd_verified_move)

    p = sub.add_parser("comment")
    p.add_argument("--ticket", required=True)
    p.add_argument("--body", default="")
    p.add_argument("--comment-file", default="")
    p.set_defaults(func=cmd_comment)

    p = sub.add_parser("reopen")
    p.add_argument("--ticket", required=True)
    p.add_argument("--body", default="")
    p.add_argument("--comment-file", default="")
    p.set_defaults(func=cmd_reopen)

    p = sub.add_parser("create-ticket")
    p.add_argument("--title", required=True)
    p.add_argument("--description-file", default="")
    p.add_argument("--parent", default="")
    p.add_argument("--state", default="Todo")
    p.set_defaults(func=cmd_create_ticket)

    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())