# libsqlite_vec.so — vendored sqlite-vec (ENC-496)

`libsqlite_vec.so` in this directory is the upstream **sqlite-vec 0.1.9**
loadable Android aarch64 build, renamed from `vec0.so` (`SQLiteVecInstaller.kt`
loads it by that file name and calls the `sqlite3_vec_init` entry point).

Provenance:

- Upstream release: asg017/sqlite-vec v0.1.9
- Asset: `sqlite-vec-0.1.9-loadable-android-aarch64.tar.gz`, sha256
  `76f60d4d2d89d2e5070ef8f1868c52b140a10200dbe98b0c2ca7a4d02d483eaa`
  (matches the release `checksums.txt`)
- Inner `vec0.so` (this file, before rename) sha256:
  `3083712f52da27a172469b34d1b82fe8388f2c76bc822b85ceaaed9f8e460c74`
- Byte-identical to the tarball formerly committed at repo root in
  `c888459a` (deleted in `975e25a8` before any build wiring landed).

Do not delete or rename. Shipping it missing from the APK makes
`SQLiteVecInstaller` throw `Unable to find libsqlite_vec.so in installed APK
sources` at database creation, i.e. at app launch. The
`verifySqliteVecPackaging` task in `app/build.gradle.kts` fails the build
when this library is absent from any variant's merged native libs. To
upgrade sqlite-vec, bump the version and both checksums above together.
