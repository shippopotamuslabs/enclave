package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRefMapping
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SensitiveFieldCatalogTest {
    private val catalog = StaticSensitiveFieldCatalog()

    @Test
    fun allRefs_containsEveryAuditedSensitiveField() {
        val fieldsByOwner = catalog.allRefs().groupBy({ it.owner }, { it.field })

        assertEquals(setOf("name"), fieldsByOwner.getValue("ChatEntity").toSet())
        assertTrue(fieldsByOwner.getValue("MessageEntity").containsAll(messageSensitiveFields))
        assertEquals(setOf("name"), fieldsByOwner.getValue("LibraryFolderEntity").toSet())
        assertTrue(fieldsByOwner.getValue("LibraryItemEntity").containsAll(libraryItemSensitiveFields))
        assertTrue(fieldsByOwner.getValue("DocumentEntity").containsAll(setOf("json", "title", "author", "remoteUrl", "remotePreviewUrl", "extractedText")))
        assertEquals(setOf("title", "embeddingSeedText"), fieldsByOwner.getValue("ProfileCorpusConversationEntity").toSet())
        assertEquals(setOf("content"), fieldsByOwner.getValue("ProfileCorpusMessageEntity").toSet())
        assertEquals(setOf("content"), fieldsByOwner.getValue("ProfileFindingsEntity").toSet())
        assertEquals(setOf("inferenceContent"), fieldsByOwner.getValue("MessageCommittedInferencePromptEntity").toSet())
        assertTrue(fieldsByOwner.getValue("ActiveStudioGeneration").contains("payload"))
        assertTrue(fieldsByOwner.getValue("StudioMediaEntity").containsAll(studioMediaSensitiveFields))
        assertTrue(fieldsByOwner.getValue("ApiCredentialsEntity").containsAll(setOf("displayName", "baseUrl", "encryptedApiKey")))
        assertTrue(fieldsByOwner.getValue("SettingsRepositoryImpl").contains("settings_custom_prompt_text"))
        assertTrue(fieldsByOwner.getValue("PipelineStateRepositoryImpl").contains("pipeline_state_chatId"))
        assertTrue(fieldsByOwner.getValue("ApiKeyManager").contains("api_key_value"))
    }

    @Test
    fun auditedOwners_includesSensitiveAndZeroSensitivePersistenceOwners() {
        val owners = catalog.auditedOwners()

        assertTrue(owners.contains("DefaultModelEntity"))
        assertTrue(owners.contains("LocalModelEntity"))
        assertTrue(owners.contains("EmbeddingEntity"))
        assertTrue(owners.contains("AndroidBiometricManager"))
        assertTrue(owners.contains("DownloadSessionManager"))
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-SEC-001")
    fun scnSec001_utilityModelEntityHasNoSensitiveEncryptedFields() {
        assertEquals(0, catalog.sensitiveFields("UtilityModelEntity").size)
        assertEquals(0, catalog.firestoreFields("utility_models").size)
    }

    @Test
    fun firestoreCollections_matchesServerContentCollectionsAndServerFieldConstraints() {
        // Golden mirror of CONTENT_COLLECTIONS in
        // functions/src/content/contentFunctions.ts (ENC-1387 drift pin).
        val golden =
            setOf(
                "chats",
                "messages",
                "chat_summaries",
                "memories",
                "vision_analysis",
                "message_files",
                "web_search_sources",
                "message_transcript_segments",
                "api_model_configs",
                "local_model_configs",
                "tts_providers",
                "live_voice_providers",
                "media_providers",
                "api_credentials",
                "studio_albums",
                "studio_gallery",
                "documents",
                "library_item_states",
            )
        assertEquals(18, golden.size)
        assertEquals(golden, catalog.firestoreCollections())

        // Mirror of FIELD_RE + reserved keys in contentFunctions.ts isValidField.
        val serverFieldRe = Regex("^[a-z][A-Za-z0-9]{0,31}$")
        golden.forEach { collection ->
            catalog.firestoreFields(collection).forEach { snakeField ->
                val serverField = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collection, snakeField).field
                assertTrue(serverFieldRe.matches(serverField), "$collection/$snakeField -> $serverField")
                assertTrue(serverField != "contentUpdatedAtMs", "$collection/$snakeField -> $serverField")
                assertTrue(!serverField.endsWith("ContentHashSha3Hex"), "$collection/$snakeField -> $serverField")
            }
        }
    }

    @Test
    fun firestoreFields_returnsOnlySensitiveRemoteFields() {
        assertEquals(setOf("json", "title", "author", "remote_url", "remote_preview_url", "extracted_text"), catalog.firestoreFields("documents"))
        assertTrue(catalog.firestoreFields("messages").contains("content"))
        assertTrue("generated_media_types_json" !in catalog.firestoreFields("messages"))
    }

    private companion object {
        private val messageSensitiveFields =
            setOf(
                "content",
                "imageUrisJson",
                "thinkingRaw",
                "artifactsJson",
                "generatedMediaUrisJson",
                "generatedMediaAssetIdsJson",
                "generatedMediaPromptsJson",
            )

        private val studioMediaSensitiveFields =
            setOf("prompt", "mediaUri", "remoteUrl", "remoteThumbnailUrl", "stagingRemoteUrl")

        private val libraryItemSensitiveFields =
            setOf(
                "title",
                "localUri",
                "previewUri",
                "remoteUrl",
                "remotePreviewUrl",
                "stagingRemoteUrl",
                "prompt",
                "documentJson",
                "author",
                "extractedText",
            )
    }
}
