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
        }
        assertEquals(
            ApiProvider.GENERIC_PRESET_TEMPERATURE,
            ApiProviderUi.GENERIC_PRESET_TEMPERATURE,
        )
        assertEquals(ApiProvider.entries.size, ApiProviderUi.entries.size)
    }
}
