package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.domain.model.inference.GenerateImageToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateVideoToolParams
import com.browntowndev.enclave.domain.model.inference.ToolCategory
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSchema
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production [MediaToolDefinitionFactoryPort] for :core:infrastructure:data.
 *
 * The schema body is, verbatim, the former :core:application
 * MediaToolDefinitionFactory: same property/enum order and spelling, same
 * descriptions and integer minimum/maximum, so generated tool definitions are
 * byte-identical to the ones built in application before this move.
 */
@Singleton
class MediaToolDefinitionFactoryImpl
    @Inject
    constructor(
        private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
    ) : MediaToolDefinitionFactoryPort {
        override fun buildImageToolDefinition(providerName: String?): ToolDefinition {
            val caps = getProviderCapabilitiesUseCase(providerName)
            val properties =
                buildJsonObject {
                    putJsonObject("prompt") {
                        put("type", "string")
                        put("description", "A detailed description of the image to generate.")
                    }
                    putJsonObject("aspect_ratio") {
                        put("type", "string")
                        put("description", "Aspect ratio for the generated image.")
                        putJsonArray("enum") {
                            caps.supportedAspectRatios.forEach { add(JsonPrimitive(it.ratio)) }
                        }
                    }
                    putJsonObject("quality") {
                        put("type", "string")
                        put("description", "Quality preset for generation.")
                        putJsonArray("enum") {
                            caps.supportedImageQualities.forEach { add(JsonPrimitive(it.name.lowercase())) }
                        }
                    }
                    putJsonObject("count") {
                        put("type", "integer")
                        put("description", "Number of images to generate (1-4).")
                        put("minimum", 1)
                        put("maximum", 4)
                    }
                }

            @Suppress("MaxLineLength")
            return ToolDefinition(
                name = "generate_image",
                categories = listOf(ToolCategory.MEDIA),
                description =
                    "Generate an image from a text description. " +
                        "Use this when the user asks you to create, draw, or generate an image, illustration, or picture.",
                parametersClass = GenerateImageToolParams::class,
                schemaOverride = ToolSchema(properties, listOf("prompt")),
            )
        }

        override fun buildVideoToolDefinition(providerName: String?): ToolDefinition {
            val caps = getProviderCapabilitiesUseCase(providerName)
            val properties =
                buildJsonObject {
                    putJsonObject("prompt") {
                        put("type", "string")
                        put("description", "A detailed description of the video to generate.")
                    }
                    putJsonObject("aspect_ratio") {
                        put("type", "string")
                        put("description", "Aspect ratio for the generated video.")
                        putJsonArray("enum") {
                            caps.supportedAspectRatios.forEach { add(JsonPrimitive(it.ratio)) }
                        }
                    }
                    putJsonObject("quality") {
                        put("type", "string")
                        put("description", "Quality preset for generation.")
                        putJsonArray("enum") {
                            caps.supportedVideoQualities.forEach { add(JsonPrimitive(it.name.lowercase())) }
                        }
                    }
                    putJsonObject("duration") {
                        put("type", "integer")
                        put("description", "Video duration in seconds.")
                        putJsonArray("enum") {
                            caps.supportedVideoDurations.forEach { add(JsonPrimitive(it)) }
                        }
                    }
                    putJsonObject("resolution") {
                        put("type", "string")
                        put("description", "Video resolution.")
                        putJsonArray("enum") {
                            caps.supportedVideoResolutions.forEach { add(JsonPrimitive(it)) }
                        }
                    }
                }

            @Suppress("MaxLineLength")
            return ToolDefinition(
                name = "generate_video",
                categories = listOf(ToolCategory.MEDIA),
                description =
                    "Generate a video from a text description. " +
                        "Use this when the user asks you to create or generate a video or animation.",
                parametersClass = GenerateVideoToolParams::class,
                schemaOverride = ToolSchema(properties, listOf("prompt")),
            )
        }

        override fun buildMusicToolDefinition(): ToolDefinition {
            // Music currently has no provider-specific parameters in the schema
            @Suppress("MaxLineLength")
            return ToolDefinition.GENERATE_MUSIC.copy(
                description =
                    "Generate music or audio from a text description. " +
                        "Use this when the user asks you to create, compose, or generate music, a beat, or a soundtrack.",
            )
        }
    }
