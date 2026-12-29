package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-1042: defensive parsing of the shared `provided_models_json`
 * shape. The parity cases here mirror `providedRoster.test.ts`:
 * the same tricky payloads must accept or reject identically.
 */
class ProvidedRosterJsonParserTest {
    private fun entry(
        modelId: String = "openai/gpt-5",
        enabled: Boolean = true,
        contextLength: Number = 400000,
        maxOutputTokens: Number = 128000,
        tools: Boolean? = true,
        prompt: Number = 1.25,
    ): String {
        val toolsField = tools?.let { ",\"tools\":$it" } ?: ""
        return """
        {"modelId":"$modelId","upstreamId":"$modelId","displayName":"OpenAI: GPT-5","enabled":$enabled,"contextLength":$contextLength,"maxOutputTokens":$maxOutputTokens,"capabilities":{"vision":true,"reasoning":true$toolsField},"pricing":{"promptUsdPerMillion":$prompt,"completionUsdPerMillion":10.0}}
        """.trim()
    }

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

    // Parity cases (ENC-1042): mirror providedRoster.test.ts exactly.

    @Test
    fun `parity - malformed disabled row makes the whole payload unusable`() {
        val disabledMalformed = entry(modelId = "acme/off", enabled = false, tools = null)
        assertNull(parseProvidedModelsJson(payload(roster = "$disabledMalformed,${entry()}")))
    }

    @Test
    fun `parity - missing tools makes the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(tools = null))))
    }

    @Test
    fun `parity - fractional contextLength makes the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(contextLength = 1.5))))
    }

    @Test
    fun `parity - fractional maxOutputTokens makes the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(maxOutputTokens = 128000.5))))
    }

    @Test
    fun `parity - negative pricing makes the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(prompt = -0.5))))
    }

    @Test
    fun `parity - empty roster array is unusable`() {
        assertNull(parseProvidedModelsJson("""{"roster":[],"defaultEnabledIds":[]}"""))
    }

    @Test
    fun `parity - all-disabled roster is unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(modelId = "acme/off", enabled = false))))
    }

    @Test
    fun `parity - duplicate modelIds make the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = "${entry()},${entry()}")))
    }

    @Test
    fun `parity - duplicate modelId with a disabled row makes the payload unusable`() {
        val disabledDup = entry(modelId = "openai/gpt-5", enabled = false)
        assertNull(parseProvidedModelsJson(payload(roster = "${entry()},$disabledDup")))
    }

    @Test
    fun `parity - string enabled makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":"true","contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - missing enabled makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string pricing makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":"1.25","completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string contextLength makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":"400000","maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string maxOutputTokens makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":"128000","capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string completion pricing makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":"10.0"}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string vision capability makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":"true","reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string reasoning capability makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":"true","tools":true},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - string tools capability makes the payload unusable`() {
        val raw =
            """{"roster":[{"modelId":"openai/gpt-5","upstreamId":"openai/gpt-5","displayName":"OpenAI: GPT-5","enabled":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":"true"},"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}}],"defaultEnabledIds":[]}"""
        assertNull(parseProvidedModelsJson(raw))
    }

    @Test
    fun `parity - contextLength above Int MAX makes the payload unusable`() {
        assertNull(parseProvidedModelsJson(payload(roster = entry(contextLength = 3000000000L))))
    }

    @Test
    fun `requiresDataCollection true parses onto the roster model`() {
        val raw =
            """{"roster":[{"modelId":"acme/flagged","upstreamId":"acme/flagged","displayName":"Acme Flagged","enabled":true,"requiresDataCollection":true,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":0.0,"completionUsdPerMillion":0.0}}],"defaultEnabledIds":[]}"""
        val parsed = parseProvidedModelsJson(raw)

        assertEquals(true, parsed?.roster?.first()?.requiresDataCollection)
    }

    @Test
    fun `absent requiresDataCollection reads as false`() {
        val parsed = parseProvidedModelsJson(payload())

        assertEquals(false, parsed?.roster?.first()?.requiresDataCollection)
    }

    @Test
    fun `non-boolean requiresDataCollection reads as false without malforming`() {
        val stringFlag =
            """{"roster":[{"modelId":"acme/string","upstreamId":"acme/string","displayName":"Acme String","enabled":true,"requiresDataCollection":"true","contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":0.0,"completionUsdPerMillion":0.0}}],"defaultEnabledIds":[]}"""
        val numericFlag =
            """{"roster":[{"modelId":"acme/numeric","upstreamId":"acme/numeric","displayName":"Acme Numeric","enabled":true,"requiresDataCollection":1,"contextLength":400000,"maxOutputTokens":128000,"capabilities":{"vision":true,"reasoning":true,"tools":true},"pricing":{"promptUsdPerMillion":0.0,"completionUsdPerMillion":0.0}}],"defaultEnabledIds":[]}"""

        assertEquals(false, parseProvidedModelsJson(stringFlag)?.roster?.first()?.requiresDataCollection)
        assertEquals(false, parseProvidedModelsJson(numericFlag)?.roster?.first()?.requiresDataCollection)
    }

    @Test
    fun `parity - empty defaultEnabledIds with a valid roster stays valid`() {
        val parsed = parseProvidedModelsJson(payload(defaults = ""))

        assertNotNull(parsed)
        assertEquals(listOf("openai/gpt-5"), parsed?.roster?.map { it.modelId })
        assertEquals(emptySet<String>(), parsed?.defaultEnabledModelIds)
    }

}
