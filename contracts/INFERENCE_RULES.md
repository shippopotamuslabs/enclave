# INFERENCE_RULES.md

Scope: `:core:infrastructure:inference` and all model/runtime operations.
Enforce with `ARCHITECTURE_RULES.md`. Ports live in `:core:application`;
this module implements them. No model roster, version, or threshold in this
file is normative — build files, the model catalog, and probing code are.

## Engine routing (capabilities, not a fixed stack)

`InferenceFactoryImpl` resolves the engine per active model at inference time:

- **llama.cpp chat** — `.gguf` models via `LlamaInferenceServiceImpl` /
  `llama/JniLlamaEngine`, session-managed by `LlamaChatSessionManager` with
  lifecycle in `LlamaModelLifecycle`.
- **LiteRT chat** — LiteRT/LiteRT-LM formats via `LiteRtInferenceServiceImpl`
  and the `conversation/` LiteRt tool-call loop. Legacy TFLite/ML Kit are not
  chat engines.
- **Rust agent loop** — `RustLoopInferenceService` / `RustCompatibleInferenceService`
  where the active configuration selects the agent_core loop.
- **BYOK cloud** — API model configurations route through
  `ApiInferenceServiceBuilder`, which delegates by provider family to
  `AnthropicInferenceServiceFactory`, `GoogleInferenceServiceFactory`, or
  `OpenAiCompatibleInferenceServiceFactory`. Network calls happen only for
  explicitly configured BYOK models with user-provided credentials,
  resolved through application ports — never hard-coded, never a fallback
  for on-device failure.

Model files are selected from the catalog at runtime; integrity is verified
(SHA-256 verifier port) before use. Hardware delegation (accelerator/GPU/CPU
where the engine supports it) is a preference order, not a guarantee.

## Lifecycle invariants

- **On-device default.** Sessions are isolated per chat: KV/cache state is
  never shared across chat sessions.
- **One active on-device chat engine** at a time under `InferenceLockManager`;
  cancellation propagates (`CancellationException` out of generation, model
  stop/unload honored) — a cancelled turn must not leave a session half-open.
- **Unload is explicit:** model close/unload releases native sessions
  (`LlamaModelLifecycle`, LiteRT `close()`), including under memory pressure.
- **Watchdogs are signals, not doc constants.** Thermal state
  (`PowerManager` thermal status/headroom) and memory pressure
  (`ComponentCallbacks2.onTrimMemory`) may pause generation or unload
  inactive/draft models; the thresholds live in probing code
  (`DeviceMemoryProbePort` and engine lifecycle code). Don't invent numbers
  in docs or code review.
- UI consumes streams via hoisted ViewModel state (`StateFlow` +
  `collectAsStateWithLifecycle()`); inference work never runs on main.

## Context and thinking

Compaction/summarization bounds context before overflow; intermediate drafts
are not persisted as chat history — only the final answer (and its committed
prompt/transcript records) persist between turns. Refinement must not claim
increased confidence without new evidence.

## Safety layer

Block only procedural real-world harm; no ideological filtering or stock
refusal boilerplate. A blocked response never surfaces the original unsafe
text in UI (silent rewrite with a minimal indicator/reason affordance, per
the chat UI shield in `feature/chat`).

## Utility ONNX lane (sanctioned exception)

Embeddings and title generation run on ONNX Runtime outside the chat engine:

| Always | Never |
|---|---|
| `Dispatchers.IO`; outside the ON_DEVICE lock (parallel with chat) | Block UI thread or chat send path |
| Lazy-load once behind `Mutex` + `@Volatile`; CPU execution provider | Load at startup/per call; contend for the chat GPU |
| Silent deterministic fallback on any failure | Surface utility errors or fail the chat turn |
| Assets config (`model_config.json`) committed; binaries gitignored | Commit `.onnx`/tokenizer binaries |

Encoder–decoder utilities bound greedy decode by `max_output_tokens` and stop
at `eos_token_id`. The one-engine rule above governs chat, not this lane.

## Verification

`./gradlew :core:infrastructure:inference:assembleDebug`; lifecycle behavior
covered by the module's tests (e.g. `LlamaModelLifecycleTest`,
`LlamaChatSessionManagerTest`, conversation lifecycle tests); confirm with
`:core:infrastructure:inference:dependencies --configuration debugRuntimeClasspath`
that no Compose UI dependency entered the module.