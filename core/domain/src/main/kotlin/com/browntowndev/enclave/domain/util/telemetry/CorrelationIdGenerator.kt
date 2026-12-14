package com.browntowndev.enclave.domain.util.telemetry

import kotlin.random.Random

/**
 * Mints short support correlation ids in `XXXX-XXXX` form (ENC-840):
 * 8 characters from an unambiguous uppercase-alphanumeric alphabet —
 * `0/O/1/I` excluded so a code read over the phone cannot be mistyped —
 * grouped 4-4 around a hyphen. Callers surface the id in user-facing
 * error copy (`Ref: XXXX-XXXX`) and stamp the same value on the
 * telemetry log record so support tickets find the exact event.
 *
 * The [Random] source is injectable for deterministic tests; production
 * callers use the default.
 */
object CorrelationIdGenerator {
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generate(random: Random = Random.Default): String {
        val chars = List(GROUP_SIZE * 2) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return chars.take(GROUP_SIZE).joinToString("") + "-" + chars.drop(GROUP_SIZE).joinToString("")
    }

    private const val GROUP_SIZE = 4
}
