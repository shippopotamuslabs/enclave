#!/usr/bin/env python3
"""Stdlib unittest for plane_release_sweep.py. Run:
    python3 .github/scripts/test_plane_release_sweep.py
All HTTP is stubbed via the script's injectable transport (offline).
"""

import io
import json
import os
import sys
import unittest
from contextlib import redirect_stderr, redirect_stdout

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import plane_release_sweep as sweep


class FakeResponse(io.BytesIO):
    """BytesIO response; pass raw bytes to serve a non-JSON body."""

    def __init__(self, payload):
        if isinstance(payload, (bytes, bytearray)):
            super().__init__(bytes(payload))
        else:
            super().__init__(json.dumps(payload).encode())

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.close()
        return False


class FakeOpener:
    """Routes (method, url-prefix) to canned JSON payloads; records calls."""

    def __init__(self, routes):
        self.routes = routes
        self.calls = []

    def open(self, req, timeout=None):
        self.calls.append(req)
        for (method, prefix), payload in self.routes:
            if req.get_method() == method and req.full_url.startswith(prefix):
                return FakeResponse(payload)
        raise AssertionError(f"unexpected request: {req.get_method()} {req.full_url}")


def make_http(routes):
    return sweep.Http(opener=FakeOpener(routes))


GH = "https://api.github.com/repos/shippopotamuslabs/enclave"
PLANE = (
    "https://api.plane.so/api/v1/workspaces/shippopotamus-labs"
    "/projects/1d1cb556-4b1b-4a9e-8cc9-67ee8998b218"
)

COMPARE_PAYLOAD = {
    "total_commits": 3,
    "commits": [
        {"commit": {"message": "feat(ci): sweep (ENC-1147) (#900)\n\nFixes [ENC-1147]"}},
        {"commit": {"message": "fix(chat): something (ENC-1144) (#863)"}},
        {"commit": {"message": "docs: no key here"}},
    ],
}

STATES_PAYLOAD = {
    "results": [
        {"id": sweep.MERGED_STATE_ID, "name": "Merged"},
        {"id": sweep.RELEASED_STATE_ID, "name": "Released"},
        {"id": "backlog-id", "name": "Backlog"},
    ]
}

ISSUES_PAYLOAD = {
    "next_page_results": False,
    "next_cursor": None,
    "results": [
        {"id": "item-1147", "sequence_id": 1147, "state": sweep.MERGED_STATE_ID},
        {"id": "item-1144", "sequence_id": 1144, "state": sweep.RELEASED_STATE_ID},
    ],
}


def base_routes(patch_payload=None):
    routes = [
        (("GET", f"{GH}/compare/"), COMPARE_PAYLOAD),
        (("GET", f"{PLANE}/states/"), STATES_PAYLOAD),
        (("GET", f"{PLANE}/issues/"), ISSUES_PAYLOAD),
    ]
    if patch_payload is not None:
        routes.append((("PATCH", f"{PLANE}/work-items/"), patch_payload))
    return routes


def run(http, **overrides):
    kwargs = {"new_tag": "v1.2.2", "prev_tag": "v1.2.1",
              "repo": "shippopotamuslabs/enclave", "plane_key": "test-key",
              "gh_token": "test-token", "dry_run": False,
              "from_workflow": True, "http": http}
    kwargs.update(overrides)
    out = io.StringIO()
    with redirect_stdout(out):
        code = sweep.run_sweep(**kwargs)
    return code, out.getvalue()


class ExtractKeysTest(unittest.TestCase):
    def test_bracketed_and_suffix_forms(self):
        texts = [
            "feat(ci): sweep (ENC-1147) (#900)\n\nFixes [ENC-1147]",
            "fix(chat): other (ENC-1144)",
            "plain subject, no key",
        ]
        self.assertEqual(sweep.extract_keys(texts), [1144, 1147])

    def test_ignores_pr_numbers_and_other_projects(self):
        texts = ["feat: thing (#863)", "fix: other (CAC-12)", "see [STR-9]"]
        self.assertEqual(sweep.extract_keys(texts), [])

    def test_mere_references_do_not_extract(self):
        texts = [
            "fix(chat): follow-up work\n\nSee (ENC-999) for context",
            "fix(chat): partial fix\n\nDoes not fix [ENC-999]",
            "feat(chat): child of the epic (ENC-999) rework",
            'Revert "feat(chat): thing (ENC-999)"',
        ]
        self.assertEqual(sweep.extract_keys(texts), [])


class HttpTest(unittest.TestCase):
    def test_non_json_body_becomes_sweep_failure(self):
        http = make_http([(("GET", "https://example.invalid/"),
                           b"<html>proxy error</html>")])
        with self.assertRaises(sweep.SweepFailure):
            http.request("GET", "https://example.invalid/")


class DecideActionTest(unittest.TestCase):
    NAMES = {sweep.MERGED_STATE_ID: "Merged", sweep.RELEASED_STATE_ID: "Released"}

    def test_merged_moves(self):
        action, _ = sweep.decide_action(sweep.MERGED_STATE_ID, self.NAMES)
        self.assertEqual(action, "move")

    def test_released_skips_as_already(self):
        action, reason = sweep.decide_action(sweep.RELEASED_STATE_ID, self.NAMES)
        self.assertEqual((action, reason), ("skip", "already Released"))

    def test_other_state_skips_with_name(self):
        action, reason = sweep.decide_action("backlog-id", {"backlog-id": "Backlog"})
        self.assertEqual(action, "skip")
        self.assertIn("Backlog", reason)


class SweepRunTest(unittest.TestCase):
    def test_moves_only_merged_and_reports_each_key(self):
        http = make_http(base_routes(patch_payload={}))
        code, out = run(http)
        self.assertEqual(code, 0)
        self.assertIn("ENC-1147: moved (Merged -> Released)", out)
        self.assertIn("ENC-1144: skipped (already Released)", out)
        patches = [
            c for c in http._opener.calls if c.get_method() == "PATCH"
        ]
        self.assertEqual(len(patches), 1)
        self.assertTrue(patches[0].full_url.endswith("/work-items/item-1147/"))
        self.assertEqual(
            json.loads(patches[0].data), {"state": sweep.RELEASED_STATE_ID}
        )

    def test_dry_run_changes_nothing(self):
        http = make_http(base_routes())  # no PATCH route registered
        code, out = run(http, dry_run=True)
        self.assertEqual(code, 0)
        self.assertIn("ENC-1147: would move (Merged -> Released)", out)
        self.assertFalse(
            any(c.get_method() == "PATCH" for c in http._opener.calls)
        )

    def test_moves_refused_outside_workflow(self):
        http = make_http(base_routes(patch_payload={}))
        err = io.StringIO()
        with redirect_stderr(err):
            code, _ = run(http, from_workflow=False)
        self.assertEqual(code, 2)
        self.assertIn("refused outside the release workflow", err.getvalue())
        self.assertEqual(http._opener.calls, [])

    def test_missing_key_fails_before_any_request(self):
        http = make_http(base_routes(patch_payload={}))
        err = io.StringIO()
        with redirect_stderr(err):
            code, _ = run(http, plane_key="")
        self.assertEqual(code, 2)
        self.assertEqual(http._opener.calls, [])

    def test_unresolvable_range_fails(self):
        # Releases list is empty: no previous tag exists to resolve.
        routes = [(("GET", f"{GH}/releases"), [])] + base_routes(patch_payload={})
        http = make_http(routes)
        err = io.StringIO()
        with redirect_stderr(err):
            code, _ = run(http, prev_tag=None)
        self.assertEqual(code, 2)
        self.assertIn("cannot resolve range", err.getvalue())


class PreviousReleaseTagTest(unittest.TestCase):
    def test_picks_latest_published_excluding_new_and_drafts(self):
        def rel(tag, draft, when):
            return {"tag_name": tag, "draft": draft, "published_at": when}

        payload = [
            rel("v1.2.2", False, "2026-12-26T10:00:00Z"),
            rel("v1.2.1", False, "2026-12-25T10:00:00Z"),
            rel("v1.3.0", True, "2026-12-27T10:00:00Z"),
            rel("v1.2.0", False, "2026-12-24T10:00:00Z"),
        ]
        http = make_http([(("GET", f"{GH}/releases"), payload)])
        gh = sweep.GitHub(http, "shippopotamuslabs/enclave", "t")
        self.assertEqual(gh.previous_release_tag("v1.2.2"), "v1.2.1")

    def test_newer_release_is_never_the_predecessor(self):
        def rel(tag, draft, when):
            return {"tag_name": tag, "draft": draft, "published_at": when}

        payload = [
            rel("v1.3.0", False, "2026-12-27T10:00:00Z"),
            rel("v1.2.2", False, "2026-12-26T10:00:00Z"),
            rel("v1.2.1", False, "2026-12-25T10:00:00Z"),
        ]
        http = make_http([(("GET", f"{GH}/releases"), payload)])
        gh = sweep.GitHub(http, "shippopotamuslabs/enclave", "t")
        self.assertEqual(gh.previous_release_tag("v1.2.2"), "v1.2.1")


class PlaneShapeTest(unittest.TestCase):
    def test_state_names_tolerates_a_bare_list_payload(self):
        http = make_http([(("GET", f"{PLANE}/states/"),
                           [{"id": "s1", "name": "Merged"}, {"name": "no id"}])])
        plane = sweep.Plane(http, "k")
        self.assertEqual(plane.state_names(), {"s1": "Merged"})

    def test_repeating_cursor_fails_instead_of_looping(self):
        page = {"next_page_results": True, "next_cursor": "abc",
                "results": [{"id": "i1", "sequence_id": 1, "state": "x"}]}
        http = make_http([(("GET", f"{PLANE}/issues/"), page)])
        plane = sweep.Plane(http, "k")
        with self.assertRaises(sweep.SweepFailure):
            plane.fetch_all_items()


if __name__ == "__main__":
    unittest.main()
