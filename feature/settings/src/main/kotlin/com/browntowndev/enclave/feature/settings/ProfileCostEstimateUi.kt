package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.profile.ProfileCostEstimate

@Immutable
data class ProfileCostEstimateUi(
    val estimatedInputTokens: Int,
    val estimatedOutputTokens: Int,
    val estimatedCostUsd: String?,
    val selectedConversationCount: Int,
    val totalConversationCount: Int,
)

internal fun ProfileCostEstimate.toUi(): ProfileCostEstimateUi =
    ProfileCostEstimateUi(
        estimatedInputTokens = estimatedInputTokens,
        estimatedOutputTokens = estimatedOutputTokens,
        estimatedCostUsd = estimatedCostUsd?.toString(),
        selectedConversationCount = selectedConversationCount,
        totalConversationCount = totalConversationCount,
    )
