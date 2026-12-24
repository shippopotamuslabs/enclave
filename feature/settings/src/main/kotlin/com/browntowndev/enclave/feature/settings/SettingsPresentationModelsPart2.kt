package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.profile.ProfileCostEstimate

// Legacy FAST/THINKING domain values converge on UI DEFAULT (ENC-649), so the
// reverse map excludes them; UI DEFAULT resolves to the live domain DEFAULT.
private val MODEL_TYPE_BY_UI: Map<ModelTypeUi, ModelType> =
    MODEL_TYPE_UI_BY_DOMAIN.entries
        .filter { (domain, _) -> domain != ModelType.FAST && domain != ModelType.THINKING }
        .associate { (domain, ui) -> ui to domain }

internal fun DictationStyleUi.toDomain(): com.browntowndev.enclave.domain.model.settings.DictationStyle =
    when (this) {
        DictationStyleUi.RAW -> com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW
        DictationStyleUi.POLISHED -> com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED
    }

internal fun com.browntowndev.enclave.domain.model.settings.DictationStyle.toUi(): DictationStyleUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW -> DictationStyleUi.RAW
        com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED -> DictationStyleUi.POLISHED
    }

internal fun com.browntowndev.enclave.domain.model.inference.ModelSource.toUi(): ModelSourceUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE -> ModelSourceUi.ON_DEVICE
        com.browntowndev.enclave.domain.model.inference.ModelSource.API -> ModelSourceUi.API
        com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED -> ModelSourceUi.PROVIDED
    }

internal fun ModelSourceUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ModelSource =
    when (this) {
        ModelSourceUi.ON_DEVICE -> com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE
        ModelSourceUi.API -> com.browntowndev.enclave.domain.model.inference.ModelSource.API
        ModelSourceUi.PROVIDED -> com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED
    }

internal fun ModelType.toUi(): ModelTypeUi = MODEL_TYPE_UI_BY_DOMAIN.getValue(this)

internal fun ModelTypeUi.toDomain(): ModelType = MODEL_TYPE_BY_UI.getValue(this)

internal fun ApiModelConfiguration.toUi(): ConfiguredModelUi =
    ConfiguredModelUi(
        id = id.value,
        displayName = displayName,
        modelId = modelId,
        isMultimodal = isMultimodal,
    )

internal fun ProfileCostEstimate.toUi(): ProfileCostEstimateUi =
    ProfileCostEstimateUi(
        estimatedInputTokens = estimatedInputTokens,
        estimatedOutputTokens = estimatedOutputTokens,
        estimatedCostUsd = estimatedCostUsd?.toString(),
        selectedConversationCount = selectedConversationCount,
        totalConversationCount = totalConversationCount,
    )
