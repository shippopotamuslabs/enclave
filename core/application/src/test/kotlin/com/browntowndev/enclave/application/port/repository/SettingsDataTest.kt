package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.application.util.isCacConfigured
import com.browntowndev.enclave.domain.model.settings.CacConfig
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
        assertFalse(settings().isCacConfigured())
        assertFalse(settings(daemonUrl = "https://daemon.example.com").isCacConfigured())
        assertFalse(settings(passwordPresent = true).isCacConfigured())
        assertTrue(settings(daemonUrl = "https://daemon.example.com", passwordPresent = true).isCacConfigured())
    }
}
