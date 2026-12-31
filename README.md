# Enclave

Enclave is an AI assistant and agent platform for Android. It chats, writes, generates media, remembers, and does tool-using agent work. Most of that runs on cloud models reached through Enclave's own backend: the app signs you in, the backend serves inference with provided keys, and your own API keys can override them per provider. Models also run on the phone itself when you want local inference. The feature that ties it together is cloud coding environments: the agent can open a real Linux environment, write and run code, build documents, and work with your GitHub repositories, then hand the results back to the phone. Sean Brown builds it under Shippopotamus Labs. The source is public because the app is the portfolio piece and because anyone who wants it can build it.

## What it does

- Chat with models that run on the device. The app ships curated on-device model packs; each pack is checked against a recorded SHA-256 hash and stored on the phone. The catalog lives in `model_config.json` at the repo root.
- Two inference engines. LiteRT-LM serves the models it supports. A llama.cpp build with Arm KleidiAI kernels serves GGUF models via a single NEON build (armv8.2-a+dotprod+fp16+i8mm) on every CPU.
- Voice input. The app records audio and transcribes it through a cloud speech-to-text service reached through the backend, so transcription quality does not depend on the phone's hardware.
- Image generation in the Studio screens. Two on-device backends do the work: a diffusion engine written for Qualcomm QNN hardware, and an MNN CPU pipeline (CLIP, UNet, and VAE) that runs on any supported phone. Generation runs in a foreground service, so a long job keeps running with the screen off.
- Multi-model pipelines. A Mixture-of-Agents worker runs several models against one prompt in stages, with a foreground inference service reporting progress.
- An agent loop with tool calls, written in Rust. It repairs malformed tool calls, compacts context when a session fills up, and keeps session accounting in one implementation.
- Text-to-speech playback through a media foreground service.
- Document generation, extraction, and validation through a second Rust core.
- A cloud backend the client actually goes through. Firebase Auth handles sign-in, Firestore holds synced data, and TypeScript functions in `functions/` run the server side. The client never calls a model provider directly and never knows whether a provided key or one of yours served a request: every provider call, search, transcription, and voice job is proxied through the functions, which pick the key. Cloud features require sign-in. Local models work without ever signing in. Crash reports go to Crashlytics.
- Cloud coding environments. Through the CAC daemon, the agent gets a real Linux environment per session (Python for documents and data work, Node/TypeScript alongside), with GitHub connected through a GitHub App installation. The agent writes and runs code there, produces files such as Word documents, and the results sync back into the app's Library. Document work the user asks for happens in the environment, not in a toy in-app generator.
- Encryption at rest. Synced data is stored encrypted (AES-GCM) under per-user keys wrapped by Google Cloud KMS. Decryption happens only inside the backend functions: the client holds no key that can read synced data, Firestore sync pages in changes, and the client calls the functions to decrypt on demand. The reason is the agent platform itself: a cloud agent loop cannot do its work on data the backend is cryptographically barred from reading. Local data stays encrypted under a device key held in Android Keystore.
- Bring your own key (BYOK) as an override. Cloud models work out of the box on provided keys. If you paste your own provider key in Settings, it takes precedence over the provided key for that provider, and you assign default models per job.

- Studio media generation through the same keys. Image and video jobs dispatch to cloud providers (fal.ai carries image and video models; Google carries Veo video) or to the on-device image backends, per assignment. Generated assets land in the app's media library.

The providers the backend serves today: OpenRouter for chat (including OpenAI models, reached only through OpenRouter), Meta for chat and streaming speech-to-text, xAI for chat, and fal.ai for image and video generation. The model catalog is data-driven and refreshed server-side; Settings shows three tabs, Enclave Cloud, BYOK, and Local, and the enabled-models screens are built from the served catalog rather than a list baked into the app.

## Status and distribution

There is no public Play Store listing for Enclave, and there will not be one. Releases ship as APKs on GitHub Releases, and the author also runs Play internal testing. You can always build the APK from source and install it on your own phone.

A desktop companion is in progress in `desktop/`. It is a Rust workspace: an Iced app in four crates (presentation, domain, data, inference) that runs the same `agent_core` loop as the phone. It is unfinished. Local inference is the first problem being worked on and does not run yet. The design shares chats and data with the phone across devices, through the same encrypted sync described above, and the longer-term direction is one agent loop with two hosts: on the device for local models, and in the cloud for cloud models.

Release builds take their version from the release pipeline; the current release is v1.2.8. One developer builds and maintains the app, and work is active.

The APK targets arm64 hardware running Android 14 (API 34) or newer. The build ships the arm64-v8a ABI only, so x86_64 emulators cannot run it.

## Architecture

The build has 26 Gradle modules plus one composite build. Dependencies point inward to `:core:domain`, which holds the domain models and rules. The ports other modules implement live in `:core:application`, alongside the use cases. Feature, data, and native modules adapt storage, network, hardware, and UI around those ports, and `:core:domain` imports no Android framework types. The pinned `contracts/gospel/` submodule's task router (`contracts/gospel/AGENTS.md`) routes to the shared rule set; `contracts/ARCHITECTURE_RULES.md` records Enclave's module graph and local rules.

Module map, by layer:

| Layer | Modules | Notes |
| --- | --- | --- |
| App shell | `:app` | applicationId `com.browntowndev.enclave` |
| Core | `:core:domain`, `:core:application`, `:core:infrastructure:data`, `:core:infrastructure:inference`, `:core:infrastructure:agent`, `:core:infrastructure:docgen`, `:core:infrastructure:toolsearch`, `:core:crash-boundary`, `:core:support:debuglog`, `:core:support:notifications`, `:core:presentation:ui`, `:core:support:testing`, `:detekt-rules` | `:core:infrastructure:data` carries the Room database; `:core:infrastructure:inference` carries provider/engine adapters; `:core:infrastructure:toolsearch` carries the tool-search resolver core. `:core:crash-boundary` carries the crash-boundary wrapper, `:core:support:notifications` carries shared notification helpers. `:detekt-rules` carries custom detekt rules |
| Features | `:feature:chat`, `:feature:chat-inference-service`, `:feature:studio`, `:feature:studio-generation-service`, `:feature:moa-pipeline-worker`, `:feature:download`, `:feature:history`, `:feature:settings`, `:feature:onboarding` | One module per feature area, including the three foreground-service modules |
| Native | `:llama-android`, `:local-image-gen-android` | llama.cpp JNI bridge, and the QNN and MNN image generation engines |
| Benchmark | `:macrobenchmark` | AndroidX macrobenchmark variants for the app shell |
| Composite build | `third_party/whisper-android` | Substituted for the published Maven coordinates during development |

Three Rust codebases sit under the Kotlin:

| Crate | Job |
| --- | --- |
| `agent_core` | The agent loop: the turn state machine, context compaction at 80 percent full (Micro, then FIFO, then ArtifactSquash, then an LLM summary), tool-call repair with fuzzy name matching, guardrails, and session accounting. The plan in `plans/FEAT-agent-core-rust/` states the goal plainly: one agent loop implementation, Android first, with plain Rust traits exposed so a desktop host can run the same loop later |
| `docgen_core` | Document generation, extraction, and schema validation. `:core:infrastructure:docgen` wraps it |
| `classifier_core` | Classifies search intent from an embedding vector. Its source lives in this repo at `third_party/classifier_core` |

A fourth Rust codebase sits beside the Android app: the desktop companion in `desktop/`, a four-crate Cargo workspace (presentation, domain, data, inference) under the root `Cargo.toml`. It consumes `agent_core` directly, with no UniFFI boundary in between. See Status and distribution for its state.

Kotlin reaches the Rust through UniFFI-generated bindings. The generated Kotlin bindings and the compiled libraries for `agent_core` and `classifier_core` are checked into `:core:infrastructure:agent`, so a normal app build never runs Cargo. The binding policy is written down in `core/infrastructure/agent/README.md`.

Long work runs outside the UI. Foreground services carry the chat inference session, the Mixture-of-Agents pipeline, Studio generation, and TTS playback, and WorkManager carries resumable background state between the services and the screens. Android gives a dataSync foreground service a 6-hour cumulative budget, so the workers checkpoint and resume.

`contracts/` holds Enclave's local contracts (data layer, inference, desktop, Enclave UI specs, worked testing examples); the shared Shippopotamus gospels live in the pinned `contracts/gospel/` submodule and are canon for architecture, code style, testing, palette, Compose, button shape, glass bars, and voice (Wumbo). `AGENTS.md` routes each task to the gospel or local contract that covers it.

## What you need to build it

- JDK 21. The build files set a Java 21 toolchain throughout (the Gradle daemon also uses JDK 21; the test JVM launcher stays on JDK 25 per ENC-617).
- Android SDK with the API 37 platform. The app compiles against SDK 37 and targets SDK 36.
- The Android NDK version set by `enclave.ndkVersion` in `gradle.properties`. `:llama-android`, `:local-image-gen-android`, the binding scripts, and CI all read that one pin.
- CMake 3.22.1, installable through the Android SDK manager. The native modules name that version.
- Git, for the clone and the submodules.
- An arm64 phone or tablet running Android 14 or newer, if you want to install the result.

Gradle comes from the wrapper (Gradle 9.8.1, Android Gradle Plugin 9.5.3, Kotlin 2.5.0). Rust is not required to build the app. Regenerating the UniFFI bindings takes a Rust toolchain (the crates set rust-version 1.78, edition 2021) and the same pinned NDK. That workflow sits at the end of this document.

### The Qualcomm SDK, for Studio image generation

Studio image generation has two on-device backends, picked by a domain use case:

| Backend | Hardware | Models | What it needs |
| --- | --- | --- | --- |
| QNN NPU | Qualcomm Hexagon NPU | SD 1.5; SDXL on Snapdragon Gen 3 and up | The QAIRT SDK and its runtime libraries (below) |
| MNN CPU | Any supported phone CPU | SD 1.5 | A model package in app-private storage. No vendor SDK |

The primary diffusion engine in `:local-image-gen-android` runs on Qualcomm QNN hardware, and its SDK comes from Qualcomm under a Qualcomm account. The app builds and runs with the SDK absent; the engine compiles with its QNN path dark, and the MNN CPU backend plus any BYOK cloud providers still serve Studio generation. The MNN backend needs model packages only, no vendor SDK. To give the QNN engine its runtime:

1. Create a free account (a Qualcomm ID) at developer.qualcomm.com, and accept the Qualcomm AI Engine Direct license agreement when the site offers it. Downloads stay closed until the license is accepted.
2. Download the Qualcomm AI Runtime (QAIRT) SDK through the Qualcomm Package Manager or the Qualcomm software center. The build files name version **2.47.0.260601**. A default Linux install extracts to `/opt/qcom/aistack/qairt/2.47.0.260601`.
3. Point the build at the SDK: set the `QNN_SDK_ROOT` environment variable, or add `qnn.sdk.dir=<path>` to `local.properties`. The CMake files also try the default `/opt` path on their own.
4. Copy the QNN runtime libraries into the app with `scripts/sync-qnn-jniLibs.sh`. The script fills `local-image-gen-android/src/main/assets/qnnlibs/` from your SDK install. That directory holds only a `.gitkeep` in this repo; the libraries total about 221 MB and load via dlopen at runtime, and Qualcomm's SDK license governs what you may pass on.

## Build from a cold clone

1. Clone the repo and look at the submodules before you run Gradle. The cold clone section below lists what `.gitmodules` still points at and which native trees are absent. Read it first; it will save you a confusing configuration error.

2. The repo commits `app/google-services.json` (the author's Firebase project, `enclave-497101`), so a clone builds against that backend with no setup. The file is not a secret: it names a project and holds an Android API key that is app-restricted in Google Cloud Console, and the Firestore and Storage rules are the real gate. The build reads the file at configuration time and applies the Google Services and Crashlytics plugins when it is present, so sign-in, Firestore sync, Crashlytics, and Analytics reach the backend the file names.

   Deleting `app/google-services.json` picks the other build shape: the build skips both plugins and still produces an APK, and the app runs with Firebase dark. On-device chat, image generation, and local models work. Sign-in stays signed out, Firestore sync stays off, Crashlytics sends nothing, and Analytics sends nothing. A file from your own Firebase project, with the package name `com.browntowndev.enclave`, also works in its place.

3. Fetch the pinned native source trees for the llama build:

   ```
   scripts/fetch-native-deps.sh
   ```

   The script downloads llama.cpp at tag `b8241` plus the tracked I8MM runtime patch in `llama-android/patches/`, and KleidiAI at `v1.22.0`, into `third_party/`. Neither tree is a submodule or a commit. The llama JNI library is built by CMake from the fetched trees on every build (single NEON variant, ENC-629). The script also fetches `stb_image.h` (pinned, v2.30) into `local-image-gen-android/src/main/cpp/engine/thirdparty/stb/`, the diffusion engine's one hard dependency in that gitignored directory. The optional deps that live there (MNN, tokenizers-cpp, xtensor) stay manual checkouts; without them the engine builds with those runners stubbed.

4. Build the debug APK:

   ```
   ./gradlew :app:assembleDebug
   ```

5. The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r` and that path, or copy it to the phone and open it there. Android may ask you to allow installs from your file manager or from adb.

Debug builds sign with the standard debug key, so they install anywhere. Release builds sign with a keystore that stays off this repo (`.keystore/` is gitignored, and the passwords sit in the author's `local.properties`), so the release variant stops at signing for anyone else. The sideload path is the debug build.

On first launch the app offers the on-device model packs. Sizes run large, and the hash check runs on download and on cold start.

## Cold clone status

CI proves the cold-clone build path from a fresh checkout. A manual local build still needs the items listed under "A manual local build still needs" below.

### What CI proves

- The `assemble-debug` job in `.github/workflows/ci.yml` runs from a fresh checkout on the nightly schedule and on manual dispatch. The job checks out the repo, fetches the submodules with `./.github/actions/fetch-submodules`, runs `scripts/fetch-native-deps.sh`, and builds with `./gradlew assembleDebug`. That proves a cold clone needs no state from the author's machine for the debug build. The unit-test legs elsewhere in the same workflow run that checkout and fetch-submodules sequence on pull requests and pushes to `main`.
- `app/google-services.json` is committed in this repo. CI builds against the committed copy. `app/build.gradle.kts` applies the Google Services and Crashlytics plugins only when that file exists. A clone that deletes the file builds with Firebase dark.
- CodeQL runs on a Friday schedule only, by design (ENC-423 and ENC-555; see `.github/workflows/codeql.yml`). The workflow does not run on pushes or pull requests. The scheduled CodeQL failure is tracked in ENC-1056.

### A manual local build still needs

- Submodule pins checked out. `.gitmodules` points every submodule at a public HTTPS URL. `third_party/agent_core`, `third_party/docgen_core`, and `third_party/whisper-android` use `https://github.com/shippopotamuslabs/{repo}.git`; `third_party/whisper.cpp` uses the public ggml-org upstream; `contracts/gospel` uses `https://github.com/shippopotamuslabs/gospels.git`. A public `git clone --recursive` needs no private credentials for those pins. The whisper-android composite build is wired into `settings.gradle.kts` without a condition, and `:app` depends on its artifacts, so Gradle still needs that submodule checked out at the recorded gitlink.
- `third_party/llama.cpp` and `third_party/kleidiai-1.22.0` are absent from the repo and are not submodules. `scripts/fetch-native-deps.sh` fetches both at pinned revisions (llama.cpp `b8241`, KleidiAI `v1.22.0`) and applies the tracked I8MM runtime patch from `llama-android/patches/`. `:llama-android` skips its CMake build when llama.cpp is missing, so a clone that has not run the fetch script builds an APK without the llama JNI library and llama inference fails to load at runtime.
- `build-kleidiai.sh` refreshes `libc++_shared.so` in `llama-android/src/main/jniLibs/` from the pinned NDK and builds the debug APK; the llama JNI library itself comes from the CMake build (single NEON variant). Its header calls the script optional for development builds. It reads the SDK location from `ANDROID_HOME` or `local.properties` and wants the same NDK version the module pins.
- The Qualcomm QAIRT SDK for the QNN engine. The diffusion engine in `:local-image-gen-android` reads `QNN_SDK_ROOT`, or `qnn.sdk.dir` in `local.properties`. If neither source sets a path, the build falls back to `/opt/qcom/aistack/qairt/2.47.0.260601`. That path is Qualcomm's default Linux install path for the SDK version the build files name. The Qualcomm SDK section above covers the account, the download, and the sync script that fills `src/main/assets/qnnlibs/`. The sync script does not use that /opt fallback, so set QNN_SDK_ROOT or qnn.sdk.dir in local.properties before running scripts/sync-qnn-jniLibs.sh. That directory holds only a `.gitkeep` in this repo, so the QNN runtime libraries stay absent until you run the sync script. The MNN CPU backend carries no SDK dependency; it needs its model package in app-private storage.
- Model packages for on-device inference and generation. The app offers the on-device model packs on first launch. A cold clone has no model packages until you download them.
- `:core:infrastructure:docgen` ships its UniFFI bindings as source, and the compiled library is checked in at `core/infrastructure/docgen/src/main/jniLibs/arm64-v8a/libdocgen_core.so`, so a clone receives it and docgen calls load at runtime. `scripts/build-docgen-bindings.sh` rebuilds the library from `third_party/docgen_core`.

## Tests

Suites concentrate in `:core:domain`, `:core:infrastructure:data`, `:core:infrastructure:inference`, and `:feature:chat`. Tests run on JUnit 5, with Robolectric for the Android-facing ones and Turbine for flows, per `contracts/UNIT_TESTING.md`.

Run the unit tests with:

```
./gradlew test
```

For example, `./gradlew :app:testDebugUnitTest` runs the app module unit tests.

Instrumented tests exist in `:app`, and the app build file disables the `connected*AndroidTest` tasks, so device test runs take manual re-enabling.

All changes land through a pull request (see `contracts/WORKFLOW.md`): a PR merges when its required checks are green. There is no requirement that the branch be up to date with `main`.

## Regenerating the Rust bindings

Skip this section unless you changed a Rust crate's public UniFFI types. The checked-in bindings cover normal development.

- `scripts/build-agent-bindings.sh` regenerates the `agent_core` bindings and library.
- `scripts/build-docgen-bindings.sh` does the same for `docgen_core`. The compiled library is checked into `core/infrastructure/docgen/src/main/jniLibs/arm64-v8a/`, so a clone builds `:core:infrastructure:docgen` without running Cargo. Run the script after changing docgen_core's UniFFI types, and commit the library with the generated bindings.
- `scripts/build-classifier-bindings.sh` does the same for `classifier_core`.

`core/infrastructure/agent/README.md` gives the requirements and the order of operations: the pinned NDK, `sdk.dir` set, `cargo test` in the crate, then the module build, with the Rust source change, the generated Kotlin, and the generated libraries committed together.

## Repository layout

| Path | Holds |
| --- | --- |
| `app/` | The application module and the manifest that declares the foreground services |
| `core/` | The domain and application layers, the infrastructure modules (data, inference, agent, docgen, logging), presentation UI, and support testing modules |
| `feature/` | One module per feature area, including the three service modules |
| `desktop/` | The Rust desktop companion: four crates (presentation, domain, data, inference) in the Cargo workspace rooted at the repo's `Cargo.toml`. Unfinished; local inference does not run yet |
| `llama-android/`, `local-image-gen-android/` | The two native inference engines and their JNI bridges |
| `third_party/` | The Rust crates and the submodule pointers: `agent_core`, `classifier_core`, `docgen_core`, `whisper-android`, `whisper.cpp` |
| `contracts/` | Enclave's local contracts (data layer, inference, desktop, Enclave UI specs, worked testing examples); the shared Shippopotamus gospels live in the pinned `gospel/` submodule and are canon for architecture, code style, testing, palette, Compose, button shape, glass bars, and voice (Wumbo) |
| `functions/` | The TypeScript Firebase functions, with `firebase.json` and the Firestore and Storage rules beside it at the root |
| `scripts/` | The binding generators, the image and classifier tooling, and the QNN sync scripts |
| `docs/`, `plans/` | Design documents and feature plans, including the Rust agent core plan and the threat and retention notes in `docs/profile_threat_model_retention.md` |

## License

0BSD license. Do whatever you want with the code. Just don't expect it to work or sue me.
