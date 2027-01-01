package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import javax.inject.Inject

/**
 * Detects whether onboarding should show the full wizard or a shortened path for
 * users who already have model configuration from cloud sync.
 */
interface ResolveOnboardingFlowModeUseCase {
    suspend operator fun invoke(): OnboardingFlowMode
}

class ResolveOnboardingFlowModeUseCaseImpl
    @Inject
    constructor(
        private val apiModelRepository: ApiModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
    ) : ResolveOnboardingFlowModeUseCase {
        override suspend fun invoke(): OnboardingFlowMode {
            if (apiModelRepository.getAllCredentials().isNotEmpty()) {
                return OnboardingFlowMode.RESTORED
            }
            val hasSyncedSlotConfiguration =
                TEXT_SLOTS.any { slot ->
                    activeModelProvider.getActiveConfiguration(slot) != null
                }
            return if (hasSyncedSlotConfiguration) {
                OnboardingFlowMode.RESTORED
            } else {
                OnboardingFlowMode.FULL
            }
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
