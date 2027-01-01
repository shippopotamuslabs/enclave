# libagent_core.so / libclassifier_core.so — x86_64 emulator builds

The two libraries in this directory are the x86_64 twins of the vendored
aarch64 builds in `../arm64-v8a/`. They exist so debug builds can run on
x86_64 emulators; release builds stay arm64-only and never package these
files. The checked-in Kotlin UniFFI bindings are shared with the arm64
builds and are not regenerated for this ABI.

Provenance:

- Crates: `agent_core` (`third_party/agent_core`, submodule) and
  `classifier_core` (`third_party/classifier_core`), built with
  `TARGET_ARCH=x86_64-linux-android` through the thin wrappers
  `scripts/build-agent-bindings.sh` and
  `scripts/build-classifier-bindings.sh`, whose shared logic lives in
  `scripts/rust-bindings-shared.sh`.
- Toolchain: the pinned NDK from `gradle.properties`
  (`enclave.ndkVersion=30.0.16248370`), linker
  `x86_64-linux-android34-clang`, with
  `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384` (16 KB page
  alignment, same as the arm64 builds). Every PT_LOAD segment has
  p_align 0x4000 and `e_machine` is EM_X86_64 (62).
- Rebuild:

  ```sh
  rustup target add x86_64-linux-android
  TARGET_ARCH=x86_64-linux-android scripts/build-agent-bindings.sh
  TARGET_ARCH=x86_64-linux-android scripts/build-classifier-bindings.sh
  ```

  Non-default arches skip the uniffi bindgen step, so running these
  never touches the Kotlin bindings or the arm64-v8a libraries.
- File sha256 (as built 2027-01-01):
  - `libagent_core.so`: `3ea280b4bd2590da17a6ca5f7f9ab5f3b3c10e0e9a7bd8314385a233d7b8ae10`
  - `libclassifier_core.so`: `ff5279a345dca152b3e010eb4554b06cded032e39d1836055319ef83625b1d2a`
