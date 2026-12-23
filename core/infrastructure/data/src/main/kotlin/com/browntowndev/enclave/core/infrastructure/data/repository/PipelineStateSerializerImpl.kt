package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.PipelineStateSerializerPort
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production [PipelineStateSerializerPort] for :core:infrastructure:data.
 *
 * The DTO mirrors, field for field, the JSON shape previously produced by
 * the domain model's own toJson() (default [Json], so
 * encodeDefaults=false: fields at their default are omitted on encode and
 * refilled on decode). [PipelineStep] values serialize as enum names,
 * including the stepOutputs map keys, so pipeline states persisted before
 * this move (encrypted DataStore rows and WorkManager/Service-carried
 * state strings) still decode identically.
 */
@Singleton
class PipelineStateSerializerImpl
    @Inject
    constructor() : PipelineStateSerializerPort {
        override fun toJson(state: PipelineState): String = Json.encodeToString(state.toJsonDto())

        override fun fromJson(json: String): PipelineState = Json.decodeFromString<PipelineStateJson>(json).toDomain()

        private fun PipelineState.toJsonDto(): PipelineStateJson =
            PipelineStateJson(
                chatId = chatId,
                currentStep = currentStep.name,
                userMessage = userMessage,
                stepOutputs = stepOutputs.entries.associate { (step, output) -> step.name to output },
                thinkingSteps = thinkingSteps,
                startTimeMs = startTimeMs,
                toolingEnabled = toolingEnabled,
            )

        private fun PipelineStateJson.toDomain(): PipelineState =
            PipelineState(
                chatId = chatId,
                currentStep = PipelineStep.valueOf(currentStep),
                userMessage = userMessage,
                stepOutputs = stepOutputs.entries.associate { (step, output) -> PipelineStep.valueOf(step) to output },
                thinkingSteps = thinkingSteps,
                // Mirrors the domain default: a payload that omits startTimeMs
                // decodes to the decode-time clock, as the old domain
                // serializer did.
                startTimeMs = startTimeMs,
                toolingEnabled = toolingEnabled,
            )
    }

@Serializable
private data class PipelineStateJson(
    val chatId: String,
    val currentStep: String,
    val userMessage: String,
    val stepOutputs: Map<String, String> = emptyMap(),
    val thinkingSteps: List<String> = emptyList(),
    val startTimeMs: Long = System.currentTimeMillis(),
    val toolingEnabled: Boolean = false,
)
