package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode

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
