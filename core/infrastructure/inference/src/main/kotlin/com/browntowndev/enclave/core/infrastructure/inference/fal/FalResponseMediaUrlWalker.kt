package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal data class FalMediaUrlCandidate(
    val url: String,
    val priority: Int,
    val index: Int,
    val key: String? = null,
    val kind: OutputMediaKind = OutputMediaKind.ANY,
)

internal object FalResponseMediaUrlWalker {
    val resultPayloadWrapperKeys = listOf("data", "output", "response", "payload", "result")

    fun unwrapResultPayload(response: JsonObject): JsonObject {
        val wrapperKey =
            resultPayloadWrapperKeys.firstOrNull { key ->
                (response[key] as? JsonObject)?.let { nested ->
                    nested.containsMediaArtifactKey() ||
                        collectUrlCandidates(nested).any { candidate -> candidate.url.isMediaUrl() }
                } == true
            }
        val nested = wrapperKey?.let { response[it] as? JsonObject }
        return if (nested != null && nested != response) unwrapResultPayload(nested) else response
    }

    fun collectUrlCandidates(root: JsonElement): List<FalMediaUrlCandidate> {
        val candidates = mutableListOf<FalMediaUrlCandidate>()

        var index = 0
        visitElement(element = root, candidates = candidates, sequenceIndex = { index++ })
        return candidates
    }

    private fun visitElement(
        element: JsonElement,
        candidates: MutableList<FalMediaUrlCandidate>,
        sequenceIndex: () -> Int,
    ) {
        when (element) {
            is JsonObject -> {
                for ((key, value) in element.entries) {
                    collectForKey(key = key, value = value, candidates = candidates, sequenceIndex = sequenceIndex)
                    visitElement(element = value, candidates = candidates, sequenceIndex = sequenceIndex)
                }
            }
            is JsonArray ->
                element.forEach {
                    visitElement(element = it, candidates = candidates, sequenceIndex = sequenceIndex)
                }
            else -> Unit
        }
    }

    private fun collectForKey(
        key: String,
        value: JsonElement,
        candidates: MutableList<FalMediaUrlCandidate>,
        sequenceIndex: () -> Int,
    ) {
        when {
            key.isKnownMediaUrlKey() && value is JsonPrimitive -> {
                value.contentOrNull?.let { url ->
                    if (!key.isQueueControlUrlKey()) {
                        candidates +=
                            FalMediaUrlCandidate(
                                url = url,
                                priority = key.mediaUrlPriority(),
                                index = sequenceIndex(),
                                key = key,
                                kind = key.toOutputMediaKind(),
                            )
                    }
                }
            }
            key.isKnownMediaContainerKey() && value is JsonPrimitive -> {
                value.contentOrNull?.takeIf { it.isMediaUrl() }?.let { url ->
                    candidates +=
                        FalMediaUrlCandidate(
                            url = url,
                            priority = PRIMARY_MEDIA_URL_PRIORITY,
                            index = sequenceIndex(),
                            key = key,
                            kind = key.toOutputMediaKind(),
                        )
                }
            }
            key.isVideoArtifactKey() || key.isImageArtifactKey() || key.isAudioArtifactKey() ->
                candidates.addArtifactCandidates(key, value, sequenceIndex)
        }
    }

    private fun JsonObject.containsMediaArtifactKey(): Boolean =
        keys.any { key ->
            key.isKnownMediaContainerKey() ||
                key.isKnownMediaUrlKey() ||
                key.equals("images", ignoreCase = true) ||
                key.equals("videos", ignoreCase = true)
        }

    private fun MutableList<FalMediaUrlCandidate>.addArtifactCandidates(
        key: String,
        value: JsonElement,
        sequenceIndex: () -> Int,
    ) {
        val urls =
            when (value) {
                is JsonObject -> listOfNotNull(value.optionalString("url")?.takeIf { it.isMediaUrl() })
                is JsonArray ->
                    value.mapNotNull { element ->
                        (element as? JsonObject)?.optionalString("url")?.takeIf { it.isMediaUrl() }
                    }
                else -> emptyList()
            }
        urls.forEach { url ->
            add(
                FalMediaUrlCandidate(
                    url = url,
                    priority = PRIMARY_MEDIA_URL_PRIORITY,
                    index = sequenceIndex(),
                    key = key,
                    kind = key.toOutputMediaKind(),
                ),
            )
        }
    }

}
