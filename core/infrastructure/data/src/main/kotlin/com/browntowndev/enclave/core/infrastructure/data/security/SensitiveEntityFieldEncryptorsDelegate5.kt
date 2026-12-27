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
    ): LibraryItemEntity =
        entity.copy(
            title =
                healer.decryptWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "title",
                    entity.id,
                    entity.title,
                    listOf("DocumentEntity" to "title", "StudioMediaEntity" to "prompt"),
                    readRepairs,
                ),
            localUri =
                healer.decryptWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "localUri",
                    entity.id,
                    entity.localUri,
                    listOf("StudioMediaEntity" to "mediaUri"),
                    readRepairs,
                ),
            previewUri = healer.decryptNullable(LIBRARY_ITEM_OWNER, "previewUri", entity.id, entity.previewUri, readRepairs),
            remoteUrl =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "remoteUrl",
                    entity.id,
                    entity.remoteUrl,
                    listOf("StudioMediaEntity" to "remoteUrl"),
                    readRepairs,
                ),
            remotePreviewUrl =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "remotePreviewUrl",
                    entity.id,
                    entity.remotePreviewUrl,
                    listOf("StudioMediaEntity" to "remoteThumbnailUrl"),
                    readRepairs,
                ),
            stagingRemoteUrl =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "stagingRemoteUrl",
                    entity.id,
                    entity.stagingRemoteUrl,
                    listOf("StudioMediaEntity" to "stagingRemoteUrl"),
                    readRepairs,
                ),
            prompt =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "prompt",
                    entity.id,
                    entity.prompt,
                    listOf("StudioMediaEntity" to "prompt"),
                    readRepairs,
                ),
        )

    private fun decryptDocumentFields(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): LibraryItemEntity =
        entity.copy(
            documentJson =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "documentJson",
                    entity.id,
                    entity.documentJson,
                    listOf("DocumentEntity" to "json"),
                    readRepairs,
                ),
            author =
                healer.decryptNullableWithLegacy(
                    LIBRARY_ITEM_OWNER,
                    "author",
                    entity.id,
                    entity.author,
                    listOf("DocumentEntity" to "author"),
                    readRepairs,
                ),
            extractedText = healer.decryptNullable(LIBRARY_ITEM_OWNER, "extractedText", entity.id, entity.extractedText, readRepairs),
        )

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
        const val LIBRARY_ITEM_OWNER = "LibraryItemEntity"
    }
}
