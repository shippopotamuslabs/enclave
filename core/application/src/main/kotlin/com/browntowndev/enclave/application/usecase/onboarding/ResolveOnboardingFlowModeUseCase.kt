package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Detects whether onboarding should show the full wizard or a shortened path for
 * users who already have model configuration from cloud sync.
 *
 * RESTORED requires both restorable configuration (API credentials or a
 * synced text slot) and an entitled verdict (ENC-1452). "Entitled at
 * resolution" waits for the first settled entitlement verdict via
 * [ObserveEntitlementStateUseCase.firstSettled]: an already-settled flow
 * returns immediately, while Checking suspends until the port lands a
 * verdict. The wait is bounded by [ENTITLEMENT_SETTLE_TIMEOUT_MS];
 * on timeout the resolution falls back to FULL. Error, SignedOut, and
 * NotEntitled verdicts also resolve FULL. Users with no restorable
 * configuration resolve FULL without waiting for a verdict.
 */
// Mirrors ChatInferenceSearchResolver's settle bound (ENC-1452).
internal const val ENTITLEMENT_SETTLE_TIMEOUT_MS = 10_000L

interface ResolveOnboardingFlowModeUseCase {
    suspend operator fun invoke(): OnboardingFlowMode
}

class ResolveOnboardingFlowModeUseCaseImpl
    @Inject
    constructor(
        private val apiModelRepository: ApiModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
    ) : ResolveOnboardingFlowModeUseCase {
        override suspend fun invoke(): OnboardingFlowMode {
            if (!hasRestorableConfiguration()) {
                return OnboardingFlowMode.FULL
            }
            // Bounded settle wait (ENC-1452): an unsettled verdict at
            // timeout resolves FULL rather than parking the wizard.
            // Outer cancellation still propagates.
            val verdict =
                withTimeoutOrNull(ENTITLEMENT_SETTLE_TIMEOUT_MS) {
                    observeEntitlementStateUseCase.firstSettled()
                }
            return if (verdict is EntitlementState.Entitled) {
                OnboardingFlowMode.RESTORED
            } else {
                OnboardingFlowMode.FULL
            }
        }

        private suspend fun hasRestorableConfiguration(): Boolean =
            apiModelRepository.getAllCredentials().isNotEmpty() ||
                TEXT_SLOTS.any { slot ->
                    activeModelProvider.getActiveConfiguration(slot) != null
                }

        private companion object {
            /** The five text-model slots checked for synced configuration (VISION excluded). */
            val TEXT_SLOTS: List<ModelType> =
                listOf(
                    ModelType.MAIN,
                    ModelType.DEFAULT,
                    ModelType.DRAFT_ONE,
                    ModelType.DRAFT_TWO,
                    ModelType.FINAL_SYNTHESIS,
                )
        }
    }
