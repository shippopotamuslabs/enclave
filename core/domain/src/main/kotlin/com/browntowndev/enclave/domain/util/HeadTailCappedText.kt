package com.browntowndev.enclave.domain.util

/** Result of [capHeadTail]: the kept [text] and how many characters were omitted. */
data class HeadTailCappedText(
    val text: String,
    val omittedChars: Int,
)

/**
 * Caps [text] at [capChars] characters by keeping a head portion (two
 * thirds) and a tail portion (one third), marking the omitted middle with
 * its character count. Text at or under the cap is returned unchanged
 * with zero omitted characters. Callers combine this with their own
 * result-level truncation reporting.
 */
fun capHeadTail(
    text: String,
    capChars: Int,
): HeadTailCappedText =
    if (text.length <= capChars) {
        HeadTailCappedText(text = text, omittedChars = 0)
    } else {
        val headLength = capChars * 2 / 3
        val tailLength = capChars - headLength
        val omitted = text.length - headLength - tailLength
        val marker = "\n[... $omitted characters omitted ...]\n"
        HeadTailCappedText(
            text = text.substring(0, headLength) + marker + text.substring(text.length - tailLength),
            omittedChars = omitted,
        )
    }
