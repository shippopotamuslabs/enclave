package com.browntowndev.enclave.app.telemetry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadScheduler
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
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

@Singleton
class AutomaticErrorTrackingGateImpl
    @Inject
    constructor(
        dataStore: DataStore<Preferences>,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : AutomaticErrorTrackingGate {
        private val enabledState = MutableStateFlow(false)
        val isEnabledFlow: StateFlow<Boolean> = enabledState.asStateFlow()

        init {
            dataStore.data
                .map { preferences -> preferences[automaticErrorTrackingKey] ?: false }
                .distinctUntilChanged()
                .onEach { isEnabled -> enabledState.value = isEnabled }
                .launchIn(applicationScope)
        }

        override fun isAutomaticErrorTrackingEnabled(): Boolean = enabledState.value
    }

@Singleton
class AutomaticErrorTrackingCoordinator
    @Inject
    constructor(
        gate: AutomaticErrorTrackingGateImpl,
        exceptionalFailurePort: ExceptionalFailurePort,
        telemetryUploadScheduler: TelemetryUploadScheduler,
        @ApplicationScope applicationScope: CoroutineScope,
    ) {
        init {
            gate.isEnabledFlow
                .onEach { isEnabled ->
                    // ENC-281: the router owns every Crashlytics SDK call,
                    // including the collection toggle (guarded there).
                    exceptionalFailurePort.setExceptionalTrackingEnabled(isEnabled)
                    if (isEnabled) {
                        telemetryUploadScheduler.schedule()
                    } else {
                        telemetryUploadScheduler.cancel()
                    }
                }.launchIn(applicationScope)
        }
    }
