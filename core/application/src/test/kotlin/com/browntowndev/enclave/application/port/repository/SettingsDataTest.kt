package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsDataTest {
    private fun settings(
        daemonUrl: String = "",
        passwordPresent: Boolean = false,
    ): SettingsData =
        SettingsData(
            cacConfig = CacConfig(daemonUrl = daemonUrl),
            cacPasswordPresent = passwordPresent,
        )

    @Test
    fun `isCacConfigured requires both daemon url and stored password`() {
        assertFalse(settings().isCacConfigured)
        assertFalse(settings(daemonUrl = "https://daemon.example.com").isCacConfigured)
        assertFalse(settings(passwordPresent = true).isCacConfigured)
        assertTrue(settings(daemonUrl = "https://daemon.example.com", passwordPresent = true).isCacConfigured)
    }

    @Test
    fun `IGTA-16b isWebSearchSkillConfigured false when EXA selected without exa key`() {
        val settings =
            SettingsData(
                searchEnabled = true,
                searchProvider = SearchProvider.EXA,
                exaKeyPresent = false,
                tavilyKeyPresent = true,
            )

        assertFalse(settings.isWebSearchSkillConfigured)
    }

    @Test
    fun `isWebSearchSkillConfigured true when Tavily enabled with key`() {
        val settings =
            SettingsData(
                searchEnabled = true,
                searchProvider = SearchProvider.TAVILY,
                tavilyKeyPresent = true,
            )

        assertTrue(settings.isWebSearchSkillConfigured)
    }

    @Test
    fun `isXSearchSkillConfigured requires key and toggle`() {
        assertFalse(
            SettingsData(xSearchEnabled = true, xApiKeyPresent = false).isXSearchSkillConfigured,
        )
        assertTrue(
            SettingsData(xSearchEnabled = true, xApiKeyPresent = true).isXSearchSkillConfigured,
        )
    }
}
