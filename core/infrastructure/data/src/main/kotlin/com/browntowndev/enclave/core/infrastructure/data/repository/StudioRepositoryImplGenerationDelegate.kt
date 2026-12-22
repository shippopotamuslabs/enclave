package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class StudioRepositoryImplGenerationDelegate(
    private val activeGenerationPersistence: ActiveStudioGenerationPersistence,
    private val repositoryScope: CoroutineScope,
) {
    val generationError = MutableStateFlow<String?>(null)

    val generationProgress = MutableStateFlow<ImageGenerationProgress?>(null)

    val activeGeneration = MutableStateFlow<ActiveStudioGeneration?>(null)

    suspend fun reportGenerationError(message: String?) {
        generationError.value = message
    }

    suspend fun clearGenerationError() {
        generationError.value = null
    }

    fun reportGenerationProgress(progress: ImageGenerationProgress?) {
        generationProgress.update { progress }
    }

    fun clearGenerationProgress() {
        generationProgress.update { null }
    }

    @Synchronized
    fun reportActiveGeneration(generation: ActiveStudioGeneration): Boolean {
        if (activeGeneration.value != null) {
            return false
        }
        activeGeneration.update { generation }
        repositoryScope.launch {
            activeGenerationPersistence.persist(generation)
        }
        return true
    }

    @Synchronized
    fun hasActiveGeneration(): Boolean = activeGeneration.value != null

    @Synchronized
    fun clearActiveGeneration() {
        activeGeneration.update { null }
        repositoryScope.launch {
            activeGenerationPersistence.clear()
        }
    }

    @Synchronized
    fun clearActiveGenerationIfOwned(generationId: String): Boolean {
        if (activeGeneration.value?.id != generationId) {
            return false
        }
        clearActiveGeneration()
        return true
    }

    @Synchronized
    fun clearGenerationProgressIfOwned(generationId: String): Boolean {
        if (activeGeneration.value?.id != generationId) {
            return false
        }
        clearGenerationProgress()
        return true
    }

    suspend fun reconcilePersistedActiveGeneration() {
        if (activeGenerationPersistence.load() == null || activeGeneration.value != null) {
            return
        }
        // Stale claims are expected after process death or an intentional session reset.
        // Clear them quietly; there is no in-process generation to resume.
        activeGenerationPersistence.clear()
    }
}
