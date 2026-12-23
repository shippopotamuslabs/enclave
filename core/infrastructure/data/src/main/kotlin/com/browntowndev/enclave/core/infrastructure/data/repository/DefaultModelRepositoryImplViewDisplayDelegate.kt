package com.browntowndev.enclave.core.infrastructure.data.repository

internal class DefaultModelRepositoryImplViewDisplayDelegate(private val delegate: DefaultModelRepositoryImplDelegate) {
    fun decryptRefOrNull(ref: ViewFieldRef?): String? =
        ref?.let {
            delegate.decryptFieldOrNull(
                stored = it.stored,
                owner = it.owner,
                field = it.field,
                entityId = it.entityId,
            )
        }

    fun resolveViewDisplayName(refs: ViewKindRefs): String? =
        decryptRefOrNull(refs.displayNameRef) ?: refs.displayNameRaw

    fun resolveViewPresetName(refs: ViewKindRefs): String? =
        decryptRefOrNull(refs.presetNameRef)

    fun resolveViewProviderName(refs: ViewKindRefs): String? =
        refs.providerName
}
