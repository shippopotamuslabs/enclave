package com.browntowndev.enclave.feature.settings
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.EmptySettingsLiveVoiceUseCases
import com.browntowndev.enclave.application.usecase.settings.SaveApiPresetUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveApiProviderDraftUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

internal object UnwiredSettingsApiProviderUseCases : SettingsApiProviderUseCases {
    private fun <T> unwired(name: String): T = error("SettingsApiProviderUseCases.$name is not wired")

    override val getApiModelAssets: GetApiModelAssetsUseCase
        get() = unwired("getApiModelAssets")
    override val saveApiProviderDraft: SaveApiProviderDraftUseCase
        get() = unwired("saveApiProviderDraft")
    override val saveApiPreset: SaveApiPresetUseCase
        get() = unwired("saveApiPreset")
    override val discoverApiModels: DiscoverApiModelsUseCase
        get() = unwired("discoverApiModels")
    override val applyApiModelMetadataDefaults: ApplyApiModelMetadataDefaultsUseCase
        get() = unwired("applyApiModelMetadataDefaults")
    override val testApiProviderConnection: TestApiProviderConnectionUseCase
        get() = unwired("testApiProviderConnection")
    override val fetchOpenRouterModelEndpoints: com.browntowndev.enclave.application.usecase.byok.FetchOpenRouterModelEndpointsUseCase
        get() = unwired("fetchOpenRouterModelEndpoints")
}

internal object NoOpViewModelErrorHandler : ViewModelErrorHandler {
    private val events = Channel<String>(Channel.BUFFERED)

    override val errorEvents: Flow<String> = events.receiveAsFlow()

    override fun handleError(request: ViewModelErrorRequest) = Unit

    override fun coroutineExceptionHandler(
        operationName: String,
        devMessage: String,
        userMessage: String,
        classification: FailureClassification,
        errorType: OperationErrorType?,
    ): CoroutineExceptionHandler = CoroutineExceptionHandler { _, _ -> }
}

internal fun defaultLiveVoiceProvidersCoordinator(): LiveVoiceProvidersCoordinator =
    LiveVoiceProvidersCoordinator(
        apiProviderUseCases = UnwiredSettingsApiProviderUseCases,
        liveVoiceUseCases = EmptySettingsLiveVoiceUseCases,
        errorHandler = NoOpViewModelErrorHandler,
    )
