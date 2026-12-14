package com.browntowndev.enclave.core.infrastructure.data.download

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ModelConfigJsonCatalogTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `SCN-JSON-001 shipped catalog declares asset and preset labels`() {
        val configFile = resolveRepoRootModelConfig()
        val root = json.parseToJsonElement(configFile.readText()).jsonObject
        val assets = root["assets"]!!.jsonArray

        val gemmaAsset =
            assets
                .single {
                    it.jsonObject["sha256"]!!.jsonPrimitive.content ==
                        "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0"
                }.jsonObject
        assertEquals("Gemma 4 E4B", gemmaAsset["displayName"]!!.jsonPrimitive.content)
        assertPresetDisplayName(gemmaAsset, "550e8400-e29b-41d4-a716-446655440006", "Fast")
        assertPresetDisplayName(gemmaAsset, "550e8400-e29b-41d4-a716-446655440007", "Thinking")
        assertPresetDisplayName(gemmaAsset, "550e8400-e29b-41d4-a716-446655440005", "Final Synthesis")

        val miniCpmAsset =
            assets
                .single {
                    it.jsonObject["sha256"]!!.jsonPrimitive.content ==
                        "1cfadbb76a841c6a448870dda3f2f46209ae6d552a848ee4ab3205de76b5adfb"
                }.jsonObject
        assertEquals("MiniCPM-V-4.6 1.3B", miniCpmAsset["displayName"]!!.jsonPrimitive.content)
        assertPresetDisplayName(miniCpmAsset, "550e8400-e29b-41d4-a716-446655440002", "Analytic Drafter")
    }

    @Test
    fun `shipped catalog explicitly classifies every asset and model pack as essential or optional`() {
        val configFile = resolveRepoRootModelConfig()
        val root = json.parseToJsonElement(configFile.readText()).jsonObject
        val assets = root["assets"]?.jsonArray ?: error("assets missing in model_config.json")
        val packs = root["modelPacks"]?.jsonArray ?: error("modelPacks missing in model_config.json")

        val expectedEssentialUtilities =
            setOf(
                "whisper",
                "onnx_model",
                "onnx_vocab",
                "title_generator_encoder",
                "title_generator_decoder",
                "title_generator_tokenizer",
            )
        val expectedOptionalPackUtilities =
            setOf(
                "sd15_qnn_pack",
                "sdxl_qnn_pack",
                "juggernaut_xl_qnn_pack",
            )

        val actualEssentialUtilities = mutableSetOf<String>()
        val actualOptionalUtilities = mutableSetOf<String>()
        var nonUtilityOptionalCount = 0

        for (assetElement in assets) {
            val asset = assetElement.jsonObject
            val fileName = asset["fileName"]?.jsonPrimitive?.content ?: error("asset missing fileName")
            val requirement =
                asset["requirement"]?.jsonPrimitive?.content
                    ?: error("asset $fileName missing explicit requirement field")
            assertTrue(
                requirement == "essential" || requirement == "optional",
                "Unexpected requirement=$requirement on asset $fileName",
            )
            val utilityType = asset["utilityType"]?.jsonPrimitive?.content
            if (utilityType == null) {
                assertEquals("optional", requirement, "User-facing model asset $fileName must be optional")
                nonUtilityOptionalCount++
            } else if (requirement == "essential") {
                actualEssentialUtilities += utilityType
            } else {
                actualOptionalUtilities += utilityType
            }
        }

        assertEquals(expectedEssentialUtilities, actualEssentialUtilities)
        assertEquals(expectedOptionalPackUtilities, actualOptionalUtilities)
        assertEquals(7, nonUtilityOptionalCount)

        val packIds = mutableSetOf<String>()
        for (packElement in packs) {
            val pack = packElement.jsonObject
            val packId = pack["packId"]?.jsonPrimitive?.content ?: error("pack missing packId")
            val requirement =
                pack["requirement"]?.jsonPrimitive?.content
                    ?: error("pack $packId missing explicit requirement field")
            assertEquals("optional", requirement, "Image pack $packId must be optional")
            packIds += packId
        }
        assertEquals(setOf("sd15-t2i", "sdxl-t2i", "juggernaut-xl-t2i"), packIds)
    }

    private fun assertPresetDisplayName(
        asset: JsonObject,
        configId: String,
        expected: String,
    ) {
        val configs = asset["configurations"]!!.jsonArray
        val config =
            configs
                .single {
                    it.jsonObject["configId"]!!.jsonPrimitive.content == configId
                }.jsonObject
        assertEquals(expected, config["displayName"]!!.jsonPrimitive.content)
    }

    private fun resolveRepoRootModelConfig(): File {
        val moduleDir = File(System.getProperty("user.dir"))
        val candidates =
            listOf(
                File(moduleDir, "model_config.json"),
                File(moduleDir.parentFile?.parentFile?.parentFile, "model_config.json"),
                File(moduleDir.parentFile?.parentFile, "model_config.json"),
                File(moduleDir.parentFile, "model_config.json"),
            )
        return candidates.first { it.exists() }
    }
}
