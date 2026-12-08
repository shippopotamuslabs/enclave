package com.browntowndev.enclave.domain.model.download

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Enum representing the source of model file downloads.
 * - HUGGING_FACE: Download from Hugging Face resolve URL directly (public repos).
 * - HUGGING_FACE_PROXY: Resolve a short-lived HF CDN signed URL through the
 *   entitlement-gated `resolveGemmaDownloadUrl` Firebase callable, whose
 *   server-held HF token never reaches the client (Gemma only).
 */
@Serializable
enum class DownloadSource(
    val sourceName: String,
) {
    @SerialName("HF")
    HUGGING_FACE("HF"),

    @SerialName("HF_PROXY")
    HUGGING_FACE_PROXY("HF_PROXY"),
    ;

    companion object {
        fun fromSourceName(name: String?): DownloadSource =
            entries.find { it.sourceName.equals(name, ignoreCase = true) }
                ?: HUGGING_FACE
    }
}
