package com.browntowndev.enclave.app.telemetry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryCorrelationProviderImplTest {
    private class FakeDataStore(
        initial: Preferences = emptyPreferences(),
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }

        fun current(): Preferences = state.value
    }

    private val installIdKey = stringPreferencesKey(SettingsPreferenceKeys.TELEMETRY_INSTALL_ID)

    private fun provider(
        dataStore: FakeDataStore,
        scope: TestScope,
        sessionId: String = "session-fixed",
        appVersion: String = "9.9.9-test",
    ): TelemetryCorrelationProviderImpl =
        TelemetryCorrelationProviderImpl(
            dataStore = dataStore,
            applicationScope = scope,
            sessionId = sessionId,
            appVersion = appVersion,
        )

    @Test
    fun `hashInstallId is full lowercase hex SHA-256 of salted install id`() {
        val installId = "11111111-2222-3333-4444-555555555555"
        val expected =
            MessageDigest
                .getInstance("SHA-256")
                .digest("enclave-telemetry-install-v1:$installId".toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        val hash = TelemetryCorrelationProviderImpl.hashInstallId(installId)

        assertEquals(expected, hash)
        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(hash, TelemetryCorrelationProviderImpl.hashInstallId("other-install-id"))
    }

    @Test
    fun `context returns injected session and version and stable session across calls`() {
        val scope = TestScope()
        val provider = provider(FakeDataStore(), scope)

        val first = provider.correlationContext()
        val second = provider.correlationContext()

        assertEquals("session-fixed", first.sessionId)
        assertEquals(first.sessionId, second.sessionId)
        assertEquals("9.9.9-test", first.appVersion)
    }

    @Test
    fun `install id is generated and persisted once and hashed into the context`() {
        val scope = TestScope()
        val dataStore = FakeDataStore()
        val provider = provider(dataStore, scope)

        scope.advanceUntilIdle()

        val storedId = dataStore.current()[installIdKey]
        assertTrue(!storedId.isNullOrBlank(), "expected a persisted install id")
        assertEquals(
            TelemetryCorrelationProviderImpl.hashInstallId(storedId!!),
            provider.correlationContext().installIdHash,
        )

        scope.advanceUntilIdle()
        assertEquals(storedId, dataStore.current()[installIdKey])
    }

    @Test
    fun `pre-existing install id is reused instead of regenerated`() {
        val scope = TestScope()
        val existingId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val dataStore = FakeDataStore(preferencesOf(installIdKey to existingId))
        val provider = provider(dataStore, scope)

        scope.advanceUntilIdle()

        assertEquals(existingId, dataStore.current()[installIdKey])
        assertEquals(
            TelemetryCorrelationProviderImpl.hashInstallId(existingId),
            provider.correlationContext().installIdHash,
        )
    }
}
