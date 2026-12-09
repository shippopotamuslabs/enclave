package com.browntowndev.enclave.domain.util

/** Stub [TokenCounter] with known per-string counts: one token per character. */
internal object LengthTokenCounter : TokenCounter {
    override fun countTokens(
        text: String,
        modelName: String?,
    ): Int = text.length
}
