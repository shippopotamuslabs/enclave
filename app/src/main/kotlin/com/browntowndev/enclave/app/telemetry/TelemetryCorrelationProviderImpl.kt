package com.browntowndev.enclave.app.telemetry

import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.BuildConfig
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

private val telemetryInstallIdKey =
    stringPreferencesKey(SettingsPreferenceKeys.TELEMETRY_INSTALL_ID)

/**
 * Production [TelemetryCorrelationProvider] (ENC-840), built on the same
 * settings DataStore + application-scope flow caching as
 * [AutomaticErrorTrackingGateImpl].
 *
 * - [TelemetryCorrelationContext.sessionId] is a UUID generated once per
 *   process (per launch).
 * - [TelemetryCorrelationContext.appVersion] is `BuildConfig.VERSION_NAME`.
 * - [TelemetryCorrelationContext.installIdHash] is the lowercase hex
 *   SHA-256 of `"$INSTALL_SALT:<install-scoped UUID>"`. The UUID is
 *   generated once and persisted in the settings DataStore; the raw value
 *   never leaves the device. The salt is a fixed app constant for v1 and
 *   may be rotated together with the install id — the pair rotates on
 *   reinstall (DataStore is cleared) and, once account-deletion clears
 *   the key, on account delete. Until the first DataStore emission lands
 *   the hash is empty rather than a fabricated value.
 */
@Singleton
class TelemetryCorrelationProviderImpl
    @VisibleForTesting
    internal constructor(
        dataStore: DataStore<Preferences>,
        @ApplicationScope applicationScope: CoroutineScope,
        private val sessionId: String,
        private val appVersion: String,
    ) : TelemetryCorrelationProvider {
        @Inject
        constructor(
            dataStore: DataStore<Preferences>,
            @ApplicationScope applicationScope: CoroutineScope,
        ) : this(
            dataStore = dataStore,
            applicationScope = applicationScope,
            sessionId = UUID.randomUUID().toString(),
            appVersion = BuildConfig.VERSION_NAME,
        )

        private val installId = MutableStateFlow<String?>(null)
        private val installIdPersistScheduled = AtomicBoolean(false)

        init {
            dataStore.data
                .map { preferences -> preferences[telemetryInstallIdKey] }
                .distinctUntilChanged()
                .onEach { stored ->
                    if (stored != null) {
                        installId.value = stored
                    } else {
                        // The key was cleared after a value was set (rotation):
                        // drop the stale id immediately and re-arm generation
                        // so repeated clears keep rotating.
                        installId.value = null
                        installIdPersistScheduled.set(false)
                        if (installIdPersistScheduled.compareAndSet(false, true)) {
                            applicationScope.launch {
                                try {
                                    dataStore.edit { preferences ->
                                        // Only write when still absent: a value stored
                                        // between the null emission and this edit must
                                        // win instead of being clobbered.
                                        if (preferences[telemetryInstallIdKey] == null) {
                                            preferences[telemetryInstallIdKey] =
                                                UUID.randomUUID().toString()
                                        }
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    // Recover on a later emission instead of
                                    // leaving the install hash empty for the
                                    // whole process lifetime.
                                    installIdPersistScheduled.set(false)
                                }
                            }
                        }
                    }
                }.launchIn(applicationScope)
        }

        override fun correlationContext(): TelemetryCorrelationContext =
            TelemetryCorrelationContext(
                sessionId = sessionId,
                installIdHash = installId.value?.let { hashInstallId(it) }.orEmpty(),
                appVersion = appVersion,
            )

        companion object {
            /** Fixed v1 salt for the install-id hash; rotatable with the install id. */
            const val INSTALL_SALT = "enclave-telemetry-install-v1"

            /** Full lowercase-hex SHA-256 of `"$INSTALL_SALT:$installId"`. */
            fun hashInstallId(installId: String): String =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest("$INSTALL_SALT:$installId".toByteArray(StandardCharsets.UTF_8))
                    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
        }
    }
