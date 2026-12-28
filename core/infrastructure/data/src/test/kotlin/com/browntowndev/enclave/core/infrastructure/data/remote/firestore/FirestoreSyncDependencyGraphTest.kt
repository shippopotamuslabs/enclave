package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestoreSyncDependencyGraphTest {
    @Test
    fun `SCN-ANDROID-008 every adapter collection has a dependency graph entry`() {
        val ctx = createMinimalContext()
        val registryPaths =
            FirestoreSyncAdapterRegistry(ctx)
                .adapters
                .map(EntitySyncAdapter<*>::collectionPath)
                .toSet()
        val graphPaths = FirestoreSyncDependencyGraph.collectionPaths()

        // 23 = production total after `LiveVoiceProviderSyncHandler` is registered.
        assertEquals(23, registryPaths.size)
        assertEquals(0, registryPaths.minus(graphPaths).size)
        assertEquals(0, graphPaths.minus(registryPaths).size)
    }

    @Test
    fun `default_models parents use DefaultModelSyncHandler Firestore field names`() {
        val parents =
            FirestoreSyncDependencyGraph.requiredParents(
                collectionPath = "default_models",
                sourceData =
                    mapOf(
                        "local_config_id" to "local-preset-1",
                        "api_config_id" to "api-preset-1",
                        "tts_provider_id" to "tts-1",
                        "live_voice_provider_id" to "live-voice-1",
                        "media_provider_id" to "media-1",
                    ),
            )

        assertEquals(
            listOf(
                FirestoreSyncDependencyGraph.ParentRef("local_model_configs", "local-preset-1"),
                FirestoreSyncDependencyGraph.ParentRef("api_model_configs", "api-preset-1"),
                FirestoreSyncDependencyGraph.ParentRef("tts_providers", "tts-1"),
                FirestoreSyncDependencyGraph.ParentRef("live_voice_providers", "live-voice-1"),
                FirestoreSyncDependencyGraph.ParentRef("media_providers", "media-1"),
            ),
            parents,
        )
    }

    @Test
    fun `default_models parents accept legacy config id field aliases`() {
        val parents =
            FirestoreSyncDependencyGraph.requiredParents(
                collectionPath = "default_models",
                sourceData =
                    mapOf(
                        "local_model_config_id" to "legacy-local",
                        "api_model_config_id" to "legacy-api",
                    ),
            )

        assertEquals(
            listOf(
                FirestoreSyncDependencyGraph.ParentRef("local_model_configs", "legacy-local"),
                FirestoreSyncDependencyGraph.ParentRef("api_model_configs", "legacy-api"),
            ),
            parents,
        )
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-SYNC-004")
    fun scnSync004_dependencyGraphListsUtilityModelsWithNoParents() {
        val parents =
            FirestoreSyncDependencyGraph.requiredParents(
                collectionPath = "utility_models",
                sourceData = emptyMap(),
            )

        assertEquals(emptyList<FirestoreSyncDependencyGraph.ParentRef>(), parents)
        assertTrue("utility_models" in FirestoreSyncDependencyGraph.collectionPaths())
    }

    @Test
    @org.junit.jupiter.api.DisplayName("S-HANDLER-002")
    fun `S-HANDLER-002 dependency graph declares search_tool_settings with no parents`() {
        assertTrue(
            "search_tool_settings" in FirestoreSyncDependencyGraph.collectionPaths(),
            "FirestoreSyncDependencyGraph must list search_tool_settings as a known collection path",
        )

        val parents =
            FirestoreSyncDependencyGraph.requiredParents(
                collectionPath = "search_tool_settings",
                sourceData = mapOf("search_enabled" to true, "x_search_enabled" to false, "search_provider" to "EXA"),
            )
        assertEquals(
            emptyList<FirestoreSyncDependencyGraph.ParentRef>(),
            parents,
            "search_tool_settings must declare NO_PARENTS (the document is a singleton with no foreign-key parents)",
        )
    }

    @Test
    fun `documents parents include chats messages and studio_albums from folder_id`() {
        val parents =
            FirestoreSyncDependencyGraph.requiredParents(
                collectionPath = "documents",
                sourceData =
                    mapOf(
                        "chat_id" to "chat-1",
                        "message_id" to "msg-1",
                        "folder_id" to "folder-doc-1",
                    ),
            )

        assertEquals(
            listOf(
                FirestoreSyncDependencyGraph.ParentRef("chats", "chat-1"),
                FirestoreSyncDependencyGraph.ParentRef("messages", "msg-1"),
                FirestoreSyncDependencyGraph.ParentRef("studio_albums", "folder-doc-1"),
            ),
            parents,
        )
    }

    private fun createMinimalContext(): FirestoreSyncContext = testSyncContext(userId = "alice")
}
