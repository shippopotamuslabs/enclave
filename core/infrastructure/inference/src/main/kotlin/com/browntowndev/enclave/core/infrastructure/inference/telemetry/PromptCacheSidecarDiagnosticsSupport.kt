package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarkerSpan
import com.browntowndev.enclave.domain.model.inference.appendonly.findNextSidecarMarkerSpan
import com.browntowndev.enclave.domain.util.shortSha256Hex
import com.openai.models.chat.completions.ChatCompletionMessageParam

internal const val CONTENT_PROBE_CHARS = 160
internal const val LOG_SLOT_PREVIEW_CHARS = 8

internal fun classifyUserContentSpans(
    messages: List<ChatCompletionMessageParam>,
): List<PromptCacheSidecarDiagnostics.UserContentSidecarSpan> {
    val spans = mutableListOf<PromptCacheSidecarDiagnostics.UserContentSidecarSpan>()
    messages.forEachIndexed { wireIndex, param ->
        if (!param.isUser()) return@forEachIndexed
        val content = param.asUser().contentOrThrow()
        val text = when {
            content.isText() -> content.asText()
            content.isArrayOfContentParts() ->
                content.asArrayOfContentParts()
                    .filter { it.isText() }
                    .joinToString("") { it.asText().textOrThrow() }
            else -> return@forEachIndexed
        }
        var span: SidecarMarkerSpan? = findNextSidecarMarkerSpan(text, startIndex = 0)
        while (span != null) {
            val currentSpan = span
            val blockText = text.substring(currentSpan.blockStart, currentSpan.blockEndInclusive + 1)
            spans += PromptCacheSidecarDiagnostics.UserContentSidecarSpan(
                wireIndex = wireIndex,
                markerId = currentSpan.markerId,
                bodyHash = blockText.shortSha256Hex(),
                length = blockText.length,
            )
            span = findNextSidecarMarkerSpan(text, startIndex = currentSpan.blockEndInclusive + 1)
        }
    }
    return spans
}

internal fun computeWireSystemIndexShifts(
    previous: PromptCacheSidecarDiagnostics.SidecarManifest,
    current: PromptCacheSidecarDiagnostics.SidecarManifest,
): List<String> =
    previous.wirePlacements
        .filter { it.kind != "stable_system" }
        .mapNotNull { prevPlacement ->
            val curr =
                current.wirePlacements.firstOrNull {
                    it.textHash == prevPlacement.textHash && it.kind == prevPlacement.kind
                }
            if (curr == null || curr.wireIndex == prevPlacement.wireIndex) {
                null
            } else {
                "${prevPlacement.kind}@${prevPlacement.wireIndex}->${curr.wireIndex}"
            }
        }

internal fun parseSystemSpanAt(
    wireJsonBody: String,
    roleIndex: Int,
): PromptCacheSidecarDiagnostics.SystemJsonSpan? {
    val roleWindowEnd = (roleIndex + 32).coerceAtMost(wireJsonBody.length)
    val roleWindow = wireJsonBody.substring(roleIndex, roleWindowEnd)
    if (!roleWindow.contains("system")) {
        return null
    }
    val contentIndex = wireJsonBody.indexOf("\"content\"", roleIndex)
    if (contentIndex < 0 || contentIndex - roleIndex > 256) {
        return null
    }
    val contentStart = contentIndex + "\"content\"".length
    val probeEnd = (contentStart + CONTENT_PROBE_CHARS).coerceAtMost(wireJsonBody.length)
    val probe = wireJsonBody.substring(contentStart, probeEnd)
    return PromptCacheSidecarDiagnostics.SystemJsonSpan(
        roleCharOffset = roleIndex,
        contentHash = probe.shortSha256Hex(),
        contentLength = estimateJsonStringLength(wireJsonBody, contentStart),
    )
}

internal fun slotKey(slot: SidecarSlotCapture): String = "${slot.mappedInsertIndex}:${slot.textHash}"

internal fun formatSlots(slots: List<SidecarSlotCapture>): String =
    if (slots.isEmpty()) {
        "[]"
    } else {
        slots.joinToString("|") { slot ->
            "@${slot.mappedInsertIndex}:${slot.textHash.take(LOG_SLOT_PREVIEW_CHARS)}(len=${slot.textLength})"
        }
    }

internal fun estimateJsonStringLength(
    json: String,
    contentValueStart: Int,
): Int {
    var index = contentValueStart
    while (index < json.length && json[index].isWhitespace()) {
        index++
    }
    if (index >= json.length) {
        return 0
    }
    return when (json[index]) {
        '"' -> {
            var end = index + 1
            while (end < json.length) {
                if (json[end] == '\\') {
                    end += 2
                    continue
                }
                if (json[end] == '"') {
                    return end - index - 1
                }
                end++
            }
            json.length - index
        }
        else -> CONTENT_PROBE_CHARS
    }
}
