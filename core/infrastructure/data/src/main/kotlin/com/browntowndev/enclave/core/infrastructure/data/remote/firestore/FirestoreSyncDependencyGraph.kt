package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

/**
 * Declarative collection → required-parent map. Mirrors the Room foreign-key topology
 * and the adapter payload field names. Used by [FirestoreSyncEventApplier] to fetch
 * and apply parents before a child row so we never need placeholder rows.
 */
internal object FirestoreSyncDependencyGraph {
    data class ParentRef(
        val collectionPath: String,
        val entityId: String,
    )

    private val NO_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { emptyList() }

    private val MESSAGE_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val chatId = source["chat_id"] as? String
        val userMessageId = source["user_message_id"] as? String
        buildList {
            if (!chatId.isNullOrBlank()) add(ParentRef("chats", chatId))
            if (!userMessageId.isNullOrBlank()) add(ParentRef("messages", userMessageId))
        }
    }

    private val CHAT_SUMMARY_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val chatId = source["chat_id"] as? String
        val lastMessageId = source["last_summarized_message_id"] as? String
        buildList {
            if (!chatId.isNullOrBlank()) add(ParentRef("chats", chatId))
            if (!lastMessageId.isNullOrBlank()) add(ParentRef("messages", lastMessageId))
        }
    }

    private val MESSAGE_CHILD_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val messageId = source["message_id"] as? String
        val chatId = source["chat_id"] as? String
        buildList {
            if (!chatId.isNullOrBlank()) add(ParentRef("chats", chatId))
            if (!messageId.isNullOrBlank()) add(ParentRef("messages", messageId))
        }
    }

    private val VISION_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val userMessageId = source["user_message_id"] as? String
        val chatId = source["chat_id"] as? String
        buildList {
            if (!chatId.isNullOrBlank()) add(ParentRef("chats", chatId))
            if (!userMessageId.isNullOrBlank()) add(ParentRef("messages", userMessageId))
        }
    }

    private val LOCAL_MODEL_CONFIG_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val localModelId = source["local_model_id"] as? String
        buildList { if (!localModelId.isNullOrBlank()) add(ParentRef("local_models", localModelId)) }
    }

    private val API_MODEL_CONFIG_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val credentialsId = source["api_credentials_id"] as? String
        buildList { if (!credentialsId.isNullOrBlank()) add(ParentRef("api_credentials", credentialsId)) }
    }

    private val DEFAULT_MODEL_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        // Must match [DefaultModelSyncHandler] Firestore field names (`local_config_id`, etc.).
        val localModelConfigId =
            firstNonBlankString(source, "local_config_id", "local_model_config_id")
        val apiModelConfigId =
            firstNonBlankString(source, "api_config_id", "api_model_config_id")
        val ttsProviderId = source["tts_provider_id"] as? String
        val mediaProviderId = source["media_provider_id"] as? String
        val liveVoiceProviderId = source["live_voice_provider_id"] as? String
        buildList {
            if (!localModelConfigId.isNullOrBlank()) {
                add(ParentRef("local_model_configs", localModelConfigId))
            }
            if (!apiModelConfigId.isNullOrBlank()) {
                add(ParentRef("api_model_configs", apiModelConfigId))
            }
            if (!ttsProviderId.isNullOrBlank()) add(ParentRef("tts_providers", ttsProviderId))
            if (!liveVoiceProviderId.isNullOrBlank()) {
                add(ParentRef("live_voice_providers", liveVoiceProviderId))
            }
            if (!mediaProviderId.isNullOrBlank()) {
                add(ParentRef("media_providers", mediaProviderId))
            }
        }
    }

    private val STUDIO_GALLERY_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val albumId = source["album_id"] as? String
        buildList { if (!albumId.isNullOrBlank()) add(ParentRef("studio_albums", albumId)) }
    }

    private val DOCUMENT_PARENTS: (Map<String, Any?>) -> List<ParentRef> = { source ->
        val messageId = source["message_id"] as? String
        val chatId = source["chat_id"] as? String
        val folderId = source["folder_id"] as? String
        buildList {
            if (!chatId.isNullOrBlank()) add(ParentRef("chats", chatId))
            if (!messageId.isNullOrBlank()) add(ParentRef("messages", messageId))
            if (!folderId.isNullOrBlank()) add(ParentRef("studio_albums", folderId))
        }
    }

    private val GRAPH: Map<String, (Map<String, Any?>) -> List<ParentRef>> =
        mapOf(
            "chats" to NO_PARENTS,
            "messages" to MESSAGE_PARENTS,
            "chat_summaries" to CHAT_SUMMARY_PARENTS,
            "memories" to NO_PARENTS,
            "vision_analysis" to VISION_PARENTS,
            "message_files" to MESSAGE_CHILD_PARENTS,
            "web_search_sources" to MESSAGE_CHILD_PARENTS,
            "message_transcript_segments" to MESSAGE_CHILD_PARENTS,
            "message_inference_telemetry" to MESSAGE_CHILD_PARENTS,
            "documents" to DOCUMENT_PARENTS,
            "library_item_states" to NO_PARENTS,
            "api_credentials" to NO_PARENTS,
            "api_keys" to NO_PARENTS,
            "api_model_configs" to API_MODEL_CONFIG_PARENTS,
            "local_models" to NO_PARENTS,
            "utility_models" to NO_PARENTS,
            "local_model_configs" to LOCAL_MODEL_CONFIG_PARENTS,
            "default_models" to DEFAULT_MODEL_PARENTS,
            "tts_providers" to NO_PARENTS,
            "live_voice_providers" to NO_PARENTS,
            "media_providers" to NO_PARENTS,
            "studio_albums" to NO_PARENTS,
            "studio_gallery" to STUDIO_GALLERY_PARENTS,
            "search_tool_settings" to NO_PARENTS,
        )

    fun collectionPaths(): Set<String> = GRAPH.keys

    fun requiredParents(
        collectionPath: String,
        sourceData: Map<String, Any?>,
    ): List<ParentRef> = GRAPH[collectionPath]?.invoke(sourceData) ?: emptyList()

    fun parentRefsFromSource(
        collectionPath: String,
        source: Map<String, Any?>,
    ): List<ParentRef> = requiredParents(collectionPath, source)

    /**
     * True when [default_models] references at least one FK parent document that is absent from
     * Firestore. Such events must be skipped — the slot assignment cannot be applied without its
     * referenced provider/config row.
     */
    suspend fun defaultModelsMissingReferencedParent(
        userId: String,
        source: Map<String, Any?>,
        sourceDocuments: FirestoreSyncSourceDocumentStore,
    ): Boolean =
        parentRefsFromSource("default_models", source).any { parent ->
            sourceDocuments.getDocument("users/$userId/${parent.collectionPath}/${parent.entityId}") == null
        }

    private fun firstNonBlankString(
        source: Map<String, Any?>,
        vararg keys: String,
    ): String? {
        for (key in keys) {
            val value = source[key] as? String
            if (!value.isNullOrBlank()) return value
        }
        return null
    }
}
