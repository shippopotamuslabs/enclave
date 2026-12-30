package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema

data class DiscoveredApiModel(
    val id: String,
    val name: String? = null,
    val contextWindowTokens: Int? = null,
    val maxOutputTokens: Int? = null,
    val created: Long? = null,
    val promptPrice: Double? = null,
    val completionPrice: Double? = null,
    val cachedPromptPrice: Double? = null,
    val isMultimodal: Boolean? = null,
    val isChatCapable: Boolean = true,
    val isImageGenerationCapable: Boolean = false,
    val isVideoGenerationCapable: Boolean = false,
    val isAudioGenerationCapable: Boolean = false,
    val tasks: Set<MediaTask> = emptySet(),
    val category: String? = null,
    val status: String? = null,
    val inputSchema: ModelGenerationInputSchema? = null,
    val outputSchema: ModelGenerationOutputSchema? = null,
) {
    /** True when Fal detail hydration has fetched both schema constraints and derived tasks. */
    val hasResolvedFalDetail: Boolean get() = inputSchema != null && tasks.isNotEmpty()
}
