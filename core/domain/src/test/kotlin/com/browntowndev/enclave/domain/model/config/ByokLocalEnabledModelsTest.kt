package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class ByokLocalEnabledModelsTest {
    @Test
    fun `byok unseeded admits every config and enables fallback ids`() {
        val state = ByokEnabledModelsState()

        assertTrue(state.admitsAssignment("cfg-1"))
        assertTrue(state.isEnabled("cfg-1", fallbackConfigIds = setOf("cfg-1", "cfg-2")))
        assertEquals(setOf("cfg-1"), state.effectiveEnabledIds(setOf("cfg-1")))
    }

    @Test
    fun `byok disable while unseeded seeds with visible baseline minus config`() {
        val updated =
            ByokEnabledModelsState().withConfigEnabled(
                configId = "cfg-1",
                enabled = false,
                unseededBaselineIds = setOf(" cfg-1 ", "cfg-2", " "),
            )

        assertEquals(
            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-2"), isSeeded = true),
            updated,
        )
        assertFalse(updated.admitsAssignment("cfg-1"))
        assertTrue(updated.admitsAssignment("cfg-2"))
    }

    @Test
    fun `byok enable while unseeded seeds with all visible ids plus config`() {
        val updated =
            ByokEnabledModelsState().withConfigEnabled(
                configId = "cfg-3",
                enabled = true,
                unseededBaselineIds = setOf("cfg-1", "cfg-2"),
            )

        assertEquals(setOf("cfg-1", "cfg-2", "cfg-3"), updated.enabledConfigIds)
        assertTrue(updated.isSeeded)
    }

    @Test
    fun `byok seeded membership is authoritative and baseline is ignored`() {
        val seeded = ByokEnabledModelsState(enabledConfigIds = setOf("cfg-1"), isSeeded = true)

        val updated =
            seeded.withConfigEnabled(
                configId = "cfg-2",
                enabled = true,
                unseededBaselineIds = setOf("cfg-9"),
            )

        assertEquals(setOf("cfg-1", "cfg-2"), updated.enabledConfigIds)
        assertFalse(seeded.admitsAssignment("cfg-2"))
    }

    @Test
    fun `byok blank and untrimmed config ids are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            ByokEnabledModelsState().withConfigEnabled("   ", enabled = true)
        }
        assertFailsWith<IllegalArgumentException> {
            ByokEnabledModelsState().withConfigEnabled(" cfg-1 ", enabled = true)
        }
        assertFailsWith<IllegalArgumentException> {
            ByokEnabledModelsState(enabledConfigIds = setOf(" "), isSeeded = true)
        }
    }

    @Test
    fun `byok fromRaw trims drops blanks and default state is the cleared state`() {
        assertEquals(
            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-1"), isSeeded = true),
            ByokEnabledModelsState.fromRaw(listOf(" cfg-1 ", "", "cfg-1"), isSeeded = true),
        )
    }

    @Test
    fun `local unseeded admits every config and disable seeds from baseline`() {
        val state = LocalEnabledModelsState()

        assertTrue(state.admitsAssignment("loc-1"))
        val updated =
            state.withConfigEnabled(
                configId = "loc-1",
                enabled = false,
                unseededBaselineIds = setOf("loc-1", "loc-2"),
            )

        assertEquals(LocalEnabledModelsState(enabledConfigIds = setOf("loc-2"), isSeeded = true), updated)
        assertFalse(updated.isEnabled("loc-1", fallbackConfigIds = setOf("loc-1")))
    }

    @Test
    fun `local enable while unseeded seeds with all visible ids`() {
        val updated =
            LocalEnabledModelsState().withConfigEnabled(
                configId = "loc-1",
                enabled = true,
                unseededBaselineIds = setOf("loc-2"),
            )

        assertEquals(setOf("loc-1", "loc-2"), updated.enabledConfigIds)
    }

    @Test
    fun `local blank ids are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            LocalEnabledModelsState().withConfigEnabled("", enabled = false)
        }
        assertFailsWith<IllegalArgumentException> {
            LocalEnabledModelsState(enabledConfigIds = setOf(" loc-1 "), isSeeded = true)
        }
    }

    @Test
    fun `byok policy returns only slots assigned to the api config`() {
        val assignments =
            listOf(
                DefaultModelAssignment.fromTarget(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-1"))),
                DefaultModelAssignment.fromTarget(ModelType.DEFAULT, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-1"))),
                DefaultModelAssignment.fromTarget(ModelType.FINAL_SYNTHESIS, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-2"))),
                DefaultModelAssignment.fromTarget(ModelType.DRAFT_ONE, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1"))),
            )

        assertEquals(setOf(ModelType.MAIN, ModelType.DEFAULT), ByokEnabledModelsPolicy.activeApiSlotsForModel(" cfg-1 ", assignments))
        assertEquals(emptySet<ModelType>(), ByokEnabledModelsPolicy.activeApiSlotsForModel("  ", assignments))
        assertEquals(setOf("cfg-1", "cfg-2"), ByokEnabledModelsPolicy.assignedApiConfigIds(assignments))
    }

    @Test
    fun `local policy returns only slots assigned to the local config`() {
        val assignments =
            listOf(
                DefaultModelAssignment.fromTarget(ModelType.DEFAULT, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1"))),
                DefaultModelAssignment.fromTarget(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-1"))),
            )

        assertEquals(setOf(ModelType.DEFAULT), LocalEnabledModelsPolicy.activeLocalSlotsForModel("loc-1", assignments))
        assertEquals(setOf("loc-1"), LocalEnabledModelsPolicy.assignedLocalConfigIds(assignments))
    }
}
