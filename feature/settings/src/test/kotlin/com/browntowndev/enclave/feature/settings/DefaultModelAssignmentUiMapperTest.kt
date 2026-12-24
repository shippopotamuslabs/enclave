package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DefaultModelAssignmentUiMapperTest {
    @Test
    fun `shows unlock vault message when assignment exists but display name is unreadable`() {
        val assignment =
            DefaultModelAssignment(
                modelType = ModelType.FAST,
                apiConfigId = ApiModelConfigurationId("cfg-1"),
                displayName = null,
            )

        val ui = assignment.toUi()

        assertEquals("Could not read your model settings. Unlock your vault with your password and try again.", ui.currentModelName)
    }

    @Test
    fun `shows none assigned when slot is empty`() {
        val assignment = DefaultModelAssignment(modelType = ModelType.FAST)

        val ui = assignment.toUi()

        assertEquals("None Assigned", ui.currentModelName)
        assertEquals("None Assigned", ui.assignmentRowDisplay.presetName)
        assertNull(ui.assignmentRowDisplay.providerName)
        assertNull(ui.assignmentRowDisplay.modelName)
    }

    @Test
    fun `shows unlock vault message when preset name is unreadable`() {
        val assignment =
            DefaultModelAssignment(
                modelType = ModelType.FAST,
                apiConfigId = ApiModelConfigurationId("cfg-1"),
                displayName = "OpenAI Primary",
                presetName = null,
            )

        val ui = assignment.toUi()

        assertEquals("Could not read your model settings. Unlock your vault with your password and try again.", ui.presetName)
    }

    @Test
    fun `PROVIDED assignment surfaces catalog display name and Provided source label`() {
        val assignment =
            DefaultModelAssignment(
                modelType = ModelType.MAIN,
                source = ModelSource.PROVIDED,
                providedModelId = "openai/gpt-5",
            )

        val ui =
            assignment.toUi(
                providedRoster =
                    listOf(
                        com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                    ),
            )

        assertEquals(ModelSourceUi.PROVIDED, ui.source)
        assertEquals(ModelSource.PROVIDED, ui.source.toDomain())
        assertEquals(ModelSource.PROVIDED.toUi(), ModelSourceUi.PROVIDED)
        assertEquals("OpenAI: GPT-5", ui.currentModelName)
        assertEquals("OpenAI: GPT-5", ui.presetName)
        assertEquals("Enclave Cloud", ui.providerName)
        assertEquals("openai/gpt-5", ui.modelId)
        assertEquals("OpenAI: GPT-5", ui.assignmentRowDisplay.presetName)
        assertEquals("Enclave Cloud", ui.assignmentRowDisplay.providerName)
        assertEquals("openai/gpt-5", ui.assignmentRowDisplay.modelName)
    }

    @Test
    fun `API assignment row shows preset provider and model id`() {
        val display =
            DefaultModelAssignmentUi(
                modelType = ModelTypeUi.DEFAULT,
                source = ModelSourceUi.API,
                currentModelName = "OpenRouter",
                displayLabel = "Default",
                providerName = "OpenRouter",
                presetName = "Default Preset",
                modelId = "stepfun/step-3.7-flash",
            ).assignmentRowDisplay

        assertEquals("Default Preset", display.presetName)
        assertEquals("OpenRouter", display.providerName)
        assertEquals("stepfun/step-3.7-flash", display.modelName)
    }

    @Test
    fun `local assignment row shows preset provider and base model name`() {
        val display =
            DefaultModelAssignmentUi(
                modelType = ModelTypeUi.DRAFT_ONE,
                source = ModelSourceUi.ON_DEVICE,
                currentModelName = "Gemma 4 E4B",
                displayLabel = "Draft 1",
                providerName = "Local",
                presetName = "Analytic Drafter",
            ).assignmentRowDisplay

        assertEquals("Analytic Drafter", display.presetName)
        assertEquals("Local", display.providerName)
        assertEquals("Gemma 4 E4B", display.modelName)
    }

    @Test
    fun `media assignment row shows provider display name provider and model id`() {
        val display =
            DefaultModelAssignmentUi(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                source = ModelSourceUi.API,
                currentModelName = "OpenAI Images 2",
                displayLabel = "Image Generation",
                providerName = "OpenAI",
                presetName = "dall-e-3",
            ).assignmentRowDisplay

        assertEquals("OpenAI Images 2", display.presetName)
        assertEquals("OpenAI", display.providerName)
        assertEquals("dall-e-3", display.modelName)
    }

    @Test
    fun `TTS assignment row shows provider display name provider and voice`() {
        val display =
            DefaultModelAssignmentUi(
                modelType = ModelTypeUi.TTS,
                source = ModelSourceUi.API,
                currentModelName = "Grok TTS",
                displayLabel = "Text-to-Speech",
                providerName = "xAI",
                presetName = "eve",
            ).assignmentRowDisplay

        assertEquals("Grok TTS", display.presetName)
        assertEquals("xAI", display.providerName)
        assertEquals("eve", display.modelName)
    }

    @Test
    fun `legacy fast and thinking assignments converge on the default ui slot`() {
        val fast =
            DefaultModelAssignment(
                modelType = ModelType.FAST,
                displayName = "Legacy Fast",
            ).toUi()
        val thinking =
            DefaultModelAssignment(
                modelType = ModelType.THINKING,
                displayName = "Legacy Thinking",
            ).toUi()

        assertEquals(ModelTypeUi.DEFAULT, fast.modelType)
        assertEquals(ModelTypeUi.DEFAULT, thinking.modelType)
        assertEquals("Default", fast.displayLabel)
        assertEquals("Default", thinking.displayLabel)
        assertEquals(ModelType.DEFAULT, ModelTypeUi.DEFAULT.toDomain())
    }
}
