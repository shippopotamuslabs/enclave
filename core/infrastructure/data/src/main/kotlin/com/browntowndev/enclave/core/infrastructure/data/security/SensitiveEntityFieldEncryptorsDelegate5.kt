package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity

internal class SensitiveEntityFieldEncryptorsDelegate5 {
    fun encrypt(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryItemEntity =
        entity.copy(
            title = healer.repair(LIBRARY_ITEM_OWNER, "title", entity.id, entity.title),
            localUri = healer.repair(LIBRARY_ITEM_OWNER, "localUri", entity.id, entity.localUri),
            previewUri = healer.repairNullable(LIBRARY_ITEM_OWNER, "previewUri", entity.id, entity.previewUri),
            remoteUrl = healer.repairNullable(LIBRARY_ITEM_OWNER, "remoteUrl", entity.id, entity.remoteUrl),
            remotePreviewUrl = healer.repairNullable(LIBRARY_ITEM_OWNER, "remotePreviewUrl", entity.id, entity.remotePreviewUrl),
            stagingRemoteUrl = healer.repairNullable(LIBRARY_ITEM_OWNER, "stagingRemoteUrl", entity.id, entity.stagingRemoteUrl),
            prompt = healer.repairNullable(LIBRARY_ITEM_OWNER, "prompt", entity.id, entity.prompt),
            documentJson = healer.repairNullable(LIBRARY_ITEM_OWNER, "documentJson", entity.id, entity.documentJson),
            author = healer.repairNullable(LIBRARY_ITEM_OWNER, "author", entity.id, entity.author),
            extractedText = healer.repairNullable(LIBRARY_ITEM_OWNER, "extractedText", entity.id, entity.extractedText),
        )

    fun decrypt(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryItemEntity =
        decryptDocumentFields(
            decryptMediaFields(entity, healer, readRepairs),
            healer,
            readRepairs,
        )

    private fun decryptMediaFields(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): LibraryItemEntity {
        val d = { field: String, value: String? ->
            LibraryLegacyAadRegistry.decryptField(
                healer = healer,
                binding = RoomFieldBinding(LIBRARY_ITEM_OWNER, field, entity.id),
                value = value,
                readRepairs = readRepairs,
            )
        }
        return entity.copy(
            title = d("title", entity.title) ?: "",
            localUri = d("localUri", entity.localUri) ?: "",
            previewUri = healer.decryptNullable(LIBRARY_ITEM_OWNER, "previewUri", entity.id, entity.previewUri, readRepairs),
            remoteUrl = d("remoteUrl", entity.remoteUrl),
            remotePreviewUrl = d("remotePreviewUrl", entity.remotePreviewUrl),
            stagingRemoteUrl = d("stagingRemoteUrl", entity.stagingRemoteUrl),
            prompt = d("prompt", entity.prompt),
        )
    }

    private fun decryptDocumentFields(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): LibraryItemEntity {
        val d = { field: String, value: String? ->
            LibraryLegacyAadRegistry.decryptField(
                healer = healer,
                binding = RoomFieldBinding(LIBRARY_ITEM_OWNER, field, entity.id),
                value = value,
                readRepairs = readRepairs,
            )
        }
        return entity.copy(
            documentJson = d("documentJson", entity.documentJson),
            author = d("author", entity.author),
            extractedText = healer.decryptNullable(LIBRARY_ITEM_OWNER, "extractedText", entity.id, entity.extractedText, readRepairs),
        )
    }

    fun encrypt(
        entity: ProfileCorpusConversationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileCorpusConversationEntity =
        entity.copy(
            title = healer.repair("ProfileCorpusConversationEntity", "title", entity.id, entity.title),
            embeddingSeedText =
                healer.repair(
                    "ProfileCorpusConversationEntity",
                    "embeddingSeedText",
                    entity.id,
                    entity.embeddingSeedText,
                ),
        )

    fun decrypt(
        entity: ProfileCorpusConversationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileCorpusConversationEntity =
        entity.copy(
            title = healer.decrypt("ProfileCorpusConversationEntity", "title", entity.id, entity.title, readRepairs),
            embeddingSeedText =
                healer.decrypt(
                    "ProfileCorpusConversationEntity",
                    "embeddingSeedText",
                    entity.id,
                    entity.embeddingSeedText,
                    readRepairs,
                ),
        )

    private companion object {
        const val LIBRARY_ITEM_OWNER = LibraryLegacyAadRegistry.ITEM_OWNER
    }
}
