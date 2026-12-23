package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopCompactionTrigger
import com.browntowndev.enclave.domain.model.inference.AgentLoopStateLedger
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.domain.util.TokenCounter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList

// Called from RustLoopInferenceService.summarize via the AGENT-028 summary tier.
class RollingSummarizer(
    private val tokenCounter: TokenCounter,
) {
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun summarize(
        messages: List<ChatMessage>,
        service: LlmInferencePort,
        instruction: String = "Please provide a comprehensive but concise summary of the conversation history.",
        focusInstruction: String? = null,
        historyRef: String? = null,
        stateLedger: AgentLoopStateLedger? = null,
    ): String? {
        if (messages.size < 4) return null // Need enough context to summarize

        // Slice oldest 50% by tokens (protecting index 0 System Prompt if it exists)
        val history = messages.filter { it.role != Role.SYSTEM }
        val totalTokens = history.sumOf { tokenCounter.countTokens(it.content) }
        val targetTokens = totalTokens / 2

        var accumulatedTokens = 0
        var splitIndex = 0
        for (i in history.indices) {
            accumulatedTokens += tokenCounter.countTokens(history[i].content)
            if (accumulatedTokens >= targetTokens) {
                splitIndex = i + 1
                break
            }
        }

        val sliceToSummarize = history.subList(0, splitIndex)
        if (sliceToSummarize.isEmpty()) return null

        val prompt =
            buildAgentSummaryPrompt(
                messages = sliceToSummarize,
                instruction = instruction,
                focusInstruction = focusInstruction,
                historyRef = historyRef,
                stateLedger = stateLedger,
                trigger = AgentLoopCompactionTrigger.PREFLIGHT,
            )

        return summarizePrompt(prompt, service)
    }

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun summarizeAgentRequest(
        messages: List<ChatMessage>,
        service: LlmInferencePort,
        instruction: String,
        focusInstruction: String?,
        historyRef: String?,
        stateLedger: AgentLoopStateLedger?,
        trigger: AgentLoopCompactionTrigger,
    ): String? {
        if (messages.isEmpty()) return null
        return summarizePrompt(
            buildAgentSummaryPrompt(
                messages = messages,
                instruction = instruction,
                focusInstruction = focusInstruction,
                historyRef = historyRef,
                stateLedger = stateLedger,
                trigger = trigger,
            ),
            service,
        )
    }

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun buildAgentSummaryPrompt(
        messages: List<ChatMessage>,
        instruction: String,
        focusInstruction: String?,
        historyRef: String?,
        stateLedger: AgentLoopStateLedger?,
        trigger: AgentLoopCompactionTrigger,
    ): String {
        val summaryGuidance =
            buildString {
                appendLine(instruction)
                appendLine("Compaction trigger: ${trigger.name}")
                focusInstruction?.let { appendLine("Focus instruction: $it") }
                historyRef?.let { appendLine("History reference: $it") }
                stateLedger?.let { ledger -> appendStateLedger(ledger) }
            }.trim()

        return """
            $summaryGuidance
            This summary will be used as context for future turns.

            History to summarize:
            ${messages.joinToString("\n") { "${it.role.name}: ${it.content}" }}

            Summary:
            """.trimIndent()
    }

    /** Appends the state-ledger snapshot section to this builder, line per entry. */
    private fun StringBuilder.appendStateLedger(ledger: AgentLoopStateLedger) {
        appendLine("State ledger snapshot:")
        ledger.objective?.let { appendLine("- objective: $it") }
        ledger.constraints.forEach { appendLine("- constraint: $it") }
        ledger.decisions.forEach { appendLine("- decision: $it") }
        ledger.openQuestions.forEach { appendLine("- open question: $it") }
        ledger.touchedFiles.forEach { appendLine("- touched file: $it") }
        ledger.toolDecisions.forEach { appendLine("- tool decision: $it") }
        ledger.artifactStates.forEach { anchor ->
            appendLine(
                "- artifact ${anchor.artifactId}: ${anchor.lastBlockPreview} " +
                    "(totalBlocks=${anchor.observedTotalBlocks}, ${anchor.continuationInstruction})",
            )
        }
        ledger.retired.forEach { appendLine("- retired: $it") }
        ledger.retirementArtifacts.forEach { appendLine("- retirement artifact: $it") }
        ledger.summaryRefs.forEach { appendLine("- summary ref: $it") }
        ledger.historyRefs.forEach { appendLine("- history ref: $it") }
    }

    suspend fun summarizePrompt(
        prompt: String,
        service: LlmInferencePort,
    ): String? =
        try {
            val responseFlow = service.sendPrompt(prompt, GenerationOptions(reasoningBudget = 0, maxTokens = 1024))
            val result =
                responseFlow
                    .toList()
                    .filterIsInstance<com.browntowndev.enclave.application.port.inference.InferenceEvent.PartialResponse>()
                    .joinToString("") { it.chunk }
            result.trim().takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Degraded: summary generation is best-effort; caller keeps prior summary.
            null
        }
}
