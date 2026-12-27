package com.browntowndev.enclave.core.infrastructure.data.security

internal fun SensitivePersistenceSelfHealer.repair(
    owner: String,
    field: String,
    entityId: String,
    value: String,
): String =
    requireEncrypted(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        entityId = entityId,
        value = value,
    ) ?: value

internal fun SensitivePersistenceSelfHealer.repairNullable(
    owner: String,
    field: String,
    entityId: String,
    value: String?,
): String? =
    requireEncrypted(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        entityId = entityId,
        value = value,
    )

internal fun SensitivePersistenceSelfHealer.decrypt(
    owner: String,
    field: String,
    entityId: String,
    value: String,
    readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
): String =
    decryptForRead(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        entityId = entityId,
        value = value,
        readRepairs = readRepairs,
    ) ?: ""

internal fun SensitivePersistenceSelfHealer.decryptNullable(
    owner: String,
    field: String,
    entityId: String,
    value: String?,
    readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
): String? =
    decryptForRead(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        entityId = entityId,
        value = value,
        readRepairs = readRepairs,
    )

@Suppress("LongParameterList")
internal fun SensitivePersistenceSelfHealer.decryptWithLegacy(
    owner: String,
    field: String,
    entityId: String,
    value: String,
    legacyOwnersAndFields: List<Pair<String, String>>,
    readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
): String =
    decryptForReadWithLegacyFallback(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        legacyRefs = legacyOwnersAndFields.map { (o, f) -> SensitiveFieldRef(o, f, PersistenceBoundary.ROOM) },
        entityId = entityId,
        value = value,
        readRepairs = readRepairs,
    ) ?: ""

@Suppress("LongParameterList")
internal fun SensitivePersistenceSelfHealer.decryptNullableWithLegacy(
    owner: String,
    field: String,
    entityId: String,
    value: String?,
    legacyOwnersAndFields: List<Pair<String, String>>,
    readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
): String? =
    decryptForReadWithLegacyFallback(
        ref = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM),
        legacyRefs = legacyOwnersAndFields.map { (o, f) -> SensitiveFieldRef(o, f, PersistenceBoundary.ROOM) },
        entityId = entityId,
        value = value,
        readRepairs = readRepairs,
    )
