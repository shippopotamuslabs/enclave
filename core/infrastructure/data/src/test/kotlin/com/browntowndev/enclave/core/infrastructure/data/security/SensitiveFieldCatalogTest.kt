package com.browntowndev.enclave.core.infrastructure.data.security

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
        assertTrue(owners.contains("LocalVaultMetadataStore"))
        assertTrue(owners.contains("AndroidBiometricManager"))
        assertTrue(owners.contains("DownloadSessionManager"))
        assertTrue(owners.contains("Firestore.vault_metadata"))
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-SEC-001")
    fun scnSec001_utilityModelEntityHasNoSensitiveEncryptedFields() {
        assertEquals(0, catalog.sensitiveFields("UtilityModelEntity").size)
        assertEquals(0, catalog.firestoreFields("utility_models").size)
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
