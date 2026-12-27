package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity

internal class SensitiveEntityFieldEncryptorsDelegate4 {
    fun encrypt(
        entity: MediaProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MediaProviderEntity =
        entity.copy(
            displayName = healer.repair("MediaProviderEntity", "displayName", entity.id, entity.displayName),
            modelName = healer.repairNullable("MediaProviderEntity", "modelName", entity.id, entity.modelName),
            baseUrl = healer.repairNullable("MediaProviderEntity", "baseUrl", entity.id, entity.baseUrl),
        )

    fun decrypt(
        entity: MediaProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MediaProviderEntity =
        entity.copy(
            displayName = healer.decrypt("MediaProviderEntity", "displayName", entity.id, entity.displayName, readRepairs),
            modelName = healer.decryptNullable("MediaProviderEntity", "modelName", entity.id, entity.modelName, readRepairs),
            baseUrl = healer.decryptNullable("MediaProviderEntity", "baseUrl", entity.id, entity.baseUrl, readRepairs),
        )

    fun encrypt(
        entity: ApiCredentialsEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ApiCredentialsEntity =
        entity.copy(
            displayName = healer.repair("ApiCredentialsEntity", "displayName", entity.id.value, entity.displayName),
            baseUrl = healer.repairNullable("ApiCredentialsEntity", "baseUrl", entity.id.value, entity.baseUrl),
        )

    fun decrypt(
        entity: ApiCredentialsEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ApiCredentialsEntity =
        entity.copy(
            displayName = healer.decrypt("ApiCredentialsEntity", "displayName", entity.id.value, entity.displayName, readRepairs),
            baseUrl = healer.decryptNullable("ApiCredentialsEntity", "baseUrl", entity.id.value, entity.baseUrl, readRepairs),
        )

    fun encrypt(
        entity: LibraryFolderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryFolderEntity =
        entity.copy(
            name =
                healer.repair(
                    owner = LibraryLegacyAadRegistry.FOLDER_OWNER,
                    field = "name",
                    entityId = entity.id,
                    value = entity.name,
                ),
        )

    fun decrypt(
        entity: LibraryFolderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryFolderEntity =
        entity.copy(
            name =
                LibraryLegacyAadRegistry.decryptField(
                    healer = healer,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.FOLDER_OWNER, "name", entity.id),
                    value = entity.name,
                    readRepairs = readRepairs,
                ) ?: "",
        )
}
