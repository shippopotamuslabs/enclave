package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.domain.model.inference.ToolDefinition

/**
 * [MediaToolDefinitionFactoryPort] fake. Records the provider names it was
 * asked to build definitions for and returns the canned domain definitions in
 * [imageToolDefinition] / [videoToolDefinition] / [musicToolDefinition], so
 * preparer tests control the offered tool without building any schema JSON.
 */
class FakeMediaToolDefinitionFactoryPort : MediaToolDefinitionFactoryPort {
    var imageToolDefinition: ToolDefinition = ToolDefinition.GENERATE_IMAGE
    var videoToolDefinition: ToolDefinition = ToolDefinition.GENERATE_VIDEO
    var musicToolDefinition: ToolDefinition = ToolDefinition.GENERATE_MUSIC

    val imageProviderNames = mutableListOf<String?>()
    val videoProviderNames = mutableListOf<String?>()

    var musicCallCount = 0
        private set

    override fun buildImageToolDefinition(providerName: String?): ToolDefinition {
        imageProviderNames += providerName
        return imageToolDefinition
    }

    override fun buildVideoToolDefinition(providerName: String?): ToolDefinition {
        videoProviderNames += providerName
        return videoToolDefinition
    }

    override fun buildMusicToolDefinition(): ToolDefinition {
        musicCallCount += 1
        return musicToolDefinition
    }
}
