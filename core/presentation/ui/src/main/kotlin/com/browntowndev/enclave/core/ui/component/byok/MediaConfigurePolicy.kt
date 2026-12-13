package com.browntowndev.enclave.core.ui.component.byok

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider

fun ApiProvider.showsMediaBaseUrlOverride(): Boolean = this == ApiProvider.OPENAI

/** fal.ai task support is defined by discovery; manual toggles would break generation. */
fun ApiProvider.locksMediaTaskToggles(discoveredTasks: Set<MediaTask>): Boolean =
    this == ApiProvider.FAL && discoveredTasks.isNotEmpty()

fun MediaCapability.requiresMediaTaskSelection(): Boolean = this == MediaCapability.IMAGE || this == MediaCapability.VIDEO

fun Set<MediaTask>.hasRelevantTaskFor(capability: MediaCapability): Boolean = any { it.kind == capability }

fun isMediaProviderSaveEnabled(
    displayName: String,
    modelName: String,
    capability: MediaCapability,
    tasks: Set<MediaTask>,
    apiKeyPresent: Boolean,
): Boolean {
    if (displayName.isBlank() || modelName.isBlank() || !apiKeyPresent) return false
    if (capability.requiresMediaTaskSelection() && !tasks.hasRelevantTaskFor(capability)) {
        return false
    }
    return true
}

fun mediaTaskDisplayLabel(task: MediaTask): String =
    when (task) {
        MediaTask.TEXT_TO_IMAGE -> "Text to Image"
        MediaTask.EDIT_IMAGE -> "Image Edit"
        MediaTask.TEXT_TO_VIDEO -> "Text to Video"
        MediaTask.IMAGE_TO_VIDEO -> "Image to Video"
    }

fun isTtsProviderSaveEnabled(
    displayName: String,
    voiceName: String,
    apiKeyPresent: Boolean,
): Boolean = displayName.isNotBlank() && voiceName.isNotBlank() && apiKeyPresent

/** Model ID displayed (and, in onboarding, persisted) when the draft has none. */
fun defaultTtsModelId(provider: ApiProvider): String =
    when (provider) {
        ApiProvider.FAL -> "fal-ai/minimax/speech-02-hd"
        else -> "gemini-3.1-flash-tts-preview"
    }
