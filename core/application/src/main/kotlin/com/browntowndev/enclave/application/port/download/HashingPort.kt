package com.browntowndev.enclave.application.port.download

/**
 * Path-based file hashing for download verification.
 *
 * Retained as the injectable seam for the verifier/scanner callers (and the
 * tests that script hash results through it) rather than collapsed into the
 * infrastructure `File.sha256Hex()` extension: it takes paths, not `File`
 * (`:core:application` must not use `java.io.File`), and it owns the
 * MD5-Base64 encoding alongside SHA-256 hex. Callers already holding a
 * `File` in infrastructure may use the extension directly; both delegate
 * to the same streamed digest loop in `:core:infrastructure:data`.
 *
 * The seam is load-bearing for tests, not just production: the pack/file
 * verifier tests script results through fakes (including call-count
 * assertions that hashing is skipped at SIZE_ON_DISK depth) and fixture
 * packs carry constant expected SHAs that placeholder file bytes do not
 * hash to, so collapsing to direct extension calls would force a fixture
 * and test rewrite rather than a mechanical substitution (ENC-921 round 3
 * evaluation; revisit only as a deliberate test-fixture migration).
 */
interface HashingPort {
    fun calculateMd5(filePath: String): String

    fun calculateSha256(filePath: String): String
}
