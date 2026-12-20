package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.settings.CacConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolIntentActivationPolicyTest {
    @Test
    fun `IGTA-08 ToolIntentActivationPolicy skips classifier on pure docgen`() {
        val classifier = FakeSearchIntentClassifier()
        classifier.requiresSearchResult = true

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "Create a docx report from these notes",
                embedding = floatArrayOf(0.1f, 0.2f),
                settings =
                    SettingsData(
                        searchEnabled = true,
                        tavilyKeyPresent = true,
                        xSearchEnabled = true,
                        xApiKeyPresent = true,
                    ),
                classifier = classifier,
            )

        assertFalse(decision.runWebPreRetrieval)
        assertFalse(decision.activateSearchX)
        assertEquals(0, classifier.requiresSearchCallCount)
    }

    @Test
    fun `IGTA-12 null embedding disables search path`() {
        val classifier = FakeSearchIntentClassifier()

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "Latest news headlines",
                embedding = null,
                settings =
                    SettingsData(
                        searchEnabled = true,
                        tavilyKeyPresent = true,
                        xSearchEnabled = true,
                        xApiKeyPresent = true,
                    ),
                classifier = classifier,
            )

        assertFalse(decision.runWebPreRetrieval)
        assertFalse(decision.activateSearchX)
    }

    @Test
    fun `IGTA-07 low classifier probability does not activate X`() {
        val classifier = FakeSearchIntentClassifier()
        classifier.requiresSearchResult = false

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "Tell me today's weather in Boston",
                embedding = floatArrayOf(0.1f),
                settings =
                    SettingsData(
                        searchEnabled = true,
                        tavilyKeyPresent = true,
                        xSearchEnabled = true,
                        xApiKeyPresent = true,
                    ),
                classifier = classifier,
            )

        assertFalse(decision.activateSearchX)
        assertFalse(decision.runWebPreRetrieval)
    }

    @Test
    fun `MUT-03 classifier not invoked without configured web search skill`() {
        val classifier = FakeSearchIntentClassifier()

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "Current weather in Boston",
                embedding = floatArrayOf(0.1f),
                settings =
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = com.browntowndev.enclave.domain.model.settings.SearchProvider.EXA,
                        exaKeyPresent = false,
                        tavilyKeyPresent = false,
                    ),
                classifier = classifier,
            )

        assertFalse(decision.runWebPreRetrieval)
        assertEquals(0, classifier.requiresSearchCallCount)
    }

    @Test
    fun `IGTA-05b combined prompt activates research path when classifier positive`() {
        val classifier = FakeSearchIntentClassifier()
        classifier.requiresSearchResult = true

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "Research current mortgage rates and write a PDF report",
                embedding = floatArrayOf(0.1f),
                settings =
                    SettingsData(
                        searchEnabled = true,
                        tavilyKeyPresent = true,
                        xSearchEnabled = true,
                        xApiKeyPresent = true,
                    ),
                classifier = classifier,
            )

        assertTrue(decision.activateArtifactTools)
        assertTrue(decision.runWebPreRetrieval)
        assertTrue(decision.activateSearchX)
    }

    private fun cacConfiguredSettings(): SettingsData =
        SettingsData(
            cacConfig = CacConfig(daemonUrl = "https://daemon.example"),
            cacPasswordPresent = true,
        )

    @Test
    fun `coding fires with null embedding and web search unconfigured`() {
        val classifier = FakeSearchIntentClassifier()

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "start a remote coding session in a sandbox",
                embedding = null,
                settings = cacConfiguredSettings(),
                classifier = classifier,
                cacAccess = CacAccess.Live,
            )

        assertTrue(decision.activateCodingTools)
        assertFalse(decision.activateSearchX)
        assertFalse(decision.runWebPreRetrieval)
        assertEquals(0, classifier.requiresSearchCallCount)
    }

    @Test
    fun `coding fires independent of classifier search verdict`() {
        val classifier = FakeSearchIntentClassifier()
        classifier.requiresSearchResult = false

        val decision =
            ToolIntentActivationPolicy.resolve(
                prompt = "run a build in a sandbox",
                embedding = floatArrayOf(0.1f),
                settings =
                    cacConfiguredSettings().copy(
                        searchEnabled = true,
                        tavilyKeyPresent = true,
                    ),
                classifier = classifier,
                cacAccess = CacAccess.Live,
            )

        assertTrue(decision.activateCodingTools)
        assertFalse(decision.runWebPreRetrieval)
    }

    @Test
    fun `coding stays off when CAC is hidden or paywalled`() {
        val classifier = FakeSearchIntentClassifier()
        val prompt = "start a remote coding session in a sandbox"

        val hidden =
            ToolIntentActivationPolicy.resolve(
                prompt = prompt,
                embedding = null,
                settings = SettingsData(),
                classifier = classifier,
                cacAccess = CacAccess.Hidden,
            )
        val paywall =
            ToolIntentActivationPolicy.resolve(
                prompt = prompt,
                embedding = null,
                settings = SettingsData(),
                classifier = classifier,
                cacAccess = CacAccess.Paywall,
            )
        val nonCodingPrompt =
            ToolIntentActivationPolicy.resolve(
                prompt = "what is the weather today",
                embedding = null,
                settings = cacConfiguredSettings(),
                classifier = classifier,
                cacAccess = CacAccess.Live,
            )

        assertFalse(hidden.activateCodingTools)
        assertFalse(paywall.activateCodingTools)
        assertFalse(nonCodingPrompt.activateCodingTools)
    }
}
