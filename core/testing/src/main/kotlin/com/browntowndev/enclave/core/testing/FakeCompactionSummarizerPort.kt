package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort

/** Configurable [CompactionSummarizerPort] fake (ENC-266). */
class FakeCompactionSummarizerPort : CompactionSummarizerPort {
    var installed: Boolean = true
    var summary: String? = "fake summary"
    val prompts = mutableListOf<String>()

    override suspend fun isModelInstalled(): Boolean = installed

    override suspend fun summarize(prompt: String): String? {
        prompts += prompt
        return summary
    }
}
