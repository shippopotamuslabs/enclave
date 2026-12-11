# Enclave

Enclave is an Android app that runs AI models on the phone itself. Chat, dictation, image generation, and an agent runtime, with the model files stored on the device and the inference done locally. Cloud providers plug in through your own API keys when you want them: chat, image generation, and video generation at eight providers. Sean Brown builds it under Shippopotamus Labs. The source is public because the app is the portfolio piece and because anyone who wants it can build it.

## What it does

- Chat with models that run on the device. The download feature pulls GGUF model files from Hugging Face, checks each file against a recorded SHA-256 hash, and stores it on the phone. The catalog lives in `model_config.json` at the repo root.
- Two inference engines. LiteRT-LM serves the models it supports. A llama.cpp build with Arm KleidiAI kernels serves GGUF models and picks NEON or SVE code paths for the CPU it finds.
- Dictation through Whisper. The app records audio and transcribes it on the device through whisper.cpp, wired in through the whisper-android library.
- Image generation in the Studio screens. Two on-device backends do the work: a diffusion engine written for Qualcomm QNN hardware, and an MNN CPU pipeline (CLIP, UNet, and VAE) that runs on any supported phone. Generation runs in a foreground service, so a long job keeps running with the screen off.
- Multi-model pipelines. A Mixture-of-Agents worker runs several models against one prompt in stages, with a foreground inference service reporting progress.
- An agent loop with tool calls, written in Rust. It repairs malformed tool calls, compacts context when a session fills up, and keeps session accounting in one implementation.
- Text-to-speech playback through a media foreground service.
- Document generation, extraction, and validation through a second Rust core.
- Accounts and sync for anyone who wants them. Firebase Auth handles sign-in, Firestore holds synced data in encrypted form (see the vault below), and TypeScript functions in `functions/` run the server side. Crash reports go to Crashlytics. The inference contract in `contracts/INFERENCE_RULES.md` sets on-device inference as the default and treats cloud model providers as opt-in, with the user supplying their own API keys.
- Zero-knowledge encryption, built around a vault password you set. The password derives the key that unwraps the app's data encryption key. The derived key lives in memory only and is never stored anywhere: the phone stores the wrapped key (optionally bound to biometrics through Android Keystore), and the cloud stores a derivation salt and ciphertext. Data encrypts with AES-GCM on the device before it syncs, and local data encrypts at rest the same way, so Firestore holds ciphertext it cannot read. Sync runs only while the vault is unlocked. Lose the vault password and the synced data stays unreadable, by design.
- Bring your own key (BYOK) for cloud models. Eight providers wire in. You paste a provider key in Settings; the app fetches that provider's model list, and you assign default models per job.

- Studio media generation through the same keys. Image and video jobs dispatch to cloud providers (fal.ai carries image and video models; Google carries Veo video) or to the on-device image backends, per assignment. Generated assets land in the app's media library.

The eight BYOK providers, by what each one carries:

| Provider | Chat | Media generation | Realtime voice |
| --- | :---: | :---: | :---: |
| Anthropic | Yes |  |  |
| OpenAI | Yes |  | Yes |
| OpenRouter | Yes |  |  |
| xAI | Yes |  | Yes |
| Google | Yes | Yes (Veo video) | Yes |
| Z.ai | Yes |  |  |
| DeepSeek | Yes |  |  |
| fal.ai |  | Yes (image and video) |  |

## Status and distribution

There is no Play Store listing for Enclave, and there will not be one. This repo is the distribution channel. You build the APK from source and install it on your own phone.

A desktop companion is in progress in `desktop/`. It is a Rust workspace: an Iced app in four crates (presentation, domain, data, inference) that runs the same `agent_core` loop as the phone. It is unfinished. Local inference is the first problem being worked on and does not run yet. The design shares chats and data with the phone across devices, through the same vault-encrypted sync described above.

The build files say version 1.0, versionCode 1. One developer builds and maintains the app, and work is active.

The APK targets arm64 hardware running Android 14 (API 34) or newer. The build ships the arm64-v8a ABI only, so x86_64 emulators cannot run it.

## Architecture

The build has 20 Gradle modules plus one composite build. Dependencies point inward to `:core:domain`, which holds the domain models and the ports other modules implement. Feature, data, and native modules adapt storage, network, hardware, and UI around those ports, and `:core:domain` imports no Android framework types. `contracts/gospel/ARCHITECTURE-GOSPEL.md` (pinned submodule) states the shared rule set; `contracts/ARCHITECTURE_RULES.md` records Enclave's module graph and local rules.

Module map, by layer:

| Layer | Modules | Notes |
| --- | --- | --- |
| App shell | `:app` | applicationId `com.browntowndev.enclave` |
| Core | `:core:domain`, `:core:application`, `:core:infrastructure:data`, `:core:infrastructure:inference`, `:core:infrastructure:agent`, `:core:infrastructure:docgen`, `:core:infrastructure:logging`, `:core:presentation:ui`, `:core:support:testing`, `:detekt-rules` | `:core:infrastructure:data` carries the Room database; `:core:infrastructure:inference` carries provider/engine adapters. `:detekt-rules` carries custom detekt rules |
| Features | `:feature:chat`, `:feature:chat-inference-service`, `:feature:studio`, `:feature:studio-generation-service`, `:feature:moa-pipeline-worker`, `:feature:download`, `:feature:history`, `:feature:settings`, `:feature:onboarding` | One module per feature area, including the three foreground-service modules |
| Native | `:llama-android`, `:local-image-gen-android` | llama.cpp JNI bridge, and the QNN and MNN image generation engines |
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

- JDK 17. The build files set a Java 17 toolchain throughout.
- Android SDK with the API 37 platform. The app compiles against SDK 37 and targets SDK 36.
- The Android NDK version set by `enclave.ndkVersion` in `gradle.properties`. `:llama-android`, `:local-image-gen-android`, the binding scripts, and CI all read that one pin.
- CMake 3.22.1, installable through the Android SDK manager. The native modules name that version.
- Git, for the clone and the submodules.
- An arm64 phone or tablet running Android 14 or newer, if you want to install the result.

Gradle comes from the wrapper (Gradle 9.8.1, Android Gradle Plugin 9.4.1, Kotlin 2.3.21). Rust is not required to build the app. Regenerating the UniFFI bindings takes a Rust toolchain (the crates set rust-version 1.78, edition 2021) and the same pinned NDK. That workflow sits at the end of this document.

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

   Deleting `app/google-services.json` picks the other build shape: the build skips both plugins and still produces an APK, and the app runs with Firebase dark. On-device chat, dictation, image generation, and BYOK providers work. Sign-in stays signed out, Firestore sync stays off, Crashlytics sends nothing, and Analytics sends nothing. A file from your own Firebase project, with the package name `com.browntowndev.enclave`, also works in its place.

3. Fetch the pinned native source trees for the llama build:

   ```
   scripts/fetch-native-deps.sh
   ```

   The script downloads llama.cpp at tag `b8241` plus the tracked I8MM runtime patch in `llama-android/patches/`, and KleidiAI at `v1.22.0`, into `third_party/`. Neither tree is a submodule or a commit. The SVE llama library ships in the repo at `llama-android/src/main/jniLibs/arm64-v8a/libllama-jni-sve.so`; the NEON library is built by CMake from the fetched trees on every build. The script also fetches `stb_image.h` (pinned, v2.30) into `local-image-gen-android/src/main/cpp/engine/thirdparty/stb/` — the diffusion engine's one hard dependency in that gitignored directory. The optional deps that live there (MNN, tokenizers-cpp, xtensor) stay manual checkouts; without them the engine builds with those runners stubbed.

4. Build the debug APK:

   ```
   ./gradlew :app:assembleDebug
   ```

5. The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r` and that path, or copy it to the phone and open it there. Android may ask you to allow installs from your file manager or from adb.

Debug builds sign with the standard debug key, so they install anywhere. Release builds sign with a keystore that stays off this repo (`.keystore/` is gitignored, and the passwords sit in the author's `local.properties`), so the release variant stops at signing for anyone else. The sideload path is the debug build.

On first launch the app offers model downloads. Sizes run large. The first entry in `model_config.json`, MiniCPM-V-4.6 1.3B, is 811,591,648 bytes, and the hash check runs on download and on cold start.

## Cold clone status

This repo builds the author's phone builds today. A public cold clone hits gaps that the author's working tree papers over. They are listed here so nobody has to discover them from stack traces.

- `.gitmodules` points every submodule at a public HTTPS URL. `third_party/agent_core`, `third_party/docgen_core`, and `third_party/whisper-android` use `https://github.com/shippopotamuslabs/{repo}.git`; `third_party/whisper.cpp` uses the public ggml-org upstream; `contracts/gospel` uses `https://github.com/shippopotamuslabs/gospels.git`. A public `git clone --recursive` needs no private credentials for those pins. The whisper-android composite build is wired into `settings.gradle.kts` without a condition, and `:app` depends on its artifacts, so Gradle still needs that submodule checked out at the recorded gitlink.
- `third_party/llama.cpp` and `third_party/kleidiai-1.22.0` are absent from the repo and are not submodules. `scripts/fetch-native-deps.sh` fetches both at pinned revisions (llama.cpp `b8241`, KleidiAI `v1.22.0`) and applies the tracked I8MM runtime patch from `llama-android/patches/`. `:llama-android` skips its CMake build when llama.cpp is missing, and its build file registers a packaging check that requires both llama JNI libraries: the NEON library comes from the CMake build, and the SVE library is checked in at `llama-android/src/main/jniLibs/arm64-v8a/libllama-jni-sve.so`. A clone that ran the fetch script passes the check.
- `build-kleidiai.sh` builds the SVE and NEON llama variants into `llama-android/src/main/jniLibs/`. Its header calls the script optional for development builds. It reads the SDK location from `ANDROID_HOME` or `local.properties` and wants the same NDK version the module pins.
- The diffusion engine in `:local-image-gen-android` reads `QNN_SDK_ROOT`, or `qnn.sdk.dir` in `local.properties`, and falls back to a hardcoded path from the author's machine. The QNN runtime libraries the engine loads at runtime sit in `src/main/assets/qnnlibs/`, which holds only a `.gitkeep` in this repo. The Qualcomm SDK section above covers the account, the download, and the sync script that fills the directory. The MNN CPU backend carries no SDK dependency; it needs its model package in app-private storage.
- `:core:infrastructure:docgen` ships its UniFFI bindings as source, and the compiled library is checked in at `core/infrastructure/docgen/src/main/jniLibs/arm64-v8a/libdocgen_core.so`, so a clone receives it and docgen calls load at runtime. `scripts/build-docgen-bindings.sh` rebuilds the library from `third_party/docgen_core`.
- `vulkan_sdk.sh` at the repo root is an empty file.
- `.github/workflows/` holds a CodeQL workflow whose Analyze job currently fails, and a GitHub Actions pipeline waiting in a pull request. `app/build.gradle.kts` applies the Google Services and Crashlytics plugins only when `app/google-services.json` exists, so a clone that deletes the file builds with Firebase dark. The file itself is committed in the repo, and CI builds against the committed copy.

## Tests

The repo carries 867 unit test files. Suites concentrate in `:core:domain` (267 files), `:core:infrastructure:data` (199), `:core:infrastructure:inference` (184), and `:feature:chat` (73). Tests run on JUnit 5, with Robolectric for the Android-facing ones and Turbine for flows, per `contracts/UNIT_TESTING.md`.

Run the unit tests with:

```
./gradlew test
```

For example, `./gradlew :app:testDebugUnitTest` runs the app module unit tests.

Instrumented tests exist in `:app`, and the app build file disables the `connected*AndroidTest` tasks, so device test runs take manual re-enabling.

Landing is tiered by blast radius (see `contracts/AGENTFLOW.md`): Tier 0/1 changes land directly on `main` via `scripts/gland`, while Tier 2 changes require a pull request. Preview the tier of your uncommitted changes before landing or opening a PR:

```
python3 .github/actions/blast-radius/classify.py --config .github/agentflow.yml --base origin/main --working-tree
```

It prints `tier=N`.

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
