#!/usr/bin/env bash
# ENC-984: print the previous published release for the release-notes
# harvest as "<tag_name> <cutoff>" on one line, or nothing when the repo
# has no earlier published release.
#
# ENC-1147: .github/scripts/plane_release_sweep.py implements the same
# predecessor rule (publish order, drafts excluded, new tag excluded)
# for the Plane sweep; keep the two in step.
#
# Previous means most recently published before the excluded tag (publish
# order from the GitHub Releases API, the same source of truth as
# scripts/resolve-version-code.sh), NOT the highest version-sorted tag:
# a higher-versioned release can ship before a lower line (v1.1.0 went
# out Dec 13, 2026, then releases returned to 1.0.x), and version sort
# kept naming v1.1.0 as the predecessor of every 1.0.x release.
#
# The cutoff is the committer timestamp of the predecessor tag's target
# commit (the code that actually shipped), matching the pre-ENC-984
# git log %cs semantics without needing a full-history checkout.
#
# Usage: previous-release.sh [owner/repo] <exclude-tag>
#   (repo defaults to $GITHUB_REPOSITORY)
# Requires: gh (authenticated via GH_TOKEN) and jq.
# Exits nonzero on any API failure; the caller decides whether that is
# fatal (the release-notes step degrades to the no-predecessor branch,
# because notes are cosmetic and must never abort a signed release).
set -euo pipefail

repo="${1:-${GITHUB_REPOSITORY:?repository required (arg 1 or GITHUB_REPOSITORY)}}"
exclude="${2:?exclude tag required (arg 2)}"

prev="$(gh api "repos/${repo}/releases?per_page=100" --paginate --slurp \
  | jq -r "[.[][] | select(.draft | not) | select(.tag_name != \"${exclude}\")] | sort_by(.published_at) | last | if . == null then empty else \"\(.tag_name) \(.target_commitish)\" end")"

if [ -z "$prev" ]; then
  exit 0
fi

tag="${prev%% *}"
target="${prev##* }"

# target_commitish is a full sha for workflow-created releases. For a
# hand-created release it can be a branch name, so resolve the tag ref
# to its commit instead (dereferencing an annotated tag object if any).
if [[ "$target" =~ ^[0-9a-f]{40}$ ]]; then
  commit="$target"
else
  obj="$(gh api "repos/${repo}/git/ref/tags/${tag}" \
    --jq '"\(.object.sha) \(.object.type)"')"
  osha="${obj%% *}"
  otype="${obj##* }"
  if [ "$otype" = "tag" ]; then
    commit="$(gh api "repos/${repo}/git/tags/${osha}" --jq '.object.sha')"
  else
    commit="$osha"
  fi
fi

cutoff="$(gh api "repos/${repo}/commits/${commit}" --jq '.commit.committer.date')"
echo "${tag} ${cutoff}"
