package com.browntowndev.enclave.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectorsScreenTest {
    private fun entry(id: String, name: String, description: String, connected: Boolean) =
        ConnectorEntry(id, Icons.Default.Code, name, description, connected, if (connected) "View" else "Connect")

    private val gitHubConnected = entry("github", "GitHub", "Connected as octocat", true)
    private val gitHubAvailable = entry("github", "GitHub", "Connect your GitHub account.", false)
    private val otherAvailable = entry("other", "Other", "Something else entirely", false)

    @Test
    fun grouping_connectedFirstThenAvailable_omitsEmptySections() {
        val sections = connectorSections(listOf(gitHubAvailable, gitHubConnected, otherAvailable), "")
        assertEquals(listOf("Connected", "Available"), sections.map { it.title })
        assertEquals(listOf(gitHubConnected), sections[0].entries)
        assertEquals(listOf(gitHubAvailable, otherAvailable), sections[1].entries)
        // Only-available input yields no Connected header (and vice versa).
        assertEquals(listOf("Available"), connectorSections(listOf(gitHubAvailable), "").map { it.title })
        assertEquals(listOf("Connected"), connectorSections(listOf(gitHubConnected), "").map { it.title })
    }

    @Test
    fun search_matchesNameOrDescriptionCaseInsensitively_emptyResultHasNoSections() {
        val entries = listOf(gitHubConnected, gitHubAvailable, otherAvailable)
        assertEquals(listOf(gitHubAvailable), connectorSections(entries, "connect your").single().entries)
        assertEquals(listOf(otherAvailable), connectorSections(entries, "ELSE").single().entries)
        assertEquals(listOf("Available"), connectorSections(entries, "OTHER").map { it.title })
        assertTrue(connectorSections(entries, "no-such-connector").isEmpty())
        assertTrue(connectorSections(emptyList(), "").isEmpty())
    }

    @Test
    fun gitHubEntry_mapsLiveState_loadingAndHiddenYieldNoEntry() {
        assertNull(gitHubConnectorEntry(GitHubSectionUiState.Loading))
        assertNull(gitHubConnectorEntry(GitHubSectionUiState.Hidden))
        val connected = gitHubConnectorEntry(GitHubSectionUiState.Connected("octocat", listOf("a/b")))!!
        assertTrue(connected.isConnected)
        assertEquals("View", connected.actionLabel)
        assertEquals("Connected as octocat", connected.description)
        for (state in listOf<GitHubSectionUiState>(GitHubSectionUiState.Disconnected(), GitHubSectionUiState.Failed("boom"))) {
            val available = gitHubConnectorEntry(state)!!
            assertTrue(!available.isConnected)
            assertEquals("Connect", available.actionLabel)
            assertEquals(listOf("Available"), connectorSections(listOf(available), "").map { it.title })
        }
    }

    /** ENC-1086 (c): the main Settings screen must not surface a GitHub section again. */
    @Test
    fun mainSettingsScreenDeclaresNoGitHubSectionState() {
        val screenClass = Class.forName("com.browntowndev.enclave.feature.settings.SettingsScreenKt")
        val method = screenClass.declaredMethods.single { it.name == "SettingsScreen" }
        assertTrue(
            method.parameterTypes.none { it.name.contains("GitHub") },
            "SettingsScreen must not take GitHub section state; it lives in Connectors",
        )
    }
}
