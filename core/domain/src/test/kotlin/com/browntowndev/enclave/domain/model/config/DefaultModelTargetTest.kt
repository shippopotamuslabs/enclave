package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class DefaultModelTargetTest {
    @Test
    fun `Provided rejects blank catalog id by construction`() {
        assertThrows(IllegalArgumentException::class.java) { DefaultModelTarget.Provided(" ") }
        assertThrows(IllegalArgumentException::class.java) { DefaultModelTarget.Provided("") }
    }

    @Test
    fun `fromTarget and target round-trip every variant`() {
        val local = DefaultModelTarget.Local(LocalModelConfigurationId("l1"))
        val api = DefaultModelTarget.Api(ApiModelConfigurationId("a1"))
        val provided = DefaultModelTarget.Provided("catalog-1")

        assertEquals(local, DefaultModelAssignment.fromTarget(ModelType.MAIN, local).target)
        assertEquals(api, DefaultModelAssignment.fromTarget(ModelType.MAIN, api).target)

        val providedAssignment = DefaultModelAssignment.fromTarget(ModelType.MAIN, provided)
        assertEquals(provided, providedAssignment.target)
        assertEquals(ModelSource.PROVIDED, providedAssignment.source)
        assertEquals("catalog-1", providedAssignment.providedModelId)
        assertEquals("catalog-1", providedAssignment.effectiveModelId)
    }

    @Test
    fun `effectiveModelId prefers api model id and falls back to provided id`() {
        val both =
            DefaultModelAssignment(
                modelType = ModelType.MAIN,
                source = ModelSource.PROVIDED,
                providedModelId = "catalog-1",
                modelId = "api-model-1",
            )
        assertEquals("api-model-1", both.effectiveModelId)
        assertEquals("catalog-1", firstNonBlankModelId(" ", "catalog-1"))
        assertEquals("api-model-1", firstNonBlankModelId("api-model-1", "catalog-1"))
        assertNull(firstNonBlankModelId(null, " "))
    }

    @Test
    fun `resolveDefaultModelTarget requires exactly one target`() {
        assertEquals(
            DefaultModelTarget.Local(LocalModelConfigurationId("l1")),
            resolveDefaultModelTarget(LegacyDefaultModelTargetIds(localConfigId = LocalModelConfigurationId("l1"))),
        )
        assertEquals(
            DefaultModelTarget.Provided("catalog-1"),
            resolveDefaultModelTarget(LegacyDefaultModelTargetIds(providedModelId = "catalog-1")),
        )
        assertThrows(IllegalArgumentException::class.java) { resolveDefaultModelTarget(LegacyDefaultModelTargetIds()) }
        assertThrows(IllegalArgumentException::class.java) {
            resolveDefaultModelTarget(
                LegacyDefaultModelTargetIds(
                    localConfigId = LocalModelConfigurationId("l1"),
                    apiConfigId = ApiModelConfigurationId("a1"),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            resolveDefaultModelTarget(LegacyDefaultModelTargetIds(providedModelId = " "))
        }
    }
}
