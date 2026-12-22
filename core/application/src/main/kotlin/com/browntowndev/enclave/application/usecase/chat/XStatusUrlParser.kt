package com.browntowndev.enclave.application.usecase.chat

internal object XStatusUrlParser {
    val X_STATUS_URL_REGEX =
        Regex(
            """https?://(?:www\.)?(?:x|twitter)\.com/[a-zA-Z0-9_]+/status/(\d+)""",
            RegexOption.IGNORE_CASE,
        )

    fun parseTweetIdFromUrl(tweetUrlOrId: String): String {
        val match = X_STATUS_URL_REGEX.find(tweetUrlOrId)
        if (match != null) {
            return match.groupValues[1]
        }
        // Fallback if it is already just the numeric ID or something else
        val numericOnly = tweetUrlOrId.filter { it.isDigit() }
        return numericOnly.takeIf { it.isNotEmpty() } ?: tweetUrlOrId
    }
}
