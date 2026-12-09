# ENC-309 — compaction-boundary (LALR) verdicts

Investigation of the 3-of-6 red suite in
third_party/agent_core/tests/compaction_boundary_test.rs.
Command: cargo test --locked --features lalr-harness --test compaction_boundary_test

## Reproduction (pinned submodule 41e278b)

At the pin the suite did not even compile: two bit-rotted harness call
sites (CompactionContext missing suppress_summary_tier, added by
a45707c; should_stop_tool_rounds signature changed to take a
greedy-tool-name slice by 1195bca). After those two minimal harness
compile repairs, the exact ticket signature reproduced:

- lalr_03_boundary_id_literal_format FAILED at :32 — boundaries.len() left 0, right 1
- lalr_09_post_compact_revision_matches_session FAILED at :43 — revision left 0, right 2
- lalr_15_kv_fixed_emits_boundary_without_summary_tier FAILED at :69 — boundaries.len() left 0, right 1
- lalr_14, lalr_16, lalr_19 passed (3 passed / 3 failed)

## Common root cause (all three tests)

The micro-compaction tier resolves each tool result against the
HOST-declared catalog: src/compact/micro.rs builds
ToolCatalog::from_semantics(&config.tool_semantics) and skips any
tool that does not resolve or is not reproducible. The default
agnostic config has an empty catalog. The LALR harness seeds a
web_search tool result but never declared web_search, so the micro
tier had zero candidates: no destructive pass, no
CompactionBoundary event, no transcript-revision bump. That single
mechanism explains all three signatures (0 boundaries / revision 0).

## History (discriminating evidence)

- d30efca (2026-05-26 18:49) introduced the harness and tests when
  the micro tier took a static global ToolCatalog; the checked-in
  resources/tool_catalog.json listed web_search reproducible:true.
  The scenarios were written against that global catalog.
- 1195bca (2026-05-26 19:51, two hours later) intentionally removed
  the global catalog: commit message states host supplies
  tool_semantics and Enclave-like behavior lives in test fixtures
  only. Micro switched to from_semantics(config). The harness —
  a test fixture — was never updated to declare its tool.
- Later harness bit-rot (a45707c suppress_summary_tier) broke
  compilation under lalr-harness, and no CI job enabled that
  feature, so nothing noticed.

Corroboration: agent_core main later landed the same verdict for
ENC-309 in cb314c8 (PR #41, the harness declares its tool
host-style). This enclave pin (41e278b) predates that commit; the
fix here is the equivalent change adapted to the pin types
(ToolSpec.name is String here; ToolName newtype came later).

## Per-test verdicts — all three: STALE SPEC

1. lalr_03_boundary_id_literal_format — STALE SPEC. Expects one
   destructive boundary cb-1-preflight. The boundary machinery
   (transcript_revision.rs) is intact; with web_search declared
   reproducible host-style, exactly one destructive boundary with
   that id is emitted. Spec that orphaned it: 1195bca host-semantics
   refactor (micro.rs: from_semantics resolution).
2. lalr_09_post_compact_revision_matches_session — STALE SPEC.
   Expects revision 2 after two destructive passes. With the tool
   declared, both passes apply, session revision reaches 2 and
   PostCompact transcript_revision_after matches. Same orphaning
   change (1195bca); second pass goes through
   run_two_destructive_compaction_passes, fixed by the same wiring.
3. lalr_15_kv_fixed_emits_boundary_without_summary_tier — STALE SPEC.
   Expects one boundary, micro applied, no summary tier. KV-fixed
   path delegates to run_destructive_micro_preflight_pass, so the
   missing declaration removed the micro tier entirely; the summary
   suppression itself was never the failure. Same orphaning change.

Not regression: production behavior changed deliberately in
1195bca and is correct per the host-semantics design.
Not unimplemented: the feature works when the host declares the
tool, proven by the green suite after the harness-only fix.
No production code was changed.

## Fix landed

- third_party/agent_core/src/lalr_harness.rs: scenario_tool_semantics()
  declares web_search reproducible (host-style), wired into
  run_destructive_micro_preflight_pass and
  run_two_destructive_compaction_passes; plus the two compile
  repairs noted above.
- third_party/agent_core/tests/compaction_boundary_test.rs: header
  no longer claims TDD Red; records the ENC-309 verdict.
- .github/workflows/ci.yml: rust-agent-core job now runs all eight
  lalr-harness-gated suites with --features lalr-harness, on the
  same triggers as the existing agent_core unit-test step.

## Verification

- Before fix (compile repairs only): 3 passed / 3 failed, signatures above.
- After fix: compaction_boundary_test 6/6 passed.
- Full lalr family: compaction_boundary 6, transcript_revision 3,
  sidecar_budget 5, prefix_stability 3, long_loop_policy 1,
  adaptive_thresholds 5, pending_work_reminder_path 2,
  long_agent_loop 3 — all passed (28 tests).
- Exact CI command from the workflow step run locally: all green.
- Default-feature cargo test (same PR, follow-up fix): at this pin
  the superproject .cargo/config.toml -D warnings turned shared
  test-support helpers unused in a given binary into hard errors
  (dead_code in tests/support, unused_mut in
  tool_call_canonicalize_test, unused imports in
  tool_budget_agent_meta_test and executed_tool_call_replay_test),
  so `cargo test` could not compile several suites. Fixed in the
  pushed agent_core branch (support/mod.rs allows dead_code for
  shared fixtures; the mut/import removals are one-liners).
  Full default run after the fix: 495 passed, 0 failed (32 suites).
- core-agent-assemble fix (same PR): scripts/build-agent-bindings.sh
  (and siblings build-docgen-bindings.sh,
  build-classifier-bindings.sh) hardcoded the library path as
  $RUST_ROOT/target/$TARGET_ARCH/release/*.so, but cargo emits
  workspace artifacts to the superproject target/ dir
  (cargo metadata target_directory), so UniFFI bindgen failed
  with `No such file or directory` after a successful NDK build.
  Scripts now resolve TARGET_DIR via cargo metadata. Verified
  locally end-to-end: ANDROID_HOME set, script exit 0,
  `Agent bindings build complete.` (Regenerated .so reverted:
  CI rebuilds it; avoiding binary churn in the PR.)
- CI path filter fix (same PR): the `changes` job's rust filter
  pattern third_party/agent_core/**/* does not match the bare
  gitlink path third_party/agent_core, so pin bumps (and this PR)
  silently skipped rust-agent-core. Added the exact gitlink path
  (rust and agent_assemble filters) and ci.yml to the rust filter.

## Notes for Sean / ENC-308 follow-up

- No Linear access from the agent environment; this file is the
  verdict record and the PR description carries the same verdicts
  (Fixes ENC-309) — the ENC-309 comment/status update is still
  manual. PR opened at Sean's request while on PTO.
  ENC-308 note:
  its deferred red-tests follow-up was this suite; baseline on
  pre-ENC-308 main 6cadf23 already showed the same 3/3 — confirmed
  not an ENC-308 regression.
- If the submodule is bumped to agent_core main, cb314c8 already
  contains the upstream equivalent of this fix plus its own CI job;
  reconcile then instead of carrying this patch forward.
- No merges were attempted (investigation ran Wed 13:xx
  America/New_York, inside the Mon-Fri 09:00-17:00 no-merge window,
  and Sean was on PTO). PR is open for review on return.
