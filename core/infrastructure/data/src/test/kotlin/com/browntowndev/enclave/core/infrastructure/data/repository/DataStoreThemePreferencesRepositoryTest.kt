package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DataStoreThemePreferencesRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private class RecordingLoggingPort : LoggingPort {
        data class ExceptionalRecord(
            val tag: String,
            val message: String,
            val throwable: Throwable,
        )

        val exceptionalRecords = mutableListOf<ExceptionalRecord>()

        override fun debug(
            tag: String,
            message: String,
        ) = Unit

        override fun info(
            tag: String,
            message: String,
        ) = Unit

        override fun warning(
            tag: String,
            message: String,
        ) = Unit

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) = Unit

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            exceptionalRecords += ExceptionalRecord(tag, message, throwable)
        }
    }

    @Test
    fun absentFamilyDefaultsToSystem_andWritesPersist() =
        runTest {
            val logging = RecordingLoggingPort()
            val repo = createRepository(logging)

            assertEquals(ThemePreferences(), repo.observe().first())
            assertEquals(ColorMode.System, repo.observe().first().colorMode)
            assertTrue(logging.exceptionalRecords.isEmpty(), "absent family must migrate silently")

            repo.setColorMode(ColorMode.Dark)

            assertEquals(ThemePreferences(ColorMode.Dark), repo.observe().first())
        }

    @Test
    fun storedTonalFamilyMigratesSilentlyAndDeletesKey() =
        runTest {
            val logging = RecordingLoggingPort()
            val store = createStore("tonal")
            store.edit {
                it[stringPreferencesKey("theme_family")] = "Tonal"
                it[stringPreferencesKey("theme_color_mode")] = "Dark"
            }
            val repo = DataStoreThemePreferencesRepository(store, logging)

            assertEquals(ColorMode.Dark, repo.observe().first().colorMode)
            assertTrue(logging.exceptionalRecords.isEmpty(), "stored Tonal must migrate silently")
            assertNull(store.data.first()[stringPreferencesKey("theme_family")], "stored Tonal key must be deleted")
        }

    @Test
    fun storedLegacyNonTonalFamilyIsExceptional_deletesKeyAndFallsBackToStoredMode() =
        runTest {
            val logging = RecordingLoggingPort()
            val store = createStore("legacy-family")
            store.edit {
                it[stringPreferencesKey("theme_family")] = "NeoBrutalist"
                it[stringPreferencesKey("theme_color_mode")] = "Dark"
            }
            val repo = DataStoreThemePreferencesRepository(store, logging)

            // Falls back to Tonal at the stored color mode (Dark).
            assertEquals(ColorMode.Dark, repo.observe().first().colorMode)

            assertEquals(1, logging.exceptionalRecords.size)
            val record = logging.exceptionalRecords.single()
            assertEquals(DataStoreThemePreferencesRepository.TAG, record.tag)
            assertTrue(record.message.contains("NeoBrutalist"), "record must name the stored value: ${record.message}")
            assertNotNull(record.throwable)
            assertNull(store.data.first()[stringPreferencesKey("theme_family")], "legacy key must be deleted")

            // One-time only: a second observation logs nothing new.
            repo.observe().first()
            assertEquals(1, logging.exceptionalRecords.size)
        }

    @Test
    fun legacySettingsThemeIsHonouredWhenNoColorModeStored() =
        runTest {
            val store = createStore("legacy")
            store.edit { it[stringPreferencesKey("settings_theme")] = "DARK" }
            val legacyRepo = DataStoreThemePreferencesRepository(store, RecordingLoggingPort())

            assertEquals(ColorMode.Dark, legacyRepo.observe().first().colorMode)
        }

    private fun createRepository(loggingPort: LoggingPort) =
        DataStoreThemePreferencesRepository(createStore("theme"), loggingPort)

    private fun createStore(name: String) =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.Unconfined),
            produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
        )
}
