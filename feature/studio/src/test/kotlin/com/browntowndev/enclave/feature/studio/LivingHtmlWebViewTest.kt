package com.browntowndev.enclave.feature.studio

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class LivingHtmlWebViewTest {
    private fun decode(
        stateJson: String,
    ): String = interceptedLivingHtml("<html><body>doc</body></html>", stateJson).decodeToString()

    private fun countScriptClose(text: String): Int {
        val needle = "</script"
        var count = 0
        var index = text.indexOf(needle, ignoreCase = true)
        while (index >= 0) {
            count++
            index = text.indexOf(needle, index + needle.length, ignoreCase = true)
        }
        return count
    }

    @Test
    fun `script close in state does not break out of shim`() {
        val output = decode("""{"x":"</script><script>alert(1)</script>"}""")
        // JSONObject.quote also escapes "/" as "\/", so the escaped form is \u003c\/script>.
        assertTrue(output.contains("\\u003c\\/script>"), output)
        assertEquals(1, countScriptClose(output), output)
    }

    @Test
    fun `uppercase script close in state does not break out of shim`() {
        val output = decode("""{"x":"</SCRIPT>"}""")
        assertTrue(output.contains("\\u003c\\/SCRIPT>"), output)
        assertEquals(1, countScriptClose(output), output)
    }

    @Test
    fun `plain state still appears as quoted json in initial state assignment`() {
        val stateJson = """{"a":1}"""
        val output = decode(stateJson)
        assertTrue(
            output.contains("window.__cacInitialState = ${JSONObject.quote(stateJson)};"),
            output,
        )
    }
}
