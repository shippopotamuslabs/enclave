package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApiProviderUiPolicyParityTest {
    @Test
    fun `ui provider policy values match the domain provider for every entry`() {
        ApiProviderUi.entries.forEach { ui ->
            val domain = ui.toDomain()
            assertEquals(domain.supportsChat, ui.supportsChat, ui.name)
            assertEquals(domain.exposesDiscoveryModelPricing, ui.exposesDiscoveryModelPricing, ui.name)
            assertEquals(domain.defaultBaseUrl(), ui.defaultBaseUrl, ui.name)
            assertEquals(domain.defaultPresetTemperature(), ui.defaultPresetTemperature, ui.name)
            assertEquals(domain.supportsRealtimeVoice, ui.supportsRealtimeVoice, ui.name)
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy.defaultModelId(domain),
                ui.liveVoiceDefaultModelId,
                ui.name,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy.supportsCustomBaseUrl(domain),
                ui.supportsLiveVoiceCustomBaseUrl,
                ui.name,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy
                    .voicesForProvider(domain)
                    .map { it.id to it.displayName },
                ui.liveVoiceVoices.map { it.id to it.displayName },
                ui.name,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy.defaultModelId(domain),
                ui.ttsDefaultModelId,
                ui.name,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy.supportsModelDiscovery(domain),
                ui.supportsTtsModelDiscovery,
                ui.name,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy.supportsCustomBaseUrl(domain),
                ui.supportsTtsCustomBaseUrl,
                ui.name,
            )
        }
        assertEquals(
            ApiProvider.GENERIC_PRESET_TEMPERATURE,
            ApiProviderUi.GENERIC_PRESET_TEMPERATURE,
        )
        assertEquals(ApiProvider.entries.size, ApiProviderUi.entries.size)
    }
}
