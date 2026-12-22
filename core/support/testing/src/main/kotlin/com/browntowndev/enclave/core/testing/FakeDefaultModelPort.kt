package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The canonical in-memory [DefaultModelPort] fake (ENC-28, ENC-1152).
 *
 * This is the single shared implementation: module-local copies were
 * consolidated here because every port change otherwise had to be replayed
 * into each duplicate. Recording wrappers (e.g. failure injection) delegate
 * to this class instead of reimplementing storage.
 */
class FakeDefaultModelPort : DefaultModelPort {
    private val defaultsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())

    /** Replaces all defaults at once (drives observeDefaults emissions). */
    fun emitDefaults(assignments: List<DefaultModelAssignment>) {
        defaultsFlow.value = assignments
    }

    fun seed(assignment: DefaultModelAssignment) {
        defaultsFlow.update { current -> current.filterNot { it.modelType == assignment.modelType } + assignment }
    }

    /** Replaces all defaults at once; list form of [seed] for migrated call sites. */
    fun seed(assignments: List<DefaultModelAssignment>) {
        emitDefaults(assignments)
    }

    /** Every [ModelType] passed to [getDefault], in call order (ENC-28). */
    val getDefaultCalls = mutableListOf<ModelType>()

    override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? {
        getDefaultCalls += modelType
        return defaultsFlow.value.firstOrNull { it.modelType == modelType }
    }

    override fun observeDefaults(): Flow<List<DefaultModelAssignment>> = defaultsFlow.asStateFlow()

    override suspend fun setDefault(
        modelType: ModelType,
        target: DefaultModelTarget,
    ) {
        seed(DefaultModelAssignment.fromTarget(modelType, target))
    }

    override suspend fun clearDefault(modelType: ModelType) {
        defaultsFlow.update { current -> current.filterNot { it.modelType == modelType } }
    }
}
