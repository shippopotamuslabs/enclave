# libsqlite_vec.so — x86_64 emulator build (sqlite-vec 0.1.9)

`libsqlite_vec.so` in this directory is the x86_64 twin of the vendored
aarch64 build in `../arm64-v8a/` (see that README for the full history).
It exists so debug builds can run on x86_64 emulators; release builds
stay arm64-only and never package this file.

Provenance:

- Upstream source: asg017/sqlite-vec v0.1.9, tag commit
  `e9f598abfa0c06b328d8fe5da9c3760cce74be10`; source tarball
  `https://codeload.github.com/asg017/sqlite-vec/tar.gz/refs/tags/v0.1.9`,
  sha256 `9823e737d9934dcbe85dff75d3fca81018a9beee803d70fa77b16faab5d61dc9`
  (verified against the download before building).
- Rebuilt locally 2027-01-01 with the pinned NDK 30.0.16248370:
  `x86_64-linux-android34-clang` (target x86_64-linux-android34),
  following the upstream Makefile loadable recipe
  (`-fPIC -shared -Wall -Wextra -Ivendor/ -O3 sqlite-vec.c -lm`)
  plus `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`.
  `sqlite3ext.h`/`sqlite3.h` were vendored from
  sqlite-amalgamation-3450300 (the pin in upstream `scripts/vendor.sh`)
  and `sqlite-vec.h` generated from `sqlite-vec.h.tmpl`. The result was
  stripped with `llvm-strip --strip-unneeded` after symbol verification
  (`sqlite3_vec_init` and `sqlite3_api` present). Every PT_LOAD segment
  has p_align 0x4000, and `e_machine` is EM_X86_64 (62).
- This file (stripped, renamed from `vec0.so`) sha256:
  `2c5de67932576afa44db105bd73f18a4e6acda94c797737bfcd76a22214544c7`

The `verifySqliteVecPackaging` task in `app/build.gradle.kts` accepts
this x86_64 file (e_machine 62) but still requires an AArch64
(libsqlite_vec.so, e_machine 183) file in every variant.
