package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelAssignmentView
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.config.firstNonBlankModelId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

internal class DefaultModelRepositoryImplViewDelegate(
    private val viewDisplayDelegate: DefaultModelRepositoryImplViewDisplayDelegate,
) {
    /**
     * The assignment kind for view names, resolved once per view. The
     * per-field helpers below dispatch on this kind rather than each
     * repeating the five-way null checks (which pushed the combined
     * function over the cyclomatic threshold); decryption still happens
     * uniformly in [decryptRefOrNull], and the local display name stays
     * raw.
     */
    internal enum class ViewKind {
        LOCAL,
        API,
        TTS,
        MEDIA,
        LIVE_VOICE,
        UNKNOWN,
    }

    // ENC-1311: decode the Provided TTS stored encoding (PROVIDED source
    // with the synthetic catalog id) back to the synthetic provider id,
    // mirroring DefaultModelRepositoryImplDelegate.resolveAssignment.
    internal fun DefaultModelAssignmentView.isProvidedTtsAssignment(): Boolean =
        modelType == ModelType.TTS &&
            source == ModelSource.PROVIDED &&
            providedModelId == ProvidedTtsAsset.ID.value

    fun toDomain(view: DefaultModelAssignmentView): DefaultModelAssignment {
        val refs = viewKindRefs(view)
        return DefaultModelAssignment(
            modelType = view.modelType,
            localConfigId = view.localConfigId,
            apiConfigId = view.apiConfigId,
            ttsProviderId =
                view.ttsProviderId
                    ?: ProvidedTtsAsset.ID.takeIf { view.isProvidedTtsAssignment() },
            mediaProviderId = view.mediaProviderId,
            liveVoiceProviderId = view.liveVoiceProviderId,
            displayName = viewDisplayDelegate.resolveViewDisplayName(refs),
            presetName = viewDisplayDelegate.resolveViewPresetName(refs),
            modelId = resolveViewModelId(view),
            source = view.source,
            providedModelId = view.providedModelId,
            providerName = viewDisplayDelegate.resolveViewProviderName(refs),
        )
    }

    fun resolveViewModelId(view: DefaultModelAssignmentView): String? = firstNonBlankModelId(view.apiModelId, view.providedModelId)

    fun viewKind(view: DefaultModelAssignmentView): ViewKind =
        when {
            view.localConfigId != null -> ViewKind.LOCAL
            view.apiConfigId != null -> ViewKind.API
            view.ttsProviderId != null -> ViewKind.TTS
            view.mediaProviderId != null -> ViewKind.MEDIA
            view.liveVoiceProviderId != null -> ViewKind.LIVE_VOICE
            else -> ViewKind.UNKNOWN
        }

    fun viewKindRefs(view: DefaultModelAssignmentView): ViewKindRefs {
        val kind = viewKind(view)
        return ViewKindRefs(
            displayNameRef = displayNameRefFor(view, kind),
            displayNameRaw = if (kind == ViewKind.LOCAL) view.localAssetName else null,
            presetNameRef = presetNameRefFor(view, kind),
            providerName = providerNameFor(view, kind),
        )
    }

    fun displayNameRefFor(
        view: DefaultModelAssignmentView,
        kind: ViewKind,
    ): ViewFieldRef? =
        when (kind) {
            ViewKind.LOCAL, ViewKind.UNKNOWN -> null
            ViewKind.API ->
                viewFieldRef(
                    stored = view.apiAssetName,
                    owner = "ApiCredentialsEntity",
                    field = "displayName",
                    entityId = view.apiCredentialsId?.value,
                )
            ViewKind.TTS ->
                viewFieldRef(
                    stored = view.ttsAssetName,
                    owner = "TtsProviderEntity",
                    field = "displayName",
                    entityId = view.ttsProviderId?.value,
                )
            ViewKind.MEDIA ->
                viewFieldRef(
                    stored = view.mediaAssetName,
                    owner = "MediaProviderEntity",
                    field = "displayName",
                    entityId = view.mediaProviderId?.value,
                )
            ViewKind.LIVE_VOICE ->
                viewFieldRef(
                    stored = view.liveVoiceAssetName,
                    owner = "LiveVoiceProviderEntity",
                    field = "displayName",
                    entityId = view.liveVoiceProviderId?.value,
                )
        }

    fun presetNameRefFor(
        view: DefaultModelAssignmentView,
        kind: ViewKind,
    ): ViewFieldRef? =
        when (kind) {
            ViewKind.UNKNOWN -> null
            ViewKind.LOCAL ->
                viewFieldRef(
                    stored = view.localPresetName,
                    owner = "LocalModelConfigurationEntity",
                    field = "displayName",
                    entityId = view.localConfigId?.value,
                )
            ViewKind.API ->
                viewFieldRef(
                    stored = view.apiPresetName,
                    owner = "ApiModelConfigurationEntity",
                    field = "displayName",
                    entityId = view.apiConfigId?.value,
                )
            ViewKind.TTS ->
                viewFieldRef(
                    stored = view.ttsVoiceName,
                    owner = "TtsProviderEntity",
                    field = "voiceName",
                    entityId = view.ttsProviderId?.value,
                )
            ViewKind.MEDIA ->
                viewFieldRef(
                    stored = view.mediaModelName,
                    owner = "MediaProviderEntity",
                    field = "modelName",
                    entityId = view.mediaProviderId?.value,
                )
            ViewKind.LIVE_VOICE ->
                viewFieldRef(
                    stored = view.liveVoiceVoiceName,
                    owner = "LiveVoiceProviderEntity",
                    field = "voiceName",
                    entityId = view.liveVoiceProviderId?.value,
                )
        }

    fun providerNameFor(
        view: DefaultModelAssignmentView,
        kind: ViewKind,
    ): String? =
        when (kind) {
            ViewKind.LOCAL -> "Local"
            ViewKind.API -> view.apiProviderName?.displayName
            ViewKind.TTS -> view.ttsProviderName?.displayName
            ViewKind.MEDIA -> view.mediaProviderName?.displayName
            ViewKind.LIVE_VOICE -> view.liveVoiceProviderName?.displayName
            ViewKind.UNKNOWN -> null
        }

    fun viewFieldRef(
        stored: String?,
        owner: String,
        field: String,
        entityId: String?,
    ): ViewFieldRef? =
        stored?.let { storedValue ->
            entityId?.let { idValue ->
                ViewFieldRef(
                    stored = storedValue,
                    owner = owner,
                    field = field,
                    entityId = idValue,
                )
            }
        }
}
