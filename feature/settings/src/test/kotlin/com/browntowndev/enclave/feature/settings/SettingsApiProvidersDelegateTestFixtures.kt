package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases
import com.browntowndev.enclave.core.testing.FakeFetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.util.SystemClock

internal fun createSettingsApiProvidersDelegate(
    apiProviderUseCases: SettingsApiProviderUseCases,
    ttsUseCases: SettingsTtsUseCases,
    liveVoiceUseCases: SettingsLiveVoiceUseCases,
    mediaUseCases: SettingsMediaUseCases,
    deletionHelper: SettingsDeletionHelper,
    apiModelAssetUiMapper: ApiModelAssetUiMapper = ApiModelAssetUiMapper(),
    errorHandler: ViewModelErrorHandler,
): SettingsApiProvidersDelegate =
    SettingsApiProvidersDelegate(
        byokCoordinator =
            ByokProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = apiModelAssetUiMapper,
                errorHandler = errorHandler,
                loggingPort = FakeLoggingPort(),
                operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock(), loggingPort = FakeLoggingPort()),
                clock = SystemClock(),
                enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
            ),
        ttsCoordinator =
            TtsProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                ttsUseCases = ttsUseCases,
                errorHandler = errorHandler,
            ),
        liveVoiceCoordinator =
            LiveVoiceProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                liveVoiceUseCases = liveVoiceUseCases,
                errorHandler = errorHandler,
            ),
        mediaCoordinator =
            MediaProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                mediaUseCases = mediaUseCases,
                fetchApiProviderModelDetailUseCase = FakeFetchApiProviderModelDetailUseCase(),
                errorHandler = errorHandler,
                enrollVaultCredentialByServerIdUseCase =
                    com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl(
                        com.browntowndev.enclave.core.testing
                            .FakeByokVaultPort(),
                    ),
                deleteByokVaultCredentialUseCase =
                    com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                        com.browntowndev.enclave.core.testing
                            .FakeByokVaultPort(),
                    ),
                loggingPort =
                    com.browntowndev.enclave.core.testing
                        .FakeLoggingPort(),
            ),
    )
