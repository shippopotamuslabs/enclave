package com.browntowndev.enclave.feature.chat.delegates

internal fun isBenignLiveVoiceError(message: String): Boolean {
    val normalized = message.lowercase()
    return normalized.contains("no active response") ||
        normalized.contains("cancellation failed")
}
