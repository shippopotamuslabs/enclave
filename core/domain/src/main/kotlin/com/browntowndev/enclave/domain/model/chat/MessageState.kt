package com.browntowndev.enclave.domain.model.chat

/**
 * Represents the current state of a message in the generation pipeline.
 *
 * Note: Database stores PROCESSING, COMPLETE, FAILED, and CANCELLED.
 * THINKING and GENERATING are used by the UI layer for IndicatorState via
 * MessageGenerationState flow. FAILED and CANCELLED are durable terminal
 * states (ENC-1194 slice G): a failed or cancelled turn reads back as its
 * outcome after a restart, never as COMPLETE.
 */
enum class MessageState(
    val apiValue: String,
) {
    /** Engine is being loaded into memory */
    ENGINE_LOADING("engine_loading"),

    /** Message is being processed - streaming generation in progress */
    PROCESSING("processing"),

    /** Model is outputting thinking content (hidden) */
    THINKING("thinking"),

    /** Model is outputting visible text */
    GENERATING("generating"),

    /** Generation complete - final response stored */
    COMPLETE("complete"),

    /** Generation failed; the terminal outcome is durable (slice G). */
    FAILED("failed"),

    /** User cancelled the turn; the terminal outcome is durable (slice G). */
    CANCELLED("cancelled"),
    ;

    /** True for the durable terminal states: COMPLETE, FAILED, CANCELLED. */
    val isTerminal: Boolean
        get() = this == COMPLETE || this == FAILED || this == CANCELLED

    companion object {
        /**
         * Converts a string value to a MessageState enum.
         * Unknown or future values read as PROCESSING (never COMPLETE, so a
         * dead turn cannot masquerade as success): the reconciler resolves
         * a PROCESSING row with no live session. Callers that read unknown
         * values from sync must log the value (ENC-1194 slice G, E20).
         */
        fun fromApiValue(value: String): MessageState = parseOrNull(value) ?: PROCESSING

        /** True when [value] names a known [MessageState]. */
        fun isKnownApiValue(value: String): Boolean = parseOrNull(value) != null

        /** The one unknown-value matcher: apiValue or enum name, case-insensitive. */
        fun parseOrNull(value: String): MessageState? =
            entries.firstOrNull {
                it.apiValue.equals(value, ignoreCase = true) ||
                    it.name.equals(value, ignoreCase = true)
            }
    }
}
