package com.browntowndev.enclave.application.port.media

import com.browntowndev.enclave.domain.model.inference.ToolDefinition

/**
 * Port for building the media-generation tool definitions offered to chat inference.
 *
 * The image/video definitions carry provider-capability-restricted schemas; building
 * that wire-schema JSON is infrastructure work, so implementations live outside
 * :core:application and only the resulting domain [ToolDefinition] crosses the port.
 */
interface MediaToolDefinitionFactoryPort {
    fun buildImageToolDefinition(providerName: String?): ToolDefinition

    fun buildVideoToolDefinition(providerName: String?): ToolDefinition

    fun buildMusicToolDefinition(): ToolDefinition
}
