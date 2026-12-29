package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity

/** Encryptor delegate for the ENC-1088 interactive state record. */
internal class SensitiveEntityFieldEncryptorsDelegate7 {
    fun encrypt(
        entity: LibraryItemStateEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryItemStateEntity =
        entity.copy(
            stateJson = healer.repairNullable("LibraryItemStateEntity", "stateJson", entity.itemId, entity.stateJson),
        )

    fun decrypt(
        entity: LibraryItemStateEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryItemStateEntity =
        entity.copy(
            stateJson =
                healer.decryptNullable("LibraryItemStateEntity", "stateJson", entity.itemId, entity.stateJson, readRepairs),
        )
}
