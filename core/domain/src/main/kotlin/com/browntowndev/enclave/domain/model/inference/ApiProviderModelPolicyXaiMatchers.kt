package com.browntowndev.enclave.domain.model.inference

internal fun String.matchesXaiMultiAgent(): Boolean = startsWith("grok-4.20-multi-agent")

internal fun String.matchesXaiGrok420Reasoning(): Boolean = startsWith("grok-4.20-reasoning")

internal fun String.matchesXaiGrok4ReasoningFamily(): Boolean {
    if (!startsWith("grok-4")) {
        return false
    }
    val isExcludedFamily =
        startsWith("grok-4.20-multi-agent") ||
            startsWith("grok-4.20-reasoning") ||
            startsWith("grok-4-fast-non-reasoning") ||
            startsWith("grok-4-1-fast-non-reasoning")
    if (isExcludedFamily) {
        return false
    }
    return contains("reasoning") || this == "grok-4" || startsWith("grok-4-") || startsWith("grok-4.3")
}

internal fun String.matchesXaiGrok4NonReasoningFamily(): Boolean =
    startsWith("grok-4-fast-non-reasoning") ||
        startsWith("grok-4-1-fast-non-reasoning")

internal fun String.matchesXaiGrok3Mini(): Boolean = startsWith("grok-3-mini")

internal fun String.matchesXaiGrok3(): Boolean = this == "grok-3" || startsWith("grok-3-")

internal fun String.matchesXaiReasoningModel(): Boolean =
    matchesXaiMultiAgent() ||
        matchesXaiGrok420Reasoning() ||
        matchesXaiGrok4ReasoningFamily() ||
        matchesXaiGrok3() ||
        matchesXaiGrok3Mini()

internal fun String.matchesXaiGrok420Family(): Boolean = startsWith("grok-4.20-")

internal fun String.matchesXaiChatReasoningContentModel(): Boolean = matchesXaiGrok3Mini() || startsWith("grok-code-fast-1")
