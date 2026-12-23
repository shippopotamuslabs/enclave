package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.encryptedForFirestore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getEncryptedField
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.google.firebase.firestore.DocumentSnapshot

/**
 * The Firestore field set shared by the TTS and live-voice provider sync
 * handlers (ENC-942). The two entities are field-identical, so the wire
 * mapping lives here once; each handler keeps only its entity conversion,
 * DAO, and collection path.
 */
internal data class VoiceProviderSyncFields(
    val displayName: String,
    val provider: ApiProvider,
    val voiceName: String,
    val modelName: String?,
    val baseUrl: String?,
    val credentialAlias: String,
    val updatedAt: Long,
    val deleted: Boolean,
)

internal fun TtsProviderEntity.toVoiceProviderFields() =
    VoiceProviderSyncFields(
        displayName = displayName,
        provider = provider,
        voiceName = voiceName,
        modelName = modelName,
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        updatedAt = updatedAt,
        deleted = deleted,
    )

internal fun LiveVoiceProviderEntity.toVoiceProviderFields() =
    VoiceProviderSyncFields(
        displayName = displayName,
        provider = provider,
        voiceName = voiceName,
        modelName = modelName,
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        updatedAt = updatedAt,
        deleted = deleted,
    )

internal object VoiceProviderSyncMapping {
    fun toFirestore(
        ctx: FirestoreSyncContext,
        collectionPath: String,
        entityId: String,
        fields: VoiceProviderSyncFields,
    ): Map<String, Any?> =
        mapOf(
            "display_name" to fields.displayName.encryptedForFirestore(ctx, collectionPath, entityId, "display_name"),
            "provider" to fields.provider.name,
            "voice_name" to fields.voiceName.encryptedForFirestore(ctx, collectionPath, entityId, "voice_name"),
            "model_name" to fields.modelName?.let { it.encryptedForFirestore(ctx, collectionPath, entityId, "model_name") },
            "base_url" to fields.baseUrl?.let { it.encryptedForFirestore(ctx, collectionPath, entityId, "base_url") },
            "credential_alias" to fields.credentialAlias,
            "updated_at" to fields.updatedAt,
            "deleted" to fields.deleted,
        )

    fun fromFirestore(
        ctx: FirestoreSyncContext,
        doc: DocumentSnapshot,
    ): VoiceProviderSyncFields =
        VoiceProviderSyncFields(
            displayName = doc.getEncryptedField(ctx, "display_name") ?: "",
            provider = ApiProvider.valueOf(doc.getString("provider") ?: "OPENAI"),
            voiceName = doc.getEncryptedField(ctx, "voice_name") ?: "",
            modelName = doc.getEncryptedField(ctx, "model_name"),
            baseUrl = doc.getEncryptedField(ctx, "base_url"),
            credentialAlias = doc.getString("credential_alias") ?: "",
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )
}
