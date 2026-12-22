package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.settings.DictationStyle

/**
 * The dictation cleanup seam (ENC-1157). Cleanup/style transforms run
 * ONLY in prompt mode: outside prompt mode, or with
 * [DictationStyle.RAW], the transcript passes through untouched. The
 * caller always retains the raw transcript separately so a cleanup
 * can be undone in one tap. The transform is deterministic local
 * whitespace/capitalization cleanup — no model call, no logging of
 * transcript contents.
 */
object DictationTextTransform {
    fun apply(
        rawText: String,
        style: DictationStyle,
        isPromptMode: Boolean,
    ): String {
        if (style != DictationStyle.POLISHED || !isPromptMode) {
            return rawText
        }
        val collapsed = rawText.trim().replace(WHITESPACE_RUNS, " ")
        if (collapsed.isEmpty()) {
            return collapsed
        }
        return collapsed.replaceFirstChar { first ->
            if (first.isLowerCase()) first.titlecase() else first.toString()
        }
    }

    private val WHITESPACE_RUNS = Regex("\\s+")
}
