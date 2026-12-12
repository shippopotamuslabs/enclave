package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Builds the Gemini Live setup payload. Transcription streams are requested
 * explicitly (ENC-637): without them the server may send no transcript
 * deltas at all, and completed voice turns cannot be persisted.
 */
internal fun buildGeminiLiveSetupPayload(
    model: String,
    voiceName: String,
    tools: List<ToolDefinition>,
): JsonObject =
    buildJsonObject {
        put(
            "setup",
            buildJsonObject {
                put("model", "models/$model")
                put(
                    "generationConfig",
                    buildJsonObject {
                        put(
                            "speechConfig",
                            buildJsonObject {
                                put(
                                    "voiceConfig",
                                    buildJsonObject {
                                        put(
                                            "prebuiltVoiceConfig",
                                            buildJsonObject { put("voiceName", voiceName) },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
                put("inputAudioTranscription", buildJsonObject {})
                put("outputAudioTranscription", buildJsonObject {})
                buildGeminiLiveSetupTools(tools)?.let { setupTools -> put("tools", setupTools) }
            },
        )
    }
