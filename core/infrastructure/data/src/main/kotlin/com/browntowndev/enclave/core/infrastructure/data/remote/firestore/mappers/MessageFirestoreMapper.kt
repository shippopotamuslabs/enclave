package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers

import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getEncryptedField
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.google.firebase.firestore.DocumentSnapshot

internal object MessageFirestoreMapper {
    /**
     * Durable terminal states (COMPLETE/FAILED/CANCELLED, slice G) round-trip
     * as-is. Transient generation states clamp to COMPLETE (see call site).
     * An unknown/future value logs and reads as PROCESSING so the reconciler
     * resolves it — never silently COMPLETE (E20).
     */
    private fun readMessageState(doc: DocumentSnapshot): MessageState {
        // Absent field (legacy/imported doc) stays COMPLETE: pre-slice-G
        // writers only persisted finished rows, so absence means finished,
        // not unknown. A present-but-unknown value is the E20 case below.
        val raw = doc.getString("message_state") ?: return MessageState.COMPLETE
        val parsed = MessageState.parseOrNull(raw)
        if (parsed == null) {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "Message ${doc.id} unknown message_state '$raw', reading as PROCESSING for reconciliation",
            )
            return MessageState.PROCESSING
        }
        return if (parsed.isTerminal) parsed else MessageState.COMPLETE
    }

    fun fromDocument(
        ctx: FirestoreSyncContext,
        doc: DocumentSnapshot,
    ): MessageEntity? {
        val chatIdStr = doc.getString("chat_id")
        if (chatIdStr.isNullOrBlank()) return null
        val content = doc.getEncryptedField(ctx, "content") ?: ""

        return MessageEntity(
            id = MessageId(doc.id),
            chatId = ChatId(chatIdStr),
            content = content,
            role = Role.fromApiValue(doc.getString("role") ?: "user"),
            userMessageId = doc.getString("user_message_id")?.takeIf { it.isNotBlank() }?.let { MessageId(it) },
            imageUrisJson = doc.getEncryptedField(ctx, "image_uris_json"),
            // Clamp transient generation states (PROCESSING/THINKING/GENERATING/ENGINE_LOADING)
            // to COMPLETE: they are only meaningful during the live session that wrote them.
            // Restoring them as-is would resurrect the "stop" icon on chats opened in a new session.
            messageState = readMessageState(doc),
            failureKind = doc.getString("failure_kind")?.takeIf { it.isNotBlank() },
            failureCorrelationId = doc.getString("failure_correlation_id")?.takeIf { it.isNotBlank() },
            createdAt = doc.getLong("created_at") ?: 0L,
            modelType = doc.getString("model_type")?.let { ModelType.fromApiValue(it) },
            thinkingDurationSeconds = doc.getLong("thinking_duration_seconds"),
            thinkingRaw = doc.getEncryptedField(ctx, "thinking_raw"),
            thinkingStartTime = doc.getLong("thinking_start_time"),
            thinkingEndTime = doc.getLong("thinking_end_time"),
            pipelineStep =
                doc.getString("pipeline_step")?.let { stepStr ->
                    PipelineStep.entries.find { it.name == stepStr }
                },
            artifactsJson = doc.getEncryptedField(ctx, "artifacts_json"),
            generatedMediaUrisJson = doc.getEncryptedField(ctx, "generated_media_uris_json"),
            generatedMediaAssetIdsJson = doc.getEncryptedField(ctx, "generated_media_asset_ids_json"),
            generatedMediaTypesJson = doc.getString("generated_media_types_json"),
            generatedMediaPromptsJson = doc.getEncryptedField(ctx, "generated_media_prompts_json"),
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
            pendingSync = 0,
        )
    }
}
