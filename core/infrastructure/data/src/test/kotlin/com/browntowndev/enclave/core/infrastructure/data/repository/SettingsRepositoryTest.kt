package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.FakeSettingsPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests for SettingsPort interface contract.
 * Uses FakeSettingsPort to verify the interface contract.
 */
class SettingsRepositoryTest {
    private lateinit var repository: FakeSettingsPort

    @BeforeEach
    fun setup() {
        repository = FakeSettingsPort()
    }

    // Test settingsFlow returns default values when no preferences exist

    @Test
    fun `settingsFlow returns default values initially`() =
        runTest {
            // When
            val settings = repository.settingsFlow.first()

            // Then
            assertEquals(AppTheme.SYSTEM, settings.theme)
            assertTrue(settings.hapticResponse)
            assertTrue(settings.customizationEnabled)
            assertEquals(SystemPromptOption.CONCISE, settings.selectedPromptOption)
            assertEquals("", settings.customPromptText)
            assertTrue(settings.allowMemories)
            assertFalse(settings.searchEnabled)
            assertFalse(settings.tavilyKeyPresent)
        }

    // Test updateTheme

    @Test
    fun `updateTheme updates theme in settingsFlow`() =
        runTest {
            // When
            repository.updateTheme(AppTheme.DARK)

            // Then
            val settings = repository.settingsFlow.first()
            assertEquals(AppTheme.DARK, settings.theme)
        }

    @Test
    fun `updateTheme works for all theme values`() =
        runTest {
            // Given
            val themes = listOf(AppTheme.SYSTEM, AppTheme.DYNAMIC, AppTheme.DARK, AppTheme.LIGHT)

            // When & Then
            themes.forEach { theme ->
                repository.updateTheme(theme)
                val settings = repository.settingsFlow.first()
                assertEquals(theme, settings.theme)
            }
        }

    // Test updateHapticResponse

    @Test
    fun `updateHapticResponse updates value in settingsFlow`() =
        runTest {
            // When
            repository.updateHapticResponse(false)

            // Then
            val settings = repository.settingsFlow.first()
            assertFalse(settings.hapticResponse)
        }

    // Test updateCustomizationEnabled

    @Test
    fun `updateCustomizationEnabled updates value in settingsFlow`() =
        runTest {
            // When
            repository.updateCustomizationEnabled(false)

            // Then
            val settings = repository.settingsFlow.first()
            assertFalse(settings.customizationEnabled)
        }

    // Test updateSelectedPromptOption

    @Test
    fun `updateSelectedPromptOption updates value in settingsFlow`() =
        runTest {
            // When
            repository.updateSelectedPromptOption(SystemPromptOption.CUSTOM)

            // Then
            val settings = repository.settingsFlow.first()
            assertEquals(SystemPromptOption.CUSTOM, settings.selectedPromptOption)
        }

    @Test
    fun `updateSelectedPromptOption works for all options`() =
        runTest {
            // Given
            val options =
                listOf(
                    SystemPromptOption.CUSTOM,
                    SystemPromptOption.CONCISE,
                    SystemPromptOption.FORMAL,
                    SystemPromptOption.RIGOROUS,
                )

            // When & Then
            options.forEach { option ->
                repository.updateSelectedPromptOption(option)
                val settings = repository.settingsFlow.first()
                assertEquals(option, settings.selectedPromptOption)
            }
        }

    // Test updateCustomPromptText

    @Test
    fun `updateCustomPromptText updates text in settingsFlow`() =
        runTest {
            // When
            repository.updateCustomPromptText("My custom prompt")

            // Then
            val settings = repository.settingsFlow.first()
            assertEquals("My custom prompt", settings.customPromptText)
        }

    @Test
    fun `updateCustomPromptText allows empty string`() =
        runTest {
            // When
            repository.updateCustomPromptText("")

            // Then
            val settings = repository.settingsFlow.first()
            assertEquals("", settings.customPromptText)
        }

    // Test updateAllowMemories

    @Test
    fun `updateAllowMemories updates value in settingsFlow`() =
        runTest {
            // When
            repository.updateAllowMemories(false)

            // Then
            val settings = repository.settingsFlow.first()
            assertFalse(settings.allowMemories)
        }

    @Test
    fun `updateSearchEnabled updates value in settingsFlow`() =
        runTest {
            repository.updateSearchEnabled(true)

            val settings = repository.settingsFlow.first()
            assertTrue(settings.searchEnabled)
        }

    // ENC-568: presence is the single vault-marker derivation — a stored
    // marker means present and surfaces its credential id; any other
    // stored value (e.g. a legacy device key) does not.
    @Test
    fun `saveTavilyApiKey marks key as present in settingsFlow`() =
        runTest {
            repository.saveTavilyApiKey(ByokVaultCredentialMarker.aliasFor("cred-tavily-1"))

            val settings = repository.settingsFlow.first()
            assertTrue(settings.tavilyKeyPresent)
            assertEquals("cred-tavily-1", settings.tavilyVaultCredentialId)
        }

    @Test
    fun `saveTavilyApiKey with a non-marker value does not mark present`() =
        runTest {
            repository.saveTavilyApiKey("tavily-secret")

            val settings = repository.settingsFlow.first()
            assertFalse(settings.tavilyKeyPresent)
            assertNull(settings.tavilyVaultCredentialId)
        }

    @Test
    fun `clearTavilyApiKey clears key presence in settingsFlow`() =
        runTest {
            repository.saveTavilyApiKey(ByokVaultCredentialMarker.aliasFor("cred-tavily-1"))
            repository.clearTavilyApiKey()

            val settings = repository.settingsFlow.first()
            assertFalse(settings.tavilyKeyPresent)
            assertNull(settings.tavilyVaultCredentialId)
        }

    // Test multiple settings updates

    @Test
    fun `multiple settings updates are all persisted`() =
        runTest {
            // When
            repository.updateTheme(AppTheme.DARK)
            repository.updateHapticResponse(false)
            repository.updateCustomizationEnabled(false)
            repository.updateSelectedPromptOption(SystemPromptOption.RIGOROUS)
            repository.updateCustomPromptText("Test prompt")
            repository.updateAllowMemories(false)
            repository.updateSearchEnabled(true)
            repository.saveTavilyApiKey(ByokVaultCredentialMarker.aliasFor("cred-tavily-1"))

            // Then
            val settings = repository.settingsFlow.first()
            assertEquals(AppTheme.DARK, settings.theme)
            assertFalse(settings.hapticResponse)
            assertFalse(settings.customizationEnabled)
            assertEquals(SystemPromptOption.RIGOROUS, settings.selectedPromptOption)
            assertEquals("Test prompt", settings.customPromptText)
            assertFalse(settings.allowMemories)
            assertTrue(settings.searchEnabled)
            assertTrue(settings.tavilyKeyPresent)
        }

    // Test error handling

    @Test
    fun `updateTheme throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateTheme = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateTheme(AppTheme.DARK) }
            }
        }

    @Test
    fun `updateHapticResponse throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateHapticResponse = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateHapticResponse(false) }
            }
        }

    @Test
    fun `updateCustomizationEnabled throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateCustomizationEnabled = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateCustomizationEnabled(false) }
            }
        }

    @Test
    fun `updateSelectedPromptOption throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateSelectedPromptOption = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateSelectedPromptOption(SystemPromptOption.CONCISE) }
            }
        }

    @Test
    fun `updateCustomPromptText throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateCustomPromptText = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateCustomPromptText("test") }
            }
        }

    @Test
    fun `updateAllowMemories throws exception when repository fails`() =
        runTest {
            // Given
            repository.shouldThrowOnUpdateAllowMemories = true

            // When/Then
            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateAllowMemories(false) }
            }
        }

    @Test
    fun `updateSearchEnabled throws exception when repository fails`() =
        runTest {
            repository.shouldThrowOnUpdateSearchEnabled = true

            assertThrows(RuntimeException::class.java) {
                runTest { repository.updateSearchEnabled(true) }
            }
        }

    @Test
    fun `saveTavilyApiKey throws exception when repository fails`() =
        runTest {
            repository.shouldThrowOnSaveTavilyApiKey = true

            assertThrows(RuntimeException::class.java) {
                runTest { repository.saveTavilyApiKey("tavily-secret") }
            }
        }

    @Test
    fun `clearTavilyApiKey throws exception when repository fails`() =
        runTest {
            repository.shouldThrowOnClearTavilyApiKey = true

            assertThrows(RuntimeException::class.java) {
                runTest { repository.clearTavilyApiKey() }
            }
        }
}
