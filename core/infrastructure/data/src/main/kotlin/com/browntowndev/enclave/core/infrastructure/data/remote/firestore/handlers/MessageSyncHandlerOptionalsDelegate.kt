package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*

internal class MessageSyncHandlerOptionalsDelegate(
    private val ctx: FirestoreSyncContext,
    private val collectionPath: String,
) {
    fun putLeadingPlainOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.createdAt?.let { msgData["created_at"] = it }
        entity.modelType?.let { msgData["model_type"] = it.name }
        entity.userMessageId?.let { msgData["user_message_id"] = it.value }
    }

    fun putEncryptedOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.thinkingRaw?.let {
            msgData["thinking_raw"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "thinking_raw")
        }
        // thinking_start_time / thinking_end_time / pipeline_step sit between
        // thinking_raw and artifacts_json in the original field order.
        putThinkingTimingOptionals(msgData, entity)
        entity.artifactsJson?.let {
            msgData["artifacts_json"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "artifacts_json")
        }
        entity.generatedMediaUrisJson?.let {
            msgData["generated_media_uris_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_uris_json")
        }
        entity.generatedMediaAssetIdsJson?.let {
            msgData["generated_media_asset_ids_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_asset_ids_json")
        }
    }

    fun putThinkingTimingOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.thinkingStartTime?.let { msgData["thinking_start_time"] = it }
        entity.thinkingEndTime?.let { msgData["thinking_end_time"] = it }
        entity.pipelineStep?.let { msgData["pipeline_step"] = it.name }
    }

    fun putTrailingPlainOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.generatedMediaTypesJson?.let { msgData["generated_media_types_json"] = it }
    }
}
