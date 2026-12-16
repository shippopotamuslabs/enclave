package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalModelAssetTest {
    private fun asset(configurations: List<LocalModelConfiguration>) =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("model-1"),
                    huggingFaceModelName = "test/model",
                    remoteFileName = "model.gguf",
                    localFileName = "model.gguf",
                    sha256 = "abc123",
                    sizeInBytes = 1_000L,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations = configurations,
        )

    @Test
    fun `asset without configurations is soft deleted`() {
        assertTrue(asset(emptyList()).isSoftDeleted)
    }

    @Test
    fun `asset with a configuration is not soft deleted`() {
        val config =
            LocalModelConfiguration(
                id = LocalModelConfigurationId("config-1"),
                localModelId = LocalModelId("model-1"),
                displayName = "Default",
                maxTokens = 4096,
                contextWindow = 4096,
                temperature = 0.7,
                topP = 0.95,
                topK = 40,
                repetitionPenalty = 1.1,
                systemPrompt = "",
            )
        assertFalse(asset(listOf(config)).isSoftDeleted)
    }
}
