# DESKTOP_RULES.md

Scope: the `desktop/` Rust workspace. Canon: gospel
`rust.md` and `engineering/principles.md`. This file keeps Enclave's crates,
data layer, inference transports, and visual tokens. Copy rules: gospel
`design/voice.md`.

## Crates and dependency direction

| Crate | Owns | May depend on |
|---|---|---|
| `enclave-desktop-domain` (`desktop/domain`) | Models + ports (`ChatRepository`, settings, `InferenceService`) | nothing desktop |
| `enclave-desktop-data` (`desktop/data`) | Repositories, SQLite/SQLCipher vault, settings persistence | domain |
| `enclave-desktop-inference` (`desktop/inference`) | `InferenceService` implementation (below) | domain, `agent_core` |
| `enclave-desktop` (`desktop`) | Iced shell, MVU presentation | domain, data, inference |

The workspace also builds `third_party/agent_core` and
`classifier_core`. Dependencies point inward only; UI never instantiates
concrete storage/cloud clients — it talks to domain ports.

## Presentation (Elm/MVU)

`EnclaveApp` (Model) + typed `Message` enum + centralized `update` returning
`Command<Message>` + pure `view`. Screen state lives in per-screen `*State`
structs owned by the app model. Screens live under `desktop/src/screens/`:
single-file modules, except chat, which is a directory module
(`screens/chat/{mod,state,input_bar,message_list,stats,thinking_*}.rs`);
shared widgets live in `src/widgets/`. New screens follow the shape of their
neighbors. Side effects (saves, inference) dispatch only from `update` via
`Command`; `view` functions do no IO or business logic.

## Data

All persistence sits behind domain traits in the data crate; raw rows/JSON/SQL
types never leak into domain or presentation — mapping is pure functions in
`data`. The vault is SQLCipher (`rusqlite`, bundled): Argon2id-derived key
passed via `PRAGMA key`, SQLCipher's own KDF disabled. Schema evolution uses
`rusqlite_migration` in `data/src/schema.rs`, guarded by `user_version` and
idempotent; extend the migration tests there (`apply_migrations_*`) with any
schema change. Heavy/file IO runs off the UI thread (`tokio` +
`spawn_blocking` for synchronous work).

## Inference

The presentation layer calls only the domain `InferenceService` port. The
inference crate wires `agent_core` (agent loop, tool-calling, compaction) to
pluggable transports, selected by model reference — mirroring Android's
`InferenceFactoryImpl`:

- `.gguf` → native llama.cpp engine (`llama_engine/`; optional `gpu` CUDA /
  `gpu-vulkan` features on the app crate).
- `api://` → gateway transport (`gateway_transport.rs`,
  `gateway_boundary.rs`, `gateway_sse.rs` in this crate): normalized
  `EnclaveTurnRequest` turns posted to the deployed `inferenceGateway`
  function with a Firebase ID token from the injected `GatewayTokenProvider`.
  A vault credential id selects the BYOK branch; its absence selects the
  Provided branch (server-side key). Local/self-hosted endpoints
  (`localhost`, `127.0.0.1`, `::1`, `*.local`) use the direct
  OpenAI-compatible transport (`api_transport.rs`) instead.
- Credentials: API keys and tokens never enter domain or presentation. The
  one exception is `api_credential_id` on `DesktopSettings`: an opaque,
  non-secret vault credential reference (not key material), kept there so
  the gateway branch selection survives restarts.

Generation streams back as message updates; blocking engine work stays off
the Iced UI loop.

## Style and errors

Errors are `Result` + `thiserror` enums in library crates; no
`unwrap()`/`expect()`/`panic!` for runtime errors in production code. Standard
Rust naming. The boundary rules in gospel `rust.md` apply; format with
`cargo fmt` and keep Clippy warning-free.

## Visual system (Neobrutalism)

All styling lives in `desktop/src/theme.rs` — never hard-code colors, borders,
or shadows in screens. Locked geometry: 2.0 borders, hard offset shadows
(`blur_radius = 0.0`), 4px radius, peach `COLOR_ACCENT`. Use the existing
`Neo*` styles (`NeoContainer`, `NeoButton`, `NeoInput`, `NeoScrollable`, …)
and promote repeated styling into `theme.rs` instead of inventing one-offs.
Product neo-brutalism only: no industrial/CRT terminal chrome, glassmorphism,
soft/blurred shadows, gradients, or landing-page layouts. Before restyling a
surface, note its change mode (new / extend / preserve) and reuse the tokens
and widgets already on that screen; small edits need no design document.

## Verification

```bash
cargo fmt --all -- --check
cargo clippy --workspace --all-targets   # zero warnings
cargo test --workspace                   # affected crate while iterating is fine
```

Structural/UI assertions belong in headless `cargo test`s; screenshots are a
capture-for-the-user signal (agent image interpretation is unreliable) —
recipes moved to `docs/tools/desktop-capture.md`. `./scripts/rustrover-inspect.sh --scope rust-workspace --fail-on WARNING`
is a local, advisory IDE inspection (not a CI gate; isolated JetBrains
sandbox by default, so the GUI can stay open) — run it for desktop work when
available and note skips.