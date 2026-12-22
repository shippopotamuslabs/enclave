package com.browntowndev.enclave.application.usecase.media.test

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow

/**
 * Delegating wrapper over the canonical [FakeDefaultModelPort] that records
 * every [getDefault] call by [ModelType] so MD01 tests can assert that the
 * default-slot path is never reached when an override is set. Storage lives
 * in the canonical fake only (ENC-1152 consolidation).
 */
class FakeDefaultModelRepositoryWithCalls : DefaultModelPort {
    private val delegate = FakeDefaultModelPort()
    val getDefaultCalls: MutableSet<ModelType> = mutableSetOf()

    override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? {
        getDefaultCalls.add(modelType)
        return delegate.getDefault(modelType)
    }

    override fun observeDefaults(): Flow<List<DefaultModelAssignment>> = delegate.observeDefaults()

    override suspend fun setDefault(
        modelType: ModelType,
        target: DefaultModelTarget,
    ) {
        delegate.setDefault(modelType, target)
    }

    override suspend fun clearDefault(modelType: ModelType) {
        delegate.clearDefault(modelType)
    }

    fun seed(defaults: List<DefaultModelAssignment>) {
        delegate.emitDefaults(defaults)
    }
}
