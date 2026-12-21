package com.browntowndev.enclave.domain.util

import java.security.MessageDigest

/**
 * Lowercase hex encoding of these bytes, two digits per byte (ENC-921).
 *
 * Single home for the `%02x` formatting that was copy-pasted at every
 * digest/HMAC site; bytes are masked to `0xFF` first so negative bytes
 * render as their unsigned two-digit hex, matching the former copies.
 * Use this to hex-encode an already-computed digest — it does not hash.
 *
 * The streamed `File.sha256Hex()` variant is not here: `:core:domain`
 * must not use `java.io.File`, and the infrastructure modules that
 * stream files have no shared legal home, so each carries a thin
 * wrapper built on this primitive (`:core:infrastructure:data` in
 * `data.download`, `:core:infrastructure:inference` in
 * `inference`).
 */
fun ByteArray.toLowercaseHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

/** Lowercase hex SHA-256 of these bytes. */
fun ByteArray.sha256Hex(): String = MessageDigest.getInstance("SHA-256").digest(this).toLowercaseHex()

/** Lowercase hex SHA-256 of this string's UTF-8 bytes. */
fun String.sha256Hex(): String = toByteArray(Charsets.UTF_8).sha256Hex()

/** First 16 hex chars of the SHA-256 of these bytes (diagnostics correlation ids). */
fun ByteArray.shortSha256Hex(): String = sha256Hex().take(16)

/** First 16 hex chars of the SHA-256 of this string's UTF-8 bytes (diagnostics correlation ids). */
fun String.shortSha256Hex(): String = sha256Hex().take(16)
