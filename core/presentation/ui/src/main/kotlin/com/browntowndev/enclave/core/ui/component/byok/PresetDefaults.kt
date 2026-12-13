package com.browntowndev.enclave.core.ui.component.byok

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi

fun freshApiPresetDraft(provider: ApiProviderUi): ApiModelConfigUi =
    ApiModelConfigUi(
        temperature = provider.defaultPresetTemperature,
        isFreshPreset = true,
    )

fun ApiModelConfigUi.applyProviderPresetDefaultsIfFresh(provider: ApiProviderUi): ApiModelConfigUi {
    if (!isFreshPreset) return this
    val recommendedTemperature = provider.defaultPresetTemperature
    val updated =
        if (temperature == ApiProviderUi.GENERIC_PRESET_TEMPERATURE && temperature != recommendedTemperature) {
            copy(temperature = recommendedTemperature)
        } else {
            this
        }
    return updated.copy(isFreshPreset = false)
}
