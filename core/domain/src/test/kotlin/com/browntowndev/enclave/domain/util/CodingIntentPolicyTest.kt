package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodingIntentPolicyTest {
    @Test
    fun `ticket phrasings need coding tools`() {
        val prompts =
            listOf(
                "use the cloud coding environment to test something",
                "start a session in the Enclave environment",
                "run a build in a sandbox",
                "check on my remote coding session",
                "start a remote coding session in a sandbox environment",
            )
        prompts.forEach { prompt ->
            assertTrue(
                CodingIntentPolicy.needsCodingTools(prompt),
                "Expected coding intent for: $prompt",
            )
        }
    }

    @Test
    fun `action and working-on phrasings need coding tools`() {
        val prompts =
            listOf(
                "can you test this change in my project",
                "run the tests in my repository",
                "execute the script in the workspace",
                "open a shell in the remote workspace",
                "I am working on a code project",
                "fix the code in this repository",
            )
        prompts.forEach { prompt ->
            assertTrue(
                CodingIntentPolicy.needsCodingTools(prompt),
                "Expected coding intent for: $prompt",
            )
        }
    }

    @Test
    fun `everyday near-misses do not need coding tools`() {
        val prompts =
            listOf(
                "build me a spreadsheet",
                "test that theory",
                "run to the store",
                "test",
                "just a test",
                "my project deadline is Friday",
                "tell me about the environment in my office",
                "",
                "   ",
            )
        prompts.forEach { prompt ->
            assertFalse(
                CodingIntentPolicy.needsCodingTools(prompt),
                "Expected no coding intent for: $prompt",
            )
        }
    }
}
