package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class EnabledModelsStateTest {
    @Test
    fun `init rejects blank model id`() {
        assertFailsWith<IllegalArgumentException> {
            EnabledModelsState(enabledModelIds = setOf("   "), isSeeded = true)
        }
    }

    @Test
    fun `init rejects untrimmed model id`() {
        assertFailsWith<IllegalArgumentException> {
            EnabledModelsState(enabledModelIds = setOf(" openai/gpt-5 "), isSeeded = true)
        }
    }

    @Test
    fun `fromRaw trims drops blanks and deduplicates`() {
        val state =
            EnabledModelsState.fromRaw(
                rawIds = listOf(" openai/gpt-5 ", "", "   ", "anthropic/claude-sonnet-4.5", "openai/gpt-5"),
                isSeeded = true,
            )

        assertEquals(
            EnabledModelsState(
                enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                isSeeded = true,
            ),
            state,
        )
    }

    @Test
    fun `unseeded state returns fallback catalog ids`() {
        val state = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false)
        val fallback = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5")

        assertEquals(fallback, state.effectiveEnabledIds(fallback))
    }

    @Test
    fun `unseeded state checks trimmed membership against fallback`() {
        val state = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false)
        val fallback = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5")

        assertTrue(state.isEnabled(" openai/gpt-5 ", fallback))
        assertFalse(state.isEnabled("google/gemini-3-flash-preview", fallback))
        assertFalse(state.isEnabled("   ", fallback))
    }

    @Test
    fun `empty seeded state overrides fallback catalog ids`() {
        val fallback = setOf("openai/gpt-5")
        val emptySeeded = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true)

        assertEquals(emptySet<String>(), emptySeeded.effectiveEnabledIds(fallback))
        assertFalse(emptySeeded.isEnabled("openai/gpt-5", fallback))
    }

    @Test
    fun `populated seeded state overrides fallback catalog ids`() {
        val fallback = setOf("openai/gpt-5")
        val populatedSeeded = EnabledModelsState(enabledModelIds = setOf("google/gemini-3-flash-preview"), isSeeded = true)

        assertEquals(setOf("google/gemini-3-flash-preview"), populatedSeeded.effectiveEnabledIds(fallback))
        assertTrue(populatedSeeded.isEnabled("google/gemini-3-flash-preview", fallback))
        assertFalse(populatedSeeded.isEnabled("openai/gpt-5", fallback))
    }

    @Test
    fun `withModelEnabled adds id and marks state seeded`() {
        val updated = EnabledModelsState().withModelEnabled("openai/gpt-5", enabled = true)

        assertEquals(EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true), updated)
    }

    @Test
    fun `withModelEnabled removes id and keeps state seeded`() {
        val initial = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)

        val updated = initial.withModelEnabled("openai/gpt-5", enabled = false)

        assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), updated)
    }

    @Test
    fun `withModelEnabled applies unseeded baseline before disabling`() {
        val updated =
            EnabledModelsState().withModelEnabled(
                modelId = "openai/gpt-5",
                enabled = false,
                unseededBaselineIds = setOf(" openai/gpt-5 ", "anthropic/claude-sonnet-4.5"),
            )

        assertEquals(
            EnabledModelsState(enabledModelIds = setOf("anthropic/claude-sonnet-4.5"), isSeeded = true),
            updated,
        )
    }

    @Test
    fun `withModelEnabled applies unseeded baseline before enabling`() {
        val updated =
            EnabledModelsState().withModelEnabled(
                modelId = "openai/gpt-5",
                enabled = true,
                unseededBaselineIds = setOf("anthropic/claude-sonnet-4.5"),
            )

        assertEquals(
            EnabledModelsState(
                enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                isSeeded = true,
            ),
            updated,
        )
    }

    @Test
    fun `withModelEnabled ignores baseline when already seeded`() {
        val initial = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)

        val updated =
            initial.withModelEnabled(
                modelId = "anthropic/claude-sonnet-4.5",
                enabled = true,
                unseededBaselineIds = setOf("google/gemini-3-flash-preview"),
            )

        assertEquals(
            EnabledModelsState(
                enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                isSeeded = true,
            ),
            updated,
        )
    }

    @Test
    fun `admitsAssignment admits seeded enabled model`() {
        val state = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)

        assertTrue(state.admitsAssignment("openai/gpt-5"))
    }

    @Test
    fun `admitsAssignment rejects seeded disabled model`() {
        val state = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)

        assertFalse(state.admitsAssignment("anthropic/claude-sonnet-4.5"))
    }

    @Test
    fun `admitsAssignment admits any model while unseeded`() {
        val state = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false)

        assertTrue(state.admitsAssignment("anthropic/claude-sonnet-4.5"))
    }

    @Test
    fun `withModelEnabled rejects blank model id`() {
        assertFailsWith<IllegalArgumentException> {
            EnabledModelsState().withModelEnabled("   ", enabled = true)
        }
    }

    @Test
    fun `withModelEnabled rejects untrimmed model id`() {
        assertFailsWith<IllegalArgumentException> {
            EnabledModelsState().withModelEnabled(" openai/gpt-5 ", enabled = true)
        }
    }

    @Test
    fun `seededWith seeds normalized ids once when unseeded`() {
        val (updated, outcome) =
            EnabledModelsState().seededWith(setOf(" openai/gpt-5 ", "google/gemini-3-flash-preview", " "))

        assertEquals(SeedEnabledModelsOutcome.Seeded, outcome)
        assertEquals(
            EnabledModelsState(
                enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                isSeeded = true,
            ),
            updated,
        )
    }

    @Test
    fun `seededWith returns unchanged state when already seeded`() {
        val existing = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)

        val (updated, outcome) = existing.seededWith(setOf("anthropic/claude-sonnet-4.5"))

        assertEquals(SeedEnabledModelsOutcome.AlreadySeeded, outcome)
        assertEquals(existing, updated)
    }

    @Test
    fun `seededWith returns unchanged unseeded state when input normalizes to empty`() {
        val existing = EnabledModelsState()

        val (updated, outcome) = existing.seededWith(setOf("", "   "))

        assertEquals(SeedEnabledModelsOutcome.EmptyStarterIds, outcome)
        assertEquals(existing, updated)
    }

    @Test
    fun `normalizeIds trims blanks and deduplicates preserving order`() {
        val normalized =
            EnabledModelsPolicy.normalizeIds(
                listOf(" openai/gpt-5 ", "", "   ", "anthropic/claude-sonnet-4.5", "openai/gpt-5"),
            )

        assertEquals(
            listOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
            normalized.toList(),
        )
    }

    @Test
    fun `activeProvidedSlotsForModel returns only matching PROVIDED slots`() {
        val assignments =
            listOf(
                DefaultModelAssignment.fromTarget(ModelType.DEFAULT, DefaultModelTarget.Provided("openai/gpt-5")),
                DefaultModelAssignment.fromTarget(ModelType.MAIN, DefaultModelTarget.Provided("openai/gpt-5")),
                DefaultModelAssignment.fromTarget(ModelType.FINAL_SYNTHESIS, DefaultModelTarget.Provided("anthropic/claude-sonnet-4.5")),
                DefaultModelAssignment.fromTarget(ModelType.DRAFT_ONE, DefaultModelTarget.Api(ApiModelConfigurationId("api-1"))),
                DefaultModelAssignment.fromTarget(ModelType.DRAFT_TWO, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1"))),
            )

        assertEquals(
            setOf(ModelType.DEFAULT, ModelType.MAIN),
            EnabledModelsPolicy.activeProvidedSlotsForModel(" openai/gpt-5 ", assignments),
        )
        assertEquals(
            emptySet<ModelType>(),
            EnabledModelsPolicy.activeProvidedSlotsForModel("api-1", assignments),
        )
        assertEquals(
            emptySet<ModelType>(),
            EnabledModelsPolicy.activeProvidedSlotsForModel("   ", assignments),
        )
    }

    @Test
    fun `assignedProvidedModelIds returns only PROVIDED model ids`() {
        val assignments =
            listOf(
                DefaultModelAssignment.fromTarget(ModelType.DEFAULT, DefaultModelTarget.Provided("openai/gpt-5")),
                DefaultModelAssignment.fromTarget(ModelType.FINAL_SYNTHESIS, DefaultModelTarget.Provided("anthropic/claude-sonnet-4.5")),
                DefaultModelAssignment.fromTarget(ModelType.DRAFT_ONE, DefaultModelTarget.Api(ApiModelConfigurationId("api-1"))),
                DefaultModelAssignment.fromTarget(ModelType.DRAFT_TWO, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1"))),
            )

        assertEquals(
            setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
            EnabledModelsPolicy.assignedProvidedModelIds(assignments),
        )
    }
}
