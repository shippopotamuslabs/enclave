#!/usr/bin/env python3
"""Digest finding -> fix-forward Linear ticket (ENC-505).

Parses a Chomp digest (CHOMP-82 output) for persistence/rules
surfaces and re-recorded goldens. If any are present, files ONE
Linear Todo ticket (parent ENC-497) per digest run summarizing the
surfaces and the landed tickets in range, so each digest finding
exists as a fix-forward ticket linked (in the description) to the
landed tickets. Weekly runs with no surfaces file nothing.

Without LINEAR_API_KEY (or with --dry-run) it prints the payload it
would file and writes it to --out.json for the workflow artifact.
"""

import argparse
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agentflow_linear as al

SECTIONS = (
    "### Persistence / rules surfaces touched",
    "### Goldens re-recorded",
)


def parse_digest(text):
    surfaces = []
    current = None
    head = ""
    m = re.search(r"range=\S+?\.\.(\S+)", text)
    if m:
        head = m.group(1).strip("` ")
    for line in text.splitlines():
        if line.startswith("### "):
            current = line.strip() if line.strip() in SECTIONS else None
            continue
        if current and line.startswith("- `"):
            path = line[3:].strip().strip("`")
            if path and path != "(none)":
                surfaces.append(path)
    # Landed keys only from the Landed commits section.
    landed = []
    in_landed = False
    for line in text.splitlines():
        if line.startswith("### "):
            in_landed = line.strip() == "### Landed commits"
            continue
        if in_landed:
            for key in al.TICKET_KEY_RE.findall(line):
                if key not in landed:
                    landed.append(key)
    return {"head": head, "surfaces": surfaces, "landed_tickets": landed}


def build_payload(parsed):
    if not parsed["surfaces"]:
        return None
    head_short = parsed["head"][:12] or "unknown"
    title = f"Digest fix-forward review: surfaces in {head_short}"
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
        "Fix-forward work lands by its own tier; linked landed tickets keep their status.",
    ]
    return {"title": title, "description": "\n".join(lines) + "\n"}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--digest", required=True)
    parser.add_argument("--out-json", default="")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--parent", default="ENC-497")
    args = parser.parse_args(argv)

    with open(args.digest, encoding="utf-8") as fh:
        parsed = parse_digest(fh.read())
    payload = build_payload(parsed)
    if payload is None:
        print("digest: no surfaces; no ticket filed")
        return 0
    print(f"digest: {len(parsed['surfaces'])} surface(s) -> ticket payload:")
    print(payload["title"])
    if args.out_json:
        with open(args.out_json, "w", encoding="utf-8") as fh:
            json.dump(payload, fh, indent=2)
    if args.dry_run or not os.environ.get("LINEAR_API_KEY"):
        print("dry-run/no LINEAR_API_KEY: ticket not filed")
        return 0
    client = al.LinearClient(os.environ["LINEAR_API_KEY"])
    identifier = client.create_ticket(payload["title"], payload["description"], args.parent)
    print(f"created {identifier}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())