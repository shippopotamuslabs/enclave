package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode

/** [ResolveOnboardingFlowModeUseCase] fake (ENC-28). Returns [mode] verbatim. */
class FakeResolveOnboardingFlowModeUseCase(
    var mode: OnboardingFlowMode = OnboardingFlowMode.FULL,
) : ResolveOnboardingFlowModeUseCase {
    override suspend fun invoke(): OnboardingFlowMode = mode
}
