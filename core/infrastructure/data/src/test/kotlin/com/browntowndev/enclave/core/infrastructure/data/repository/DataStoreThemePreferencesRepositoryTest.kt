package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DataStoreThemePreferencesRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun absentFamilyDefaultsToSystem_andWritesPersist() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val repo = createRepository(telemetry)

                assertEquals(ThemePreferences(), repo.observe().first())
                assertEquals(ColorMode.System, repo.observe().first().colorMode)
                assertTrue(logging.warningWithThrowableCalls.isEmpty(), "absent family must migrate silently")
                assertTrue(telemetry.emittedEvents.isEmpty(), "absent family must emit no outcome")

                repo.setColorMode(ColorMode.Dark)

                assertEquals(ThemePreferences(ColorMode.Dark), repo.observe().first())
            }
        }

    @Test
    fun storedTonalFamilyMigratesSilentlyAndDeletesKey() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val store = createStore("tonal")
                store.edit {
                    it[stringPreferencesKey("theme_family")] = "Tonal"
                    it[stringPreferencesKey("theme_color_mode")] = "Dark"
                }
                val repo = DataStoreThemePreferencesRepository(store, telemetry, TestClock())

                assertEquals(ColorMode.Dark, repo.observe().first().colorMode)
                assertTrue(logging.warningWithThrowableCalls.isEmpty(), "stored Tonal must migrate silently")
                assertTrue(telemetry.emittedEvents.isEmpty(), "stored Tonal must emit no outcome")
                assertNull(store.data.first()[stringPreferencesKey("theme_family")], "stored Tonal key must be deleted")
            }
        }

    @Test
    fun storedLegacyNonTonalFamilyWarnsAndEmitsOutcome_deletesKeyAndFallsBackToStoredMode() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val store = createStore("legacy-family")
                store.edit {
                    it[stringPreferencesKey("theme_family")] = "NeoBrutalist"
                    it[stringPreferencesKey("theme_color_mode")] = "Dark"
                }
                val repo = DataStoreThemePreferencesRepository(store, telemetry, TestClock())

                // Falls back to Tonal at the stored color mode (Dark).
                assertEquals(ColorMode.Dark, repo.observe().first().colorMode)

                val warning = logging.warningWithThrowableCalls.single()
                assertEquals("DataStoreThemePreferences", warning.tag)
                assertTrue(warning.message.contains("NeoBrutalist"), "warning must name the stored value: ${warning.message}")
                val outcome = telemetry.emittedEvents.single() as OperationOutcome
                assertEquals(OperationName("theme.family.migrate"), outcome.operationName)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
                assertEquals(false, outcome.isTerminal)
                assertNull(store.data.first()[stringPreferencesKey("theme_family")], "legacy key must be deleted")

                // One-time only: a second observation logs nothing new.
                repo.observe().first()
                assertEquals(1, logging.warningWithThrowableCalls.size)
                assertEquals(1, telemetry.emittedEvents.size)
            }
        }

    @Test
    fun legacySettingsThemeIsHonouredWhenNoColorModeStored() =
        runTest {
            val store = createStore("legacy")
            store.edit { it[stringPreferencesKey("settings_theme")] = "DARK" }
            val legacyRepo = DataStoreThemePreferencesRepository(store, FakeTelemetry(), TestClock())

            assertEquals(ColorMode.Dark, legacyRepo.observe().first().colorMode)
        }

    private fun createRepository(
        telemetry: FakeTelemetry = FakeTelemetry(),
    ) = DataStoreThemePreferencesRepository(createStore("theme"), telemetry, TestClock())

    private fun createStore(name: String) =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.Unconfined),
            produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
        )
}
