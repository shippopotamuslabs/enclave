package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.ImageInputRequirement
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalOpenApiInputSchemaParser
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalOpenApiOutputSchemaParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * fal.ai model-catalog discovery: paged model listing, single-model detail,
 * and media-task derivation from FAL categories/endpoint hints. Mirrors
 * [AnthropicModelCatalogSupport] / [OpenRouterModelCatalogSupport] /
 * [XaiModelCatalogSupport]; the repository keeps provider dispatch only.
 */

internal fun deriveFalMediaTasks(
    capability: MediaCapability,
    inputSchema: ModelGenerationInputSchema?,
    endpointId: String? = null,
    category: String? = null,
): Set<MediaTask> =
    deriveFalTasks(
        modelId = endpointId.orEmpty(),
        category = category,
        isImageGen = capability == MediaCapability.IMAGE,
        isVideoGen = capability == MediaCapability.VIDEO,
        imageInput = inputSchema?.imageInput,
    )

@Serializable
private data class FalModelsResponse(
    val models: List<FalModel> = emptyList(),
    val data: List<FalModel> = emptyList(),
    val cursor: String? = null,
    @kotlinx.serialization.SerialName("next_cursor")
    val nextCursor: String? = null,
)

@Serializable
private data class FalModelMetadata(
    @kotlinx.serialization.SerialName("display_name")
    val displayName: String? = null,
    val category: String? = null,
    val description: String? = null,
    val tags: List<String> = emptyList(),
)

@Serializable
private data class FalModel(
    val id: String? = null,
    @kotlinx.serialization.SerialName("endpoint_id")
    val endpointId: String? = null,
    val name: String? = null,
    val category: String? = null,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val description: String? = null,
    val metadata: FalModelMetadata? = null,
    val openapi: JsonObject? = null,
)

private fun FalModel.resolvedId(): String? = endpointId?.takeIf { it.isNotBlank() } ?: id?.takeIf { it.isNotBlank() }

private const val FAL_MODELS_URL = "https://api.fal.ai/v1/models"
private const val FAL_MAX_PAGES = 50

private fun getFalModelsUrl(baseUrl: String?): String {
    val trimmed = baseUrl?.trim()?.removeSuffix("/").orEmpty()
    if (
        trimmed.isBlank() ||
        trimmed.equals("https://queue.fal.run", ignoreCase = true) ||
        trimmed.equals("https://fal.run", ignoreCase = true)
    ) {
        return FAL_MODELS_URL
    }
    return if (trimmed.endsWith("/v1/models") || trimmed.endsWith("/models")) {
        trimmed
    } else {
        "$trimmed/v1/models"
    }
}

private val featuredFalModelIds =
    listOf(
        DiscoveredApiModel(id = "fal-ai/flux-pro/kontext", name = "FLUX Pro Kontext"),
        DiscoveredApiModel(id = "fal-ai/recraft/v3", name = "Recraft V3"),
        DiscoveredApiModel(id = "fal-ai/kling-video/v2.1/master/image-to-video", name = "Kling Video 2.1"),
        DiscoveredApiModel(id = "fal-ai/minimax/video-01", name = "MiniMax Video 01"),
        DiscoveredApiModel(id = "fal-ai/minimax/speech-02-hd", name = "MiniMax Speech 02 HD"),
        DiscoveredApiModel(id = "fal-ai/stable-audio", name = "Stable Audio"),
        DiscoveredApiModel(id = "fal-ai/ace-step", name = "ACE-Step"),
    )

private fun parseFalModels(response: FalModelsResponse): List<DiscoveredApiModel> {
    val models = response.models.ifEmpty { response.data }
    return models
        .mapNotNull(FalModel::toDiscoveredApiModel)
        .distinctBy(DiscoveredApiModel::id)
        .sortedBy(DiscoveredApiModel::id)
}

private fun deriveFalTasks(
    modelId: String,
    category: String?,
    isImageGen: Boolean,
    isVideoGen: Boolean,
    imageInput: ImageInputRequirement?,
): Set<MediaTask> =
    falTasksForCategory(category)
        ?: falTasksForModelIdHint(modelId)
        ?: falTasksForImageInput(
            imageInput = imageInput,
            isImageGen = isImageGen,
            isVideoGen = isVideoGen,
        )
        ?: falTasksForKnownModel(modelId)

private fun falTasksForCategory(category: String?): Set<MediaTask>? =
    when (category) {
        "text-to-image" -> setOf(MediaTask.TEXT_TO_IMAGE)
        "image-to-image" -> setOf(MediaTask.EDIT_IMAGE)
        "text-to-video" -> setOf(MediaTask.TEXT_TO_VIDEO)
        "image-to-video" -> setOf(MediaTask.IMAGE_TO_VIDEO)
        else -> null
    }

private val imageToVideoModelIdHints =
    listOf("/image-to-video", "/i2v", "img2vid", "img-to-video", "image2video")

private fun falTasksForModelIdHint(modelId: String): Set<MediaTask>? {
    val cleanId = modelId.lowercase()
    return when {
        imageToVideoModelIdHints.any { cleanId.contains(it) } -> setOf(MediaTask.IMAGE_TO_VIDEO)
        cleanId.contains("/text-to-video") -> setOf(MediaTask.TEXT_TO_VIDEO)
        cleanId.contains("/text-to-image") -> setOf(MediaTask.TEXT_TO_IMAGE)
        else -> null
    }
}

private fun falTasksForImageInput(
    imageInput: ImageInputRequirement?,
    isImageGen: Boolean,
    isVideoGen: Boolean,
): Set<MediaTask>? =
    when {
        imageInput == null -> null
        isImageGen -> imageTasksForInput(imageInput)
        isVideoGen -> videoTasksForInput(imageInput)
        else -> null
    }

private fun imageTasksForInput(imageInput: ImageInputRequirement): Set<MediaTask> =
    when (imageInput) {
        ImageInputRequirement.NONE -> setOf(MediaTask.TEXT_TO_IMAGE)
        ImageInputRequirement.REQUIRED -> setOf(MediaTask.EDIT_IMAGE)
        ImageInputRequirement.OPTIONAL -> setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE)
    }

private fun videoTasksForInput(imageInput: ImageInputRequirement): Set<MediaTask> =
    when (imageInput) {
        ImageInputRequirement.NONE -> setOf(MediaTask.TEXT_TO_VIDEO)
        ImageInputRequirement.REQUIRED -> setOf(MediaTask.IMAGE_TO_VIDEO)
        ImageInputRequirement.OPTIONAL -> setOf(MediaTask.TEXT_TO_VIDEO, MediaTask.IMAGE_TO_VIDEO)
    }

private fun falTasksForKnownModel(modelId: String): Set<MediaTask> {
    val cleanModelId = modelId.trim().removeSuffix("/")
    return when (cleanModelId) {
        "fal-ai/flux-pro/kontext" -> setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE)
        "fal-ai/recraft/v3" -> setOf(MediaTask.TEXT_TO_IMAGE)
        "fal-ai/kling-video/v2.1/master/image-to-video" -> setOf(MediaTask.IMAGE_TO_VIDEO)
        "fal-ai/minimax/video-01" -> setOf(MediaTask.TEXT_TO_VIDEO)
        else -> emptySet()
    }
}

private val falTaskCategories =
    setOf(
        "text-to-image",
        "image-to-image",
        "text-to-video",
        "image-to-video",
    )

private fun String?.normalizedFalTaskCategory(): String? {
    val normalized = this?.trim()?.lowercase() ?: return null
    return normalized.takeIf { it in falTaskCategories }
}

private fun FalModel.resolvedTaskCategory(): String? =
    category.normalizedFalTaskCategory()
        ?: metadata?.category.normalizedFalTaskCategory()
        ?: categories.firstNotNullOfOrNull { it.normalizedFalTaskCategory() }

private fun FalModel.toDiscoveredApiModel(): DiscoveredApiModel? {
    val modelId = resolvedId() ?: return null
    val hints = capabilityHints()
    val isImageGen =
        hints.any { it.mediaHintMatches("image") } ||
            modelId.mediaHintMatchesAny("flux", "imagen", "seedream", "recraft", "ideogram", "stable-diffusion")
    val isVideoGen =
        hints.any { it.mediaHintMatches("video") } ||
            modelId.mediaHintMatchesAny("video", "kling", "seedance", "wan", "hailuo")
    val isAudioGen =
        hints.any { it.mediaHintMatches("audio") || it.mediaHintMatches("music") } ||
            modelId.mediaHintMatchesAny("audio", "music", "stable-audio", "ace-step", "tts", "speech", "elevenlabs")
    val isUnclassified = !isImageGen && !isVideoGen && !isAudioGen
    val displayName =
        name?.takeIf { it.isNotBlank() }
            ?: metadata?.displayName?.takeIf { it.isNotBlank() }
            ?: modelId
    val inputSchema = openapi?.let(FalOpenApiInputSchemaParser::parse)
    val outputSchema = openapi?.let(FalOpenApiOutputSchemaParser::parse)
    val derivedTasks =
        deriveFalTasks(
            modelId = modelId,
            category = resolvedTaskCategory(),
            isImageGen = isImageGen || isUnclassified,
            isVideoGen = isVideoGen,
            imageInput = inputSchema?.imageInput,
        )
    return DiscoveredApiModel(
        id = modelId,
        name = displayName,
        isChatCapable = false,
        isImageGenerationCapable = isImageGen || isUnclassified,
        isVideoGenerationCapable = isVideoGen,
        isAudioGenerationCapable = isAudioGen,
        tasks = derivedTasks,
        inputSchema = inputSchema,
        outputSchema = outputSchema,
    )
}

private fun mergeFalFeaturedModels(discovered: List<DiscoveredApiModel>): List<DiscoveredApiModel> =
    (
        discovered +
            featuredFalModelIds.mapNotNull {
                FalModel(id = it.id, name = it.name, category = it.name).toDiscoveredApiModel()
            }
    ).distinctBy(DiscoveredApiModel::id)
        .sortedBy(DiscoveredApiModel::id)

private fun FalModel.capabilityHints(): List<String> =
    buildList {
        category?.let(::add)
        metadata?.category?.let(::add)
        addAll(categories)
        addAll(tags)
        metadata?.tags?.let { addAll(it) }
        description?.let(::add)
        metadata?.description?.let(::add)
    }

internal object FalModelCatalogSupport {
    fun fetchModels(
        httpClient: Call.Factory,
        apiKey: String,
        baseUrl: String?,
        loggingPort: LoggingPort,
    ): Pair<List<DiscoveredApiModel>, Boolean> {
        val trimmedApiKey = apiKey.trim()
        val discovered = mutableListOf<DiscoveredApiModel>()
        val modelsUrl = getFalModelsUrl(baseUrl)
        var cursor: String? = null
        repeat(FAL_MAX_PAGES) { pageIndex ->
            val url =
                modelsUrl
                    .toHttpUrl()
                    .newBuilder()
                    .apply {
                        cursor?.takeIf { it.isNotBlank() }?.let { addQueryParameter("cursor", it) }
                    }.build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Key $trimmedApiKey")
                    .header("Accept", "application/json")
                    .build()

            val responseBody =
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body.string()
                        error("fal.ai model discovery failed with HTTP ${response.code}: $errorBody")
                    }
                    response.body.string()
                }
            val response = apiModelCatalogJson.decodeFromString<FalModelsResponse>(responseBody)
            discovered += parseFalModels(response)
            cursor = response.nextCursor ?: response.cursor
            if (cursor.isNullOrBlank()) {
                return Pair(mergeFalFeaturedModels(discovered), false)
            }
            if (pageIndex == FAL_MAX_PAGES - 1) {
                loggingPort.warning(
                    "ApiModelCatalog",
                    "FAL model discovery truncated at $FAL_MAX_PAGES pages. Some models might be missing.",
                )
            }
        }
        return Pair(mergeFalFeaturedModels(discovered), true)
    }

    fun fetchModelDetail(
        httpClient: Call.Factory,
        apiKey: String,
        modelId: String,
        baseUrl: String?,
    ): DiscoveredApiModel? {
        val trimmedApiKey = apiKey.trim()
        val url =
            getFalModelsUrl(baseUrl)
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("endpoint_id", modelId.trim())
                .addQueryParameter("expand", "openapi-3.0")
                .build()
        val request =
            Request
                .Builder()
                .url(url)
                .get()
                .header("Authorization", "Key $trimmedApiKey")
                .header("Accept", "application/json")
                .build()
        val responseBody =
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body.string()
                    error("fal.ai model detail failed with HTTP ${response.code}: $errorBody")
                }
                response.body.string()
            }
        val response = apiModelCatalogJson.decodeFromString<FalModelsResponse>(responseBody)
        return parseFalModels(response).firstOrNull { it.id == modelId.trim() }
    }

    fun parseModels(responseBody: String): List<DiscoveredApiModel> =
        parseFalModels(apiModelCatalogJson.decodeFromString<FalModelsResponse>(responseBody))
}
