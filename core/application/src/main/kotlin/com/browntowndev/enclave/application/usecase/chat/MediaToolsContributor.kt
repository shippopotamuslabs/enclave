package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Local lane: builds the media-generation tool definitions from the
 * IMAGE_GENERATION, VIDEO_GENERATION, and MUSIC_GENERATION default
 * assignments via local repository reads and the definition factory.
 * Runs before any external dispatch.
 */
class MediaToolsContributor(
    private val defaultModelRepository: DefaultModelPort,
    private val mediaProviderRepository: MediaProviderPort,
    private val mediaToolDefinitionFactoryPort: MediaToolDefinitionFactoryPort,
    private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
) : TurnContextContributor {
    override val lane: TurnContextLane = TurnContextLane.LOCAL

    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        val imageAssignment = defaultModelRepository.getDefault(ModelType.IMAGE_GENERATION)
        val imageTool =
            when {
                imageAssignment?.mediaProviderId != null ->
                    mediaToolDefinitionFactoryPort.buildImageToolDefinition(
                        resolveMediaProviderName(imageAssignment.mediaProviderId),
                    )
                // Local on-device image generation (e.g. Bonsai) has no media provider; the
                // generate_image tool stays available so chat can still trigger generation.
                imageAssignment?.localConfigId != null ->
                    mediaToolDefinitionFactoryPort.buildImageToolDefinition(null)
                else -> null
            }

        val videoAssignment = defaultModelRepository.getDefault(ModelType.VIDEO_GENERATION)
        val videoTool =
            if (videoAssignment?.mediaProviderId != null) {
                val providerName = resolveMediaProviderName(videoAssignment.mediaProviderId)
                if (getProviderCapabilitiesUseCase(providerName).supportsVideo) {
                    mediaToolDefinitionFactoryPort.buildVideoToolDefinition(providerName)
                } else {
                    null
                }
            } else {
                null
            }

        val musicAssignment = defaultModelRepository.getDefault(ModelType.MUSIC_GENERATION)
        val musicTool =
            if (musicAssignment?.mediaProviderId != null) {
                mediaToolDefinitionFactoryPort.buildMusicToolDefinition()
            } else {
                null
            }

        return TurnContextContribution.MediaContribution(
            imageTool = imageTool,
            videoTool = videoTool,
            musicTool = musicTool,
        )
    }

    private suspend fun resolveMediaProviderName(mediaProviderId: MediaProviderId?): String? =
        mediaProviderId?.let { mediaProviderRepository.getMediaProvider(it)?.provider?.name }
}
