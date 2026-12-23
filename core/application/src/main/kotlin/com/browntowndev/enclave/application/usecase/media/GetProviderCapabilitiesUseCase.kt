package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import javax.inject.Inject

open class GetProviderCapabilitiesUseCase
    @Inject
    constructor() {
        open operator fun invoke(providerId: String?): ProviderCapabilities {
            if (providerId.isNullOrBlank()) {
                return blankProviderCapabilities()
            }

            val id = providerId.lowercase()
            return when {
                id.contains("openai") -> openAiProviderCapabilities()
                id.contains("google") -> googleProviderCapabilities()
                id.contains("xai") || id.contains("grok") -> xaiProviderCapabilities()
                id == "fal" -> falProviderCapabilities()
                else -> defaultProviderCapabilities()
            }
        }

        private fun blankProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios = emptyList(),
                supportedImageQualities = emptyList(),
                supportedVideoQualities = emptyList(),
                supportedVideoResolutions = emptyList(),
                supportedVideoDurations = emptyList(),
                supportsVideo = false,
                supportsMusic = false,
            )

        private fun openAiProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios = listOf(AspectRatio.ONE_ONE, AspectRatio.SIXTEEN_NINE, AspectRatio.NINE_SIXTEEN),
                supportedImageQualities =
                    listOf(
                        GenerationQuality.LOW,
                        GenerationQuality.MEDIUM,
                        GenerationQuality.HIGH,
                        GenerationQuality.AUTO,
                    ),
                supportedVideoQualities = listOf(GenerationQuality.SPEED, GenerationQuality.HD),
                supportedVideoResolutions = listOf("480p", "720p", "1080p"),
                supportedVideoDurations = listOf(4, 8, 12),
                supportsVideo = true,
                supportsMusic = false,
            )

        private fun googleProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios = listOf(AspectRatio.ONE_ONE, AspectRatio.NINE_SIXTEEN, AspectRatio.SIXTEEN_NINE),
                supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.ULTRA),
                supportedVideoQualities = listOf(GenerationQuality.SPEED, GenerationQuality.QUALITY),
                supportedVideoResolutions = listOf("720p", "1080p", "4k"),
                supportedVideoDurations = listOf(5, 6, 8),
                supportsVideo = true,
                supportsMusic = false,
            )

        private fun xaiProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios =
                    listOf(
                        AspectRatio.ONE_ONE,
                        AspectRatio.THREE_FOUR,
                        AspectRatio.FOUR_THREE,
                        AspectRatio.NINE_SIXTEEN,
                        AspectRatio.SIXTEEN_NINE,
                        AspectRatio.TWO_THREE,
                        AspectRatio.THREE_TWO,
                    ),
                supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.QUALITY),
                supportedVideoQualities = listOf(GenerationQuality.QUALITY),
                supportedVideoResolutions = listOf("720p", "1080p"),
                supportedVideoDurations = listOf(5),
                supportsVideo = true,
                supportsMusic = false,
            )

        private fun falProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios =
                    listOf(
                        AspectRatio.ONE_ONE,
                        AspectRatio.NINE_SIXTEEN,
                        AspectRatio.SIXTEEN_NINE,
                        AspectRatio.THREE_FOUR,
                        AspectRatio.FOUR_THREE,
                    ),
                supportedImageQualities = emptyList(),
                supportedVideoQualities = listOf(GenerationQuality.QUALITY),
                supportedVideoResolutions = listOf("720p", "1080p"),
                supportedVideoDurations = listOf(5, 10),
                supportsVideo = true,
                supportsMusic = true,
            )

        private fun defaultProviderCapabilities(): ProviderCapabilities =
            ProviderCapabilities(
                supportedAspectRatios = AspectRatio.entries.toList(),
                supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.QUALITY, GenerationQuality.HD),
                supportedVideoQualities = listOf(GenerationQuality.SPEED, GenerationQuality.QUALITY, GenerationQuality.HD),
                supportedVideoResolutions = listOf("480p", "720p", "1080p"),
                supportedVideoDurations = listOf(5, 10, 15),
                supportsVideo = true,
                supportsMusic = true,
            )
    }
