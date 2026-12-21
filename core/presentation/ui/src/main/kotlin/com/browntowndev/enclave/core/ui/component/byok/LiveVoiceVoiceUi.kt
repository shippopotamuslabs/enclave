package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy

/**
 * Presentation accessors over the domain Live Voice provider policy
 * (ENC-788). Composables read policy through these ApiProviderUi extensions
 * so no domain policy type is referenced from a composable body; the domain
 * [LiveVoiceProviderPolicy] stays the single owner of the values.
 */
@Immutable
data class LiveVoiceVoiceUi(
    val id: String,
    val displayName: String,
)

fun ApiProviderUi.liveVoiceDefaultModelId(): String =
    LiveVoiceProviderPolicy.defaultModelId(toDomain())

fun ApiProviderUi.liveVoiceVoices(): List<LiveVoiceVoiceUi> =
    LiveVoiceProviderPolicy.voicesForProvider(toDomain()).map { voice ->
        LiveVoiceVoiceUi(id = voice.id, displayName = voice.displayName)
    }

fun ApiProviderUi.supportsLiveVoiceCustomBaseUrl(): Boolean =
    LiveVoiceProviderPolicy.supportsCustomBaseUrl(toDomain())
