package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

private val automaticErrorTrackingKey =
    booleanPreferencesKey(SettingsPreferenceKeys.AUTOMATIC_ERROR_TRACKING_ENABLED)

/**
 * DataStore-backed [AutomaticErrorTrackingGatePort] (ENC-786: moved out of :app
 * into :core:infrastructure:data, the layer that owns DataStore adapters).
 */
@Singleton
class AutomaticErrorTrackingGateImpl
    @Inject
    constructor(
        dataStore: DataStore<Preferences>,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : AutomaticErrorTrackingGatePort {
        private val enabledState = MutableStateFlow(false)
        override val isEnabledFlow: StateFlow<Boolean> = enabledState.asStateFlow()

        init {
            dataStore.data
                .map { preferences -> preferences[automaticErrorTrackingKey] ?: false }
                .distinctUntilChanged()
                .onEach { isEnabled -> enabledState.value = isEnabled }
                .launchIn(applicationScope)
        }

        override fun isAutomaticErrorTrackingEnabled(): Boolean = enabledState.value
    }
