package com.browntowndev.enclave.domain.util

/**
 * Single home for the text patterns that were copy-pasted across the
 * application, data, and inference modules (ENC-791).
 *
 * [Regex] instances are thread-safe for matching, and every copy replaced by
 * these constants used the identical pattern with no options; call sites keep
 * their own usage (split, replace, find) and their own replacement strings.
 */
object SharedTextPatterns {
    /** Any run of whitespace: the shared `Regex("\\s+")`. */
    val WHITESPACE_REGEX: Regex = Regex("\\s+")

    /** A bare http(s) URL up to the next whitespace: `Regex("https?://\\S+")`. */
    val URL_REGEX: Regex = Regex("https?://\\S+")

    /**
     * Any single character that is neither alphanumeric nor whitespace:
     * `Regex("[^a-zA-Z0-9\\s]")`. Call sites choose the replacement: the X
     * search derivation replaces with a space (punctuation separates tokens),
     * X post normalization removes it (punctuation joins tokens). That
     * difference is intentional and stays at the call sites.
     */
    val NON_ALPHANUMERIC_OR_WHITESPACE_REGEX: Regex = Regex("[^a-zA-Z0-9\\s]")
}
