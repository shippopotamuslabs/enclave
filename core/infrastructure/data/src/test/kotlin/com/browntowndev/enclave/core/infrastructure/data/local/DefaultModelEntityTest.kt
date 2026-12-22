package com.browntowndev.enclave.core.infrastructure.data.local

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DefaultModelEntityTest {
    @Test
    fun `both FKs null throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            DefaultModelEntity(modelType = ModelType.MAIN, localConfigId = null, apiConfigId = null)
        }
    }

    @Test
    fun `provided assignment with catalog id and no FKs is valid`() {
        val entity =
            DefaultModelEntity(
                modelType = ModelType.MAIN,
                source = ModelSource.PROVIDED,
                providedModelId = "provided-catalog-model-1",
            )
        assertEquals(ModelSource.PROVIDED, entity.source)
        assertEquals("provided-catalog-model-1", entity.providedModelId)
        assertNull(entity.localConfigId)
        assertNull(entity.apiConfigId)
    }

    @Test
    fun `provided assignment with a config FK throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            DefaultModelEntity(
                modelType = ModelType.MAIN,
                apiConfigId = ApiModelConfigurationId("3"),
                source = ModelSource.PROVIDED,
                providedModelId = "provided-catalog-model-1",
            )
        }
    }

    @Test
    fun `provided assignment without catalog id throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            DefaultModelEntity(
                modelType = ModelType.MAIN,
                source = ModelSource.PROVIDED,
                providedModelId = null,
            )
        }
    }

    @Test
    fun `providedModelId without PROVIDED source throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            DefaultModelEntity(
                modelType = ModelType.MAIN,
                localConfigId = LocalModelConfigurationId("5"),
                providedModelId = "provided-catalog-model-1",
            )
        }
    }

    @Test
    fun `both FKs non-null throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            DefaultModelEntity(
                modelType = ModelType.MAIN,
                localConfigId = LocalModelConfigurationId("5"),
                apiConfigId = ApiModelConfigurationId("3"),
            )
        }
    }
}
