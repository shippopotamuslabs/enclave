package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.domain.model.chat.SteerPhase

/** Length-prefixed segment text. Verbatim may contain newlines and the envelope marker. */
internal object SteerRowCodec {
    fun encode(
        phase: SteerPhase,
        chatId: String,
        verbatim: String,
    ): String =
        buildString {
            append(phase.name).append('\n')
            append(chatId.length).append('\n')
            append(chatId)
            append(verbatim.length).append('\n')
            append(verbatim)
        }

    fun decode(raw: String): Triple<SteerPhase, String, String>? {
        val phase = steerPhase(raw) ?: return null
        val chat = lengthPrefixed(raw.substring(raw.indexOf('\n') + 1)) ?: return null
        val verbatim = lengthPrefixed(chat.rest) ?: return null
        if (verbatim.rest.isNotEmpty()) return null
        return Triple(phase, chat.value, verbatim.value)
    }

    private fun steerPhase(raw: String): SteerPhase? {
        val end = raw.indexOf('\n')
        if (end <= 0) return null
        return SteerPhase.entries.firstOrNull { it.name == raw.substring(0, end) }
    }

    private fun lengthPrefixed(raw: String): LengthField? {
        val lenEnd = raw.indexOf('\n')
        if (lenEnd < 0) return null
        val len = raw.substring(0, lenEnd).toIntOrNull() ?: return null
        val start = lenEnd + 1
        if (len < 0 || start + len > raw.length) return null
        return LengthField(raw.substring(start, start + len), raw.substring(start + len))
    }

    private data class LengthField(
        val value: String,
        val rest: String,
    )
}
