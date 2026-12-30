package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ModelType

interface BulkAssignApiProviderUseCase {
    /**
     * Saves [credentials] + [apiKey] via [SaveByokCredentialUseCase], persists [presetDraft]
     * as a new [com.browntowndev.enclave.domain.model.config.ApiModelConfiguration] built with
     * the canonical draft conversion ([com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration],
     * gate-and-pin routing for [credentials]' provider), then calls [SetDefaultModelUseCase]
     * for every slot in [targetSlots] pointing to the same configuration ID.
     *
     * Callers supply neither a credentials id nor a configuration id: any id on [presetDraft]
     * is cleared to force a create, and the persisted credentials id is assigned inside the
     * implementation after the credentials save. Adapting callers (e.g. stacked onboarding
     * work) should construct an [ApiPresetDraft] with the desired model/display fields only.
     *
     * Returns the persisted [ApiCredentialsId] on success.
     */
    suspend operator fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        presetDraft: ApiPresetDraft,
        targetSlots: List<ModelType> = TEXT_SLOTS,
    ): Result<ApiCredentialsId>

    companion object {
        /** The five text-model slots that onboarding wires by default (VISION excluded). */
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
