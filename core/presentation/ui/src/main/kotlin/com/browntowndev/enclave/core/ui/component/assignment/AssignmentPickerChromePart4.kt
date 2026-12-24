package com.browntowndev.enclave.core.ui.component.assignment

internal fun ProvidedModelAssetUi.providedPickerBadges(): List<String> =
    capabilityBadges(isVision = isMultimodal, isReasoning = isReasoningCapable())

internal fun ApiModelAssetUi.apiPickerBadges(): List<String> =
    capabilityBadges(
        isVision = configurations.any { it.isMultimodal },
        isReasoning = configurations.any { it.isReasoningCapable() },
    )

internal fun LocalModelAssetUi.localPickerBadges(): List<String> =
    capabilityBadges(
        isVision = isMultimodal,
        isReasoning = configurations.any { it.isReasoningCapable() },
    )

internal fun ApiModelConfigUi.apiConfigPickerBadges(): List<String> =
    capabilityBadges(isVision = isMultimodal, isReasoning = isReasoningCapable())

internal fun LocalModelConfigUi.localConfigPickerBadges(): List<String> =
    capabilityBadges(isVision = false, isReasoning = isReasoningCapable())

/** Footer detail for a Provided row in the chat picker; null when no data exists. */
internal fun ProvidedModelAssetUi.pickerFooterDetail(): String? {
    val contextPart = if (contextLength > 0) "$contextLength context" else null
    val pricePart =
        if (promptUsdPerMillion > 0.0 || completionUsdPerMillion > 0.0) {
            "$promptUsdPerMillion/$completionUsdPerMillion per M"
        } else {
            null
        }
    return listOfNotNull(contextPart, pricePart).joinToString(" • ").takeIf { it.isNotBlank() }
}
