package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft

fun OnboardingFlowMode.toUi(): OnboardingFlowModeUi =
    when (this) {
        OnboardingFlowMode.FULL -> OnboardingFlowModeUi.FULL
        OnboardingFlowMode.RESTORED -> OnboardingFlowModeUi.RESTORED
    }

fun OnboardingFlowModeUi.toDomain(): OnboardingFlowMode =
    when (this) {
        OnboardingFlowModeUi.FULL -> OnboardingFlowMode.FULL
        OnboardingFlowModeUi.RESTORED -> OnboardingFlowMode.RESTORED
    }

fun MediaCapability.toUi(): MediaTypeUi = MediaTypeUi.valueOf(name)

fun MediaTypeUi.toDomain(): MediaCapability = MediaCapability.valueOf(name)

fun TtsProviderDraft.toUi(): TtsProviderDraftUi =
    TtsProviderDraftUi(
        id = id.value,
        displayName = displayName,
        provider = provider.toAssignmentUi(),
        voiceName = voiceName,
        modelName = modelName,
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        apiKey = apiKey,
        sourceCredentialAlias = sourceCredentialAlias,
    )

fun TtsProviderDraftUi.toDomain(): TtsProviderDraft =
    TtsProviderDraft(
        id = TtsProviderId(id),
        displayName = displayName,
        provider = provider.toDomain(),
        voiceName = voiceName,
        modelName = modelName,
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        apiKey = apiKey,
        sourceCredentialAlias = sourceCredentialAlias,
    )
