package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity

internal class SensitiveEntityFieldEncryptorsDelegate1 {
    fun encrypt(
        entity: ChatEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ChatEntity = entity.copy(name = healer.repair("ChatEntity", "name", entity.id.value, entity.name))

    fun decrypt(
        entity: ChatEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ChatEntity = entity.copy(name = healer.decrypt("ChatEntity", "name", entity.id.value, entity.name, readRepairs))

    fun encrypt(
        entity: MessageEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageEntity =
        entity.copy(
            content = healer.repair("MessageEntity", "content", entity.id.value, entity.content),
            imageUrisJson = healer.repairNullable("MessageEntity", "imageUrisJson", entity.id.value, entity.imageUrisJson),
            thinkingRaw = healer.repairNullable("MessageEntity", "thinkingRaw", entity.id.value, entity.thinkingRaw),
            artifactsJson = healer.repairNullable("MessageEntity", "artifactsJson", entity.id.value, entity.artifactsJson),
            generatedMediaUrisJson =
                healer.repairNullable("MessageEntity", "generatedMediaUrisJson", entity.id.value, entity.generatedMediaUrisJson),
            generatedMediaAssetIdsJson =
                healer.repairNullable(
                    "MessageEntity",
                    "generatedMediaAssetIdsJson",
                    entity.id.value,
                    entity.generatedMediaAssetIdsJson,
                ),
            generatedMediaPromptsJson =
                healer.repairNullable("MessageEntity", "generatedMediaPromptsJson", entity.id.value, entity.generatedMediaPromptsJson),
        )

    fun decrypt(
        entity: MessageEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageEntity =
        entity.copy(
            content = healer.decrypt("MessageEntity", "content", entity.id.value, entity.content, readRepairs),
            imageUrisJson = healer.decryptNullable("MessageEntity", "imageUrisJson", entity.id.value, entity.imageUrisJson, readRepairs),
            thinkingRaw = healer.decryptNullable("MessageEntity", "thinkingRaw", entity.id.value, entity.thinkingRaw, readRepairs),
            artifactsJson = healer.decryptNullable("MessageEntity", "artifactsJson", entity.id.value, entity.artifactsJson, readRepairs),
            generatedMediaUrisJson =
                healer.decryptNullable(
                    "MessageEntity",
                    "generatedMediaUrisJson",
                    entity.id.value,
                    entity.generatedMediaUrisJson,
                    readRepairs,
                ),
            generatedMediaAssetIdsJson =
                healer.decryptNullable(
                    "MessageEntity",
                    "generatedMediaAssetIdsJson",
                    entity.id.value,
                    entity.generatedMediaAssetIdsJson,
                    readRepairs,
                ),
            generatedMediaPromptsJson =
                healer.decryptNullable(
                    "MessageEntity",
                    "generatedMediaPromptsJson",
                    entity.id.value,
                    entity.generatedMediaPromptsJson,
                    readRepairs,
                ),
        )

    fun encrypt(
        entity: ChatSummaryEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ChatSummaryEntity = entity.copy(content = healer.repair("ChatSummaryEntity", "content", entity.chatId.value, entity.content))

    fun decrypt(
        entity: ChatSummaryEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ChatSummaryEntity =
        entity.copy(content = healer.decrypt("ChatSummaryEntity", "content", entity.chatId.value, entity.content, readRepairs))

    fun encrypt(
        entity: MemoriesEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MemoriesEntity = entity.copy(content = healer.repair("MemoriesEntity", "content", entity.id, entity.content))

    fun decrypt(
        entity: MemoriesEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MemoriesEntity = entity.copy(content = healer.decrypt("MemoriesEntity", "content", entity.id, entity.content, readRepairs))
}
