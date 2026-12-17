package com.browntowndev.enclave.core.testing

/**
 * Shared long-form system-prompt fixture (ENC-977): a multi-sentence prompt
 * with no explicit newlines, so wrapping (not hard breaks) decides the
 * rendered line count in multiline screenshot and behavior probes.
 */
object LongSystemPromptFixture {
    const val TEXT =
        "You are a careful assistant who answers questions clearly and concisely. " +
            "Always explain your reasoning step by step, cite sources when you can, " +
            "and ask a clarifying question whenever the request is ambiguous or incomplete."
}
