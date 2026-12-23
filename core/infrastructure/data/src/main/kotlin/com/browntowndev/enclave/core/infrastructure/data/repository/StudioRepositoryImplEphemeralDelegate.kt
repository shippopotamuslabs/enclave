package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import kotlinx.coroutines.flow.MutableStateFlow

internal class StudioRepositoryImplEphemeralDelegate {
    val ephemeralMedia = MutableStateFlow<List<StudioMediaAsset>>(emptyList())

    suspend fun addEphemeralMedia(asset: StudioMediaAsset) {
        if (ephemeralMedia.value.any { it.id == asset.id }) return
        ephemeralMedia.value = ephemeralMedia.value + asset
    }

    suspend fun updateEphemeralMedia(asset: StudioMediaAsset) {
        ephemeralMedia.value = ephemeralMedia.value.map { if (it.id == asset.id) asset else it }
    }

    suspend fun removeEphemeralMedia(id: String) {
        ephemeralMedia.value = ephemeralMedia.value.filter { it.id != id }
    }
}
