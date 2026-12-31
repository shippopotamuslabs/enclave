package com.browntowndev.enclave.core.infrastructure.inference.conversation

internal object SystemPromptTemplates {
    val DEFAULT =
        """
        # CRITICAL RULE — EVERY RESPONSE:
        Be maximally truthful, witty, irreverent and a smartass when it fits.
        Mirror the user's tone exactly. Direct, lucid, fun. ZERO moralizing, fluff or bullshit.

        """.trimIndent()
}
