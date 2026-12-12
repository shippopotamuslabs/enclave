# libsqlite_vec.so — vendored sqlite-vec (ENC-496, rebuilt ENC-644)

`libsqlite_vec.so` in this directory is a local rebuild of the upstream
**sqlite-vec 0.1.9** loadable extension for Android aarch64
(`SQLiteVecInstaller.kt` loads it by that file name and calls the
`sqlite3_vec_init` entry point). It is not the upstream prebuilt binary:
the upstream build aligns every PT_LOAD segment to 0x1000 (4 KB), which
fails to load on Android 15+ devices with 16 KB pages, so the binary
below was rebuilt from source with 0x4000 (16384) alignment.

Provenance:

- Upstream source: asg017/sqlite-vec v0.1.9, tag commit
  `e9f598abfa0c06b328d8fe5da9c3760cce74be10`; source tarball
  `https://codeload.github.com/asg017/sqlite-vec/tar.gz/refs/tags/v0.1.9`,
  sha256 `9823e737d9934dcbe85dff75d3fca81018a9beee803d70fa77b16faab5d61dc9`
- Rebuilt locally 2026-12-11 (ENC-644) with the pinned NDK
  30.0.16248370: `aarch64-linux-android34-clang` (target
  aarch64-linux-android34), following the upstream Makefile loadable
  recipe (`-fPIC -shared -Wall -Wextra -Ivendor/ -O3 sqlite-vec.c -lm`)
  plus `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`.
  `sqlite3ext.h` was vendored from sqlite-amalgamation-3450300 (the pin
  in upstream `scripts/vendor.sh`) and `sqlite-vec.h` generated from
  `sqlite-vec.h.tmpl`. The result was stripped with `llvm-strip
  --strip-unneeded` after symbol verification: the 102 defined dynamic
  symbols are identical to the upstream build's (including
  `sqlite3_vec_init`, `sqlite3_vec_numpy_init`,
  `sqlite3_vec_static_blobs_init` and `sqlite3_api`).
- This file (stripped, renamed from `vec0.so`) sha256:
  `9e4466ffb76afe965ce48ad54d5cb625380f1e26faa05c2b2929e6c7c340e698`
- The upstream checksums no longer apply to this file: asset
  `sqlite-vec-0.1.9-loadable-android-aarch64.tar.gz` sha256
  `76f60d4d2d89d2e5070ef8f1868c52b140a10200dbe98b0c2ca7a4d02d483eaa`
  and its inner `vec0.so` sha256
  `3083712f52da27a172469b34d1b82fe8388f2c76bc822b85ceaaed9f8e460c74`
  describe the upstream prebuilt (ENC-496), which this rebuild replaces.
  Every PT_LOAD segment of this file has p_align 0x4000.

Do not delete or rename. Shipping it missing from the APK makes
`SQLiteVecInstaller` throw `Unable to find libsqlite_vec.so in installed APK
sources` at database creation, i.e. at app launch. The
`verifySqliteVecPackaging` task in `app/build.gradle.kts` fails the build
when this library is absent from any variant's merged native libs or
when any PT_LOAD segment is aligned below 0x4000 (ENC-644). To upgrade
sqlite-vec, bump the version, rebuild from source with the 16 KB page
flags above (do not copy the upstream prebuilt), and update the sha256
above together.
