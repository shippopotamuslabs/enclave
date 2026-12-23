package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.domain.model.media.OutputMediaKind

internal fun String.isKnownMediaUrlKey(): Boolean =
    !isQueueControlUrlKey() &&
        (
            KNOWN_MEDIA_URL_KEYS.any { equals(it, ignoreCase = true) } ||
                endsWith("_url", ignoreCase = true)
        )

internal fun String.isKnownMediaContainerKey(): Boolean = KNOWN_MEDIA_CONTAINER_KEYS.any { equals(it, ignoreCase = true) }

internal fun String.isVideoArtifactKey(): Boolean = equals("video", ignoreCase = true) || equals("videos", ignoreCase = true)

internal fun String.isImageArtifactKey(): Boolean = equals("image", ignoreCase = true) || equals("images", ignoreCase = true)

internal fun String.isAudioArtifactKey(): Boolean = equals("audio", ignoreCase = true) || equals("music", ignoreCase = true)

internal fun String.isMediaUrl(): Boolean =
    startsWith("http://") ||
        startsWith("https://") ||
        startsWith(DATA_URI_PREFIX) ||
        startsWith("//") ||
        contains("fal.media", ignoreCase = true)

internal fun String.isQueueControlUrlKey(): Boolean =
    equals("status_url", ignoreCase = true) ||
        equals("response_url", ignoreCase = true) ||
        equals("cancel_url", ignoreCase = true)

internal fun String.toOutputMediaKind(): OutputMediaKind =
    when {
        isVideoArtifactKey() -> OutputMediaKind.VIDEO
        isImageArtifactKey() -> OutputMediaKind.IMAGE
        isAudioArtifactKey() -> OutputMediaKind.AUDIO
        contains("video", ignoreCase = true) -> OutputMediaKind.VIDEO
        contains("image", ignoreCase = true) -> OutputMediaKind.IMAGE
        contains("audio", ignoreCase = true) || contains("music", ignoreCase = true) -> OutputMediaKind.AUDIO
        else -> OutputMediaKind.ANY
    }

internal fun String.mediaUrlPriority(): Int =
    when {
        equals("video_url", ignoreCase = true) -> PRIMARY_MEDIA_URL_PRIORITY
        equals("audio_url", ignoreCase = true) -> PRIMARY_MEDIA_URL_PRIORITY
        equals("music_url", ignoreCase = true) -> PRIMARY_MEDIA_URL_PRIORITY
        equals("image_url", ignoreCase = true) -> IMAGE_REFERENCE_MEDIA_URL_PRIORITY
        equals("file_url", ignoreCase = true) -> PRIMARY_MEDIA_URL_PRIORITY
        equals("url", ignoreCase = true) -> PRIMARY_MEDIA_URL_PRIORITY + 10
        contains("preview", ignoreCase = true) -> PREVIEW_MEDIA_URL_PRIORITY
        contains("thumbnail", ignoreCase = true) -> PREVIEW_MEDIA_URL_PRIORITY
        contains("poster", ignoreCase = true) -> PREVIEW_MEDIA_URL_PRIORITY
        else -> FALLBACK_MEDIA_URL_PRIORITY
    }

internal val KNOWN_MEDIA_URL_KEYS =
    listOf(
        "video_url",
        "image_url",
        "audio_url",
        "music_url",
        "file_url",
        "url",
        "href",
        "download_url",
        "output_url",
        "media_url",
        "signed_url",
    )
internal val KNOWN_MEDIA_CONTAINER_KEYS = listOf("video", "videos", "image", "images", "audio", "file", "output", "result")
internal const val DATA_URI_PREFIX = "data:"
internal const val PRIMARY_MEDIA_URL_PRIORITY = 0
internal const val IMAGE_REFERENCE_MEDIA_URL_PRIORITY = 30
internal const val FALLBACK_MEDIA_URL_PRIORITY = 50
internal const val PREVIEW_MEDIA_URL_PRIORITY = 100
