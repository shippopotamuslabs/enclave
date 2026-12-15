package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

internal fun buildSettingsUiStateFactory(
    localModelAssetUiMapper: LocalModelAssetUiMapper = LocalModelAssetUiMapper(),
    apiModelAssetUiMapper: ApiModelAssetUiMapper = ApiModelAssetUiMapper(),
    ttsProviderAssetUiMapper: TtsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
    mediaProviderAssetUiMapper: MediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
    apiDiscoveryUiFilter: ApiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
    applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
    usageSpendUiMapper: UsageSpendUiMapper = UsageSpendUiMapper(),
    modelPackUiMapper: ModelPackUiMapper = ModelPackUiMapper(),
): SettingsUiStateFactory =
    SettingsUiStateFactory(
        SettingsUiStateAssembler(
            localModelAssetUiMapper = localModelAssetUiMapper,
            apiModelAssetUiMapper = apiModelAssetUiMapper,
            ttsProviderAssetUiMapper = ttsProviderAssetUiMapper,
            mediaProviderAssetUiMapper = mediaProviderAssetUiMapper,
            apiDiscoveryUiFilter = apiDiscoveryUiFilter,
            applyApiModelMetadataDefaultsUseCase = applyApiModelMetadataDefaultsUseCase,
            usageSpendUiMapper = usageSpendUiMapper,
            modelPackUiMapper = modelPackUiMapper,
        ),
    )

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.subscribeSettingsUiState(viewModel: SettingsViewModel) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        viewModel.uiState.collect {}
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class UiStateSubscriptionExtension : AfterEachCallback {
    private var subscriptionScope: TestScope? = null

    internal fun subscribe(viewModel: SettingsViewModel) {
        subscriptionScope?.cancel()
        subscriptionScope =
            TestScope(UnconfinedTestDispatcher()).apply {
                launch { viewModel.uiState.collect {} }
            }
    }

    fun unsubscribe() {
        subscriptionScope?.cancel()
        subscriptionScope = null
    }

    override fun afterEach(context: ExtensionContext) {
        unsubscribe()
    }
}
