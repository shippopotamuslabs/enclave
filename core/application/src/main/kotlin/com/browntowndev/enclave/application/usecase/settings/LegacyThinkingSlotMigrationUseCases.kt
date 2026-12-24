package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.SetByokModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.config.SetLocalModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject

/**
 * Outcome of one legacy-THINKING capture run (ENC-659).
 */
enum class LegacyThinkingSlotMigrationOutcome {
    /** No THINKING assignment existed; nothing to do. */
    NoThinkingRow,

    /** THINKING assignment was captured into its enabled set and deleted. */
    CapturedAndDeleted,

    /**
     * THINKING assignment existed but carried no resolvable target, so the
     * row was left in place for the next launch to retry.
     */
    NoTargetLeftInPlace,
}

/**
 * Copies one legacy THINKING assignment target into that source's
 * Enabled Models set (ENC-659, slot collapse phase 1).
 *
 * Source dispatch:
 * - Provided catalog id -> Provided set-enabled(true).
 * - API config id -> BYOK set-enabled(true) only when the credential
 *   provider is OpenRouter. Non-OpenRouter BYOK models stay always-enabled,
 *   so they need no capture. A config or credential that no longer resolves
 *   is treated the same way (nothing to enable).
 * - Local config id -> Local set-enabled(true).
 * - TTS / media / live-voice targets have no enabled set; capture is a
 *   no-op for them.
 *
 * Shared by the startup migration ([MigrateLegacyThinkingSlotUseCase]) and
 * the Firestore sync handler's legacy-THINKING tolerance path, so both
 * apply the same source rules.
 *
 * Returns true when the target was captured (or needed no capture). An
 * `InvalidModelId` outcome from any set-enabled use case returns false
 * (m-2): the caller must treat that as a capture failure and leave the
 * THINKING row in place for a later retry instead of clearing it.
 */
class CaptureLegacyThinkingTargetUseCase
    @Inject
    constructor(
        private val setModelEnabled: SetModelEnabledUseCase,
        private val setByokModelEnabled: SetByokModelEnabledUseCase,
        private val setLocalModelEnabled: SetLocalModelEnabledUseCase,
        private val apiModelPort: ApiModelPort,
    ) {
        suspend operator fun invoke(target: DefaultModelTarget): Boolean =
            when (target) {
                is DefaultModelTarget.Provided ->
                    setModelEnabled(target.catalogId, enabled = true) != SetEnabledModelOutcome.InvalidModelId
                is DefaultModelTarget.Api -> {
                    if (isOpenRouterConfig(target)) {
                        setByokModelEnabled(target.configId.value, enabled = true) !=
                            SetByokModelEnabledOutcome.InvalidModelId
                    } else {
                        true
                    }
                }
                is DefaultModelTarget.Local ->
                    setLocalModelEnabled(target.configId.value, enabled = true) !=
                        SetLocalModelEnabledOutcome.InvalidModelId
                is DefaultModelTarget.Tts,
                is DefaultModelTarget.Media,
                is DefaultModelTarget.LiveVoice,
                -> true
            }

        private suspend fun isOpenRouterConfig(target: DefaultModelTarget.Api): Boolean {
            val configuration = apiModelPort.getConfigurationById(target.configId) ?: return false
            val credentials = apiModelPort.getCredentialsById(configuration.apiCredentialsId) ?: return false
            return credentials.provider == ApiProvider.OPENROUTER
        }
    }

/**
 * One-time, idempotent startup migration for the legacy THINKING slot
 * (ENC-659): captures the THINKING assignment into its source's enabled
 * set via [CaptureLegacyThinkingTargetUseCase], then deletes the THINKING
 * row through the normal clear path so sync soft-deletes its document.
 *
 * A second run finds no THINKING row and does nothing. If capture throws
 * or reports an invalid target id (m-2), the clear never runs, so the row
 * stays in place and the next launch retries. Callers must contain
 * failures so startup never crashes.
 */
class MigrateLegacyThinkingSlotUseCase
    @Inject
    constructor(
        private val defaultModelPort: DefaultModelPort,
        private val captureLegacyThinkingTarget: CaptureLegacyThinkingTargetUseCase,
    ) {
        suspend operator fun invoke(): LegacyThinkingSlotMigrationOutcome {
            val assignment =
                defaultModelPort.getDefault(ModelType.THINKING)
                    ?: return LegacyThinkingSlotMigrationOutcome.NoThinkingRow
            val target =
                assignment.target ?: return LegacyThinkingSlotMigrationOutcome.NoTargetLeftInPlace
            if (!captureLegacyThinkingTarget(target)) {
                return LegacyThinkingSlotMigrationOutcome.NoTargetLeftInPlace
            }
            defaultModelPort.clearDefault(ModelType.THINKING)
            return LegacyThinkingSlotMigrationOutcome.CapturedAndDeleted
        }
    }
