package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaEntity

internal class SensitiveEntityFieldEncryptorsDelegate5 {
    fun encrypt(
        entity: StudioMediaEntity,
        healer: SensitivePersistenceSelfHealer,
    ): StudioMediaEntity =
        entity.copy(
            prompt = healer.repair("StudioMediaEntity", "prompt", entity.id, entity.prompt),
            mediaUri = healer.repair("StudioMediaEntity", "mediaUri", entity.id, entity.mediaUri),
            remoteUrl = healer.repairNullable("StudioMediaEntity", "remoteUrl", entity.id, entity.remoteUrl),
            remoteThumbnailUrl = healer.repairNullable("StudioMediaEntity", "remoteThumbnailUrl", entity.id, entity.remoteThumbnailUrl),
            stagingRemoteUrl = healer.repairNullable("StudioMediaEntity", "stagingRemoteUrl", entity.id, entity.stagingRemoteUrl),
        )

    fun decrypt(
        entity: StudioMediaEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): StudioMediaEntity =
        entity.copy(
            prompt = healer.decrypt("StudioMediaEntity", "prompt", entity.id, entity.prompt, readRepairs),
            mediaUri = healer.decrypt("StudioMediaEntity", "mediaUri", entity.id, entity.mediaUri, readRepairs),
            remoteUrl = healer.decryptNullable("StudioMediaEntity", "remoteUrl", entity.id, entity.remoteUrl, readRepairs),
            remoteThumbnailUrl =
                healer.decryptNullable(
                    "StudioMediaEntity",
                    "remoteThumbnailUrl",
                    entity.id,
                    entity.remoteThumbnailUrl,
                    readRepairs,
                ),
            stagingRemoteUrl =
                healer.decryptNullable(
                    "StudioMediaEntity",
                    "stagingRemoteUrl",
                    entity.id,
                    entity.stagingRemoteUrl,
                    readRepairs,
                ),
        )

    fun encrypt(
        entity: DocumentEntity,
        healer: SensitivePersistenceSelfHealer,
    ): DocumentEntity =
        entity.copy(
            json = healer.repair("DocumentEntity", "json", entity.id, entity.json),
            title = healer.repair("DocumentEntity", "title", entity.id, entity.title),
            author = healer.repairNullable("DocumentEntity", "author", entity.id, entity.author),
        )

    fun decrypt(
        entity: DocumentEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): DocumentEntity =
        entity.copy(
            json = healer.decrypt("DocumentEntity", "json", entity.id, entity.json, readRepairs),
            title = healer.decrypt("DocumentEntity", "title", entity.id, entity.title, readRepairs),
            author = healer.decryptNullable("DocumentEntity", "author", entity.id, entity.author, readRepairs),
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
}
