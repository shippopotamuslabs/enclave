package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

/**
 * Dependency-ordered collection scan shared by entity reconciliation and the Functions
 * backfill callable ([BACKFILL_COLLECTION_ORDER] in `syncEventFeed.ts`).
 */
internal object FirestoreSyncCollectionOrder {
    val reconciliationOrder: List<String> =
        listOf(
            "chats",
            "memories",
            "api_credentials",
            "api_keys",
            "local_models",
            "utility_models",
            "tts_providers",
            "live_voice_providers",
            "media_providers",
            "studio_albums",
            "messages",
            "chat_summaries",
            "message_files",
            "web_search_sources",
            "message_transcript_segments",
            "message_inference_telemetry",
            "vision_analysis",
            "documents",
            "library_item_states",
            "local_model_configs",
            "api_model_configs",
            "default_models",
            "studio_gallery",
        )

    /** Bounded collection token for telemetry: the path when it is a known collection, else "unknown". */
    fun boundedCollectionPath(collectionPath: String): String = if (collectionPath in reconciliationOrder) collectionPath else "unknown"
}
