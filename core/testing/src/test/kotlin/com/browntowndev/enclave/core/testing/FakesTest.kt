package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.settings.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FakesTest {
    @Test
    fun fakeSettings_updatesFlowAndHonoursFailureToggle() = runTest {
        val fake = FakeSettingsRepository()
        fake.updateTheme(AppTheme.DARK)
        assertEquals(AppTheme.DARK, fake.settingsFlow.first().theme)

        fake.shouldFail = true
        val failed = runCatching { fake.updateTheme(AppTheme.LIGHT) }.isFailure
        assertTrue(failed)
        assertEquals(AppTheme.DARK, fake.settingsFlow.first().theme)
    }

    @Test
    fun fakeMemories_insertUpdateAndCoreFilter() = runTest {
        val fake = FakeMemoriesRepository()
        val inserted = fake.insertMemory(MemoryCategory.PSYCH_PROFILE, "profile")
        fake.insertMemory(MemoryCategory.FACTS, "fact")

        assertEquals(listOf(inserted), fake.getCoreMemories())

        fake.updateMemory(inserted.id, "updated")
        assertEquals("updated", fake.getMemoryById(inserted.id)?.content)
    }

    @Test
    fun fakeApiModel_seedAndQueryConfigurations() = runTest {
        val fake = FakeApiModelRepository()
        assertTrue(fake.observeAllConfigurations().first().isEmpty())
        assertTrue(fake.getAllCredentials().isEmpty())

        val credentials =
            ApiCredentials(
                id = ApiCredentialsId("1"),
                displayName = "Test Provider",
                provider = ApiProvider.OPENAI,
                credentialAlias = "test_alias",
            )
        val configuration =
            ApiModelConfiguration(
                id = ApiModelConfigurationId("config-1"),
                apiCredentialsId = credentials.id,
                modelId = "gpt-4o",
                displayName = "Test Config",
            )
        fake.seedCredentials(listOf(credentials))
        fake.seedConfigurations(listOf(configuration))

        assertEquals(listOf(credentials), fake.getAllCredentials())
        assertEquals(listOf(configuration), fake.observeAllConfigurations().first())
        assertEquals(listOf(configuration), fake.getConfigurationsForCredentials(credentials.id))
        assertEquals(configuration, fake.getConfigurationById(configuration.id))
        assertEquals(credentials, fake.getCredentialsById(credentials.id))
    }
}
