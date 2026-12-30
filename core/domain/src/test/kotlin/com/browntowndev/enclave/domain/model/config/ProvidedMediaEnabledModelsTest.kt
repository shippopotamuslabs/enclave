package com.browntowndev.enclave.domain.model.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class ProvidedMediaEnabledModelsTest {
    @Test
    fun `unseeded enables fallback catalog ids`() {
        val state = ProvidedMediaEnabledModelsState()

        assertTrue(state.isEnabled("fal-ai/flux/schnell", fallbackModelIds = setOf("fal-ai/flux/schnell")))
        assertEquals(setOf("fal-ai/flux/schnell"), state.effectiveEnabledIds(setOf("fal-ai/flux/schnell")))
    }

    @Test
    fun `disable while unseeded seeds with baseline minus model`() {
        val updated =
            ProvidedMediaEnabledModelsState().withModelEnabled(
                modelId = "fal-ai/flux/schnell",
                enabled = false,
                unseededBaselineIds = setOf(" fal-ai/flux/schnell ", "fal-ai/flux/dev", " "),
            )

        assertEquals(
            ProvidedMediaEnabledModelsState(enabledModelIds = setOf("fal-ai/flux/dev"), isSeeded = true),
            updated,
        )
        assertFalse(updated.isEnabled("fal-ai/flux/schnell"))
    }

    @Test
    fun `enable while unseeded seeds with baseline plus model`() {
        val updated =
            ProvidedMediaEnabledModelsState().withModelEnabled(
                modelId = "fal-ai/flux/dev",
                enabled = true,
                unseededBaselineIds = setOf("fal-ai/flux/schnell"),
            )

        assertEquals(setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"), updated.enabledModelIds)
        assertTrue(updated.isSeeded)
    }

    @Test
    fun `seeded membership is authoritative and baseline is ignored`() {
        val seeded = ProvidedMediaEnabledModelsState(enabledModelIds = setOf("fal-ai/flux/schnell"), isSeeded = true)

        val updated =
            seeded.withModelEnabled(
                modelId = "fal-ai/flux/dev",
                enabled = true,
                unseededBaselineIds = setOf("fal-ai/flux/other"),
            )

        assertEquals(setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"), updated.enabledModelIds)
    }

    @Test
    fun `blank or untrimmed model id is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            ProvidedMediaEnabledModelsState().withModelEnabled(modelId = " ", enabled = true)
        }
        assertFailsWith<IllegalArgumentException> {
            ProvidedMediaEnabledModelsState().withModelEnabled(modelId = " fal-ai/flux/dev", enabled = true)
        }
    }

    @Test
    fun `fromRaw normalizes ids`() {
        val state =
            ProvidedMediaEnabledModelsState.fromRaw(
                rawIds = listOf(" fal-ai/flux/dev ", "", "fal-ai/flux/dev"),
                isSeeded = true,
            )

        assertEquals(setOf("fal-ai/flux/dev"), state.enabledModelIds)
    }

    @Test
    fun `unseeded disabled override hides only that model and leaves others enabled`() {
        val fallback = setOf("fal-ai/a", "fal-ai/b")
        val disabled = ProvidedMediaEnabledModelsState().withModelDisabledOverride("fal-ai/a", disabled = true)

        assertFalse(disabled.isSeeded)
        assertFalse(disabled.isEnabled("fal-ai/a", fallback))
        assertTrue(disabled.isEnabled("fal-ai/b", fallback))
        assertEquals(setOf("fal-ai/b"), disabled.effectiveEnabledIds(fallback))

        val reenabled = disabled.withModelDisabledOverride("fal-ai/a", disabled = false)
        assertTrue(reenabled.isEnabled("fal-ai/a", fallback))
    }

    @Test
    fun `seeded state rejects non-empty disabledModelIds and fromRaw drops them`() {
        assertFailsWith<IllegalArgumentException> {
            ProvidedMediaEnabledModelsState(
                enabledModelIds = setOf("fal-ai/a"),
                isSeeded = true,
                disabledModelIds = setOf("fal-ai/b"),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ProvidedMediaEnabledModelsState(disabledModelIds = setOf(" fal-ai/b"))
        }
        val decoded =
            ProvidedMediaEnabledModelsState.fromRaw(
                rawIds = listOf("fal-ai/a"),
                isSeeded = true,
                rawDisabledIds = listOf("fal-ai/b"),
            )
        assertTrue(decoded.disabledModelIds.isEmpty())
    }
}
