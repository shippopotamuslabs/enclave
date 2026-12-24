package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatModelSourceUi

/**
 * Header source badge for the selected mode (ENC-593), mirrored on
 * `resolveModelNameForMode` so badge and name always describe the same
 * model: the DEFAULT slot source drives FAST/THINKING (ENC-654), the
 * coordinator override kind drives OTHER. Council shows no single model
 * name in the header (up to 4 seats fan out), so it carries no badge —
 * the FINAL seat source is not shown because no final name is shown.
 * DecryptFailed and empty names yield null: the decrypt copy is not a
 * model name a badge could describe.
 */
internal fun resolveSourceForMode(
    mode: ChatModeUi,
    modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
    selectedModelOverride: ChatModelOverride?,
): ChatModelSourceUi? =
    when (mode) {
        ChatModeUi.FAST, ChatModeUi.THINKING ->
            (modelDisplayNames[ModelType.DEFAULT] as? ModelDisplayNameResult.Resolved)
                ?.takeIf { resolved -> resolved.name.isNotEmpty() }
                ?.source
                ?.toUi()

        ChatModeUi.COUNCIL -> null
        ChatModeUi.OTHER -> selectedModelOverride?.takeIf { it.displayName.isNotBlank() }?.toSourceUi()
    }

internal fun ModelSource.toUi(): ChatModelSourceUi =
    when (this) {
        ModelSource.ON_DEVICE -> ChatModelSourceUi.LOCAL
        ModelSource.API -> ChatModelSourceUi.BYOK
        ModelSource.PROVIDED -> ChatModelSourceUi.ENCLAVE_CLOUD
    }

internal fun ChatModelOverride.toSourceUi(): ChatModelSourceUi =
    when (this) {
        is ChatModelOverride.Local -> ChatModelSourceUi.LOCAL
        is ChatModelOverride.Api -> ChatModelSourceUi.BYOK
        is ChatModelOverride.Provided -> ChatModelSourceUi.ENCLAVE_CLOUD
    }
