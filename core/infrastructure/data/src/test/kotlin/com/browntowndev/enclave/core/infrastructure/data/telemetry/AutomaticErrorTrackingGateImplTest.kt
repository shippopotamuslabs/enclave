package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1292: [AutomaticErrorTrackingGateImpl.resolvedEnabledFlow] waits for the
 * first DataStore emission so callers never act on the pre-load `false` default.
 */
class AutomaticErrorTrackingGateImplTest {
    private val consentKey = booleanPreferencesKey(SettingsPreferenceKeys.AUTOMATIC_ERROR_TRACKING_ENABLED)

    @Test
    fun `cold start resolving true skips pre-load false on resolvedEnabledFlow`() =
        runTest {
            val store = InMemoryPreferencesDataStore()
            val scope = TestScope(testScheduler)
            val gate = AutomaticErrorTrackingGateImpl(store, scope)
            val resolvedEmissions = mutableListOf<Boolean>()
            val collectorJob = gate.resolvedEnabledFlow.onEach { resolvedEmissions += it }.launchIn(scope)

            scope.advanceUntilIdle()
            assertFalse(gate.isAutomaticErrorTrackingEnabled())
            assertFalse(gate.isEnabledFlow.value)
            assertEquals(emptyList<Boolean>(), resolvedEmissions)

            store.emit(preferencesOf(consentKey to true))
            scope.advanceUntilIdle()

            assertTrue(gate.isAutomaticErrorTrackingEnabled())
            assertTrue(gate.isEnabledFlow.value)
            assertEquals(listOf(true), resolvedEmissions)
            collectorJob.cancel()
        }

    @Test
    fun `cold start resolving false emits false once`() =
        runTest {
            val store = InMemoryPreferencesDataStore()
            val scope = TestScope(testScheduler)
            val gate = AutomaticErrorTrackingGateImpl(store, scope)
            val resolvedEmissions = mutableListOf<Boolean>()
            val collectorJob = gate.resolvedEnabledFlow.onEach { resolvedEmissions += it }.launchIn(scope)

            scope.advanceUntilIdle()
            assertEquals(emptyList<Boolean>(), resolvedEmissions)

            store.emit(emptyPreferences())
            scope.advanceUntilIdle()

            assertFalse(gate.isAutomaticErrorTrackingEnabled())
            assertEquals(listOf(false), resolvedEmissions)
            collectorJob.cancel()
        }

    @Test
    fun `toggle from true to false emits both values without duplicates`() =
        runTest {
            val store = InMemoryPreferencesDataStore()
            val scope = TestScope(testScheduler)
            val gate = AutomaticErrorTrackingGateImpl(store, scope)
            val resolvedEmissions = mutableListOf<Boolean>()
            val collectorJob = gate.resolvedEnabledFlow.onEach { resolvedEmissions += it }.launchIn(scope)

            store.emit(preferencesOf(consentKey to true))
            scope.advanceUntilIdle()
            store.emit(preferencesOf(consentKey to true))
            scope.advanceUntilIdle()
            store.emit(preferencesOf(consentKey to false))
            scope.advanceUntilIdle()

            assertFalse(gate.isAutomaticErrorTrackingEnabled())
            assertEquals(listOf(true, false), resolvedEmissions)
            collectorJob.cancel()
        }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val flow = MutableSharedFlow<Preferences>(replay = 1)
        override val data: Flow<Preferences> = flow

        suspend fun emit(preferences: Preferences) {
            flow.emit(preferences)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            error("Not used in AutomaticErrorTrackingGateImplTest")
    }
}
