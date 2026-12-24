package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** ENC-1042: defensive parsing of the shared `provided_models_json` shape. */
class FirebaseProvidedCatalogPortTest {
    private fun entry(
        modelId: String = "openai/gpt-5",
        enabled: Boolean = true,
        contextLength: Int = 400000,
    ): String =
        """
        {"modelId":"$modelId","upstreamId":"$modelId","displayName":"OpenAI: GPT-5","enabled":$enabled,"contextLength":$contextLength,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}
        """.trim()

    private fun payload(
        roster: String = entry(),
        defaults: String = "\"openai/gpt-5\"",
    ): String = """{"roster":[$roster],"defaultEnabledIds":[$defaults]}"""

    @Test
    fun `parses a valid roster payload`() {
        val parsed = parseProvidedModelsJson(payload())

        assertEquals(1, parsed?.roster?.size)
        assertEquals("openai/gpt-5", parsed?.roster?.first()?.modelId)
        assertEquals("OpenAI: GPT-5", parsed?.roster?.first()?.displayName)
        assertEquals(true, parsed?.roster?.first()?.isMultimodal)
        assertEquals(400000, parsed?.roster?.first()?.contextLength)
        assertEquals(1.25, parsed?.roster?.first()?.promptUsdPerMillion)
        assertEquals(10.0, parsed?.roster?.first()?.completionUsdPerMillion)
        assertEquals(true, parsed?.roster?.first()?.supportsReasoning)
        assertEquals(setOf("openai/gpt-5"), parsed?.defaultEnabledModelIds)
    }

    @Test
    fun `disabled entries drop out of the client roster`() {
        val parsed =
            parseProvidedModelsJson(
                payload(roster = entry(modelId = "acme/off", enabled = false) + "," + entry()),
            )

        assertEquals(listOf("openai/gpt-5"), parsed?.roster?.map { it.modelId })
    }

    @Test
    fun `null and blank raw values are unusable`() {
        assertNull(parseProvidedModelsJson(null))
        assertNull(parseProvidedModelsJson("  "))
    }

    @Test
    fun `unparseable JSON is unusable`() {
        assertNull(parseProvidedModelsJson("{nope"))
    }

    @Test
    fun `malformed entry makes the whole payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(contextLength = -1))))
        assertNull(
            parseProvidedModelsJson(
                """{"roster":[{"modelId":"x/y"}],"defaultEnabledIds":[]}""",
            ),
        )
    }

    @Test
    fun `non-string default ids are unusable`() {
        assertNull(parseProvidedModelsJson(payload(defaults = "42")))
    }
}
