package com.browntowndev.enclave.domain.model.inference

/**
 * Represents a single step in the Council ChatModeUi pipeline.
 * Each step runs as an independent inference pass.
 */
enum class PipelineStep {
    /** Creative/divergent thinking - broad, novel angles */
    DRAFT_ONE,

    /** Analytical/rigorous thinking - structured, logical */
    DRAFT_TWO,

    /** Main synthesis - combining drafts */
    SYNTHESIS,

    /** Final review - producing user-facing response (terminal state) */
    FINAL,

    ;

    /**
     * Returns the next step in the pipeline, or null if this is the final step.
     */
    fun next(): PipelineStep? =
        when (this) {
            DRAFT_ONE -> DRAFT_TWO
            DRAFT_TWO -> SYNTHESIS
            SYNTHESIS -> FINAL
            FINAL -> null
        }

    /**
     * Human-readable display name for UI and notifications.
     */
    fun displayName(): String =
        when (this) {
            DRAFT_ONE -> "Draft One"
            DRAFT_TWO -> "Draft Two"
            SYNTHESIS -> "Synthesis"
            FINAL -> "Final Review"
        }

    companion object {
        fun fromString(value: String): PipelineStep = entries.find { it.name == value } ?: DRAFT_ONE
    }
}

/**
 * Domain state for the Council ChatModeUi pipeline.
 * Represents the complete state of a multi-step inference pipeline.
 *
 * @property chatId Unique identifier for the chat session
 * @property currentStep The current pipeline step being executed
 * @property userMessage The original user message
 * @property stepOutputs Map of completed step outputs (for chaining)
 * @property thinkingSteps List of thinking step descriptions for UI
 * @property startTimeMs Timestamp when the pipeline started (for duration calculation)
 */
data class PipelineState(
    val chatId: String,
    val currentStep: PipelineStep,
    val userMessage: String,
    val stepOutputs: Map<PipelineStep, String> = emptyMap(),
    val thinkingSteps: List<String> = emptyList(),
    // Supplied by the caller from its injected Clock (ENC-776): domain
    // code must not read the system clock directly.
    val startTimeMs: Long,
    val toolingEnabled: Boolean = false,
) {
    /**
     * Creates a copy with a new step output added.
     */
    fun withStepOutput(
        step: PipelineStep,
        output: String,
    ): PipelineState =
        copy(
            stepOutputs = stepOutputs + (step to output),
            thinkingSteps = thinkingSteps + "${step.displayName()}: ${output.take(100)}...",
        )

    /**
     * Creates a copy with the next step ready to run.
     */
    fun withNextStep(): PipelineState? {
        val next = currentStep.next() ?: return null
        return copy(currentStep = next)
    }

    /**
     * Returns the accumulated thinking from all completed steps.
     */
    fun accumulatedThinking(): String =
        stepOutputs.entries.joinToString("\n\n") { (step, output) ->
            "=== ${step.displayName()} ===\n$output"
        }

    /**
     * Returns the total duration in seconds since the pipeline started.
     */
    fun durationSeconds(nowMs: Long): Int = ((nowMs - startTimeMs) / 1000).toInt()

    companion object {
        /**
         * Creates initial pipeline state for starting a Council ChatModeUi conversation.
         * [nowMs] comes from the caller's injected Clock (ENC-776).
         */
        fun createInitial(
            chatId: String,
            userMessage: String,
            toolingEnabled: Boolean = false,
            nowMs: Long,
        ): PipelineState =
            PipelineState(
                chatId = chatId,
                currentStep = PipelineStep.DRAFT_ONE,
                userMessage = userMessage,
                toolingEnabled = toolingEnabled,
                startTimeMs = nowMs,
            )
    }
}
