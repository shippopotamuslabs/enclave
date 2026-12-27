package com.browntowndev.enclave.core.infrastructure.data.security

internal data class RoomFieldBinding(
    val owner: String,
    val field: String,
    val entityId: String,
)

internal object LibraryLegacyAadRegistry {
    const val FOLDER_OWNER = "LibraryFolderEntity"
    const val ITEM_OWNER = "LibraryItemEntity"

    private val legacyMappings: Map<Pair<String, String>, List<SensitiveFieldRef>> =
        mapOf(
            (FOLDER_OWNER to "name") to listOf(roomRef("StudioAlbumEntity", "name")),
            (ITEM_OWNER to "title") to listOf(roomRef("DocumentEntity", "title"), roomRef("StudioMediaEntity", "prompt")),
            (ITEM_OWNER to "localUri") to listOf(roomRef("StudioMediaEntity", "mediaUri")),
            (ITEM_OWNER to "remoteUrl") to listOf(roomRef("StudioMediaEntity", "remoteUrl")),
            (ITEM_OWNER to "remotePreviewUrl") to listOf(roomRef("StudioMediaEntity", "remoteThumbnailUrl")),
            (ITEM_OWNER to "stagingRemoteUrl") to listOf(roomRef("StudioMediaEntity", "stagingRemoteUrl")),
            (ITEM_OWNER to "prompt") to listOf(roomRef("StudioMediaEntity", "prompt")),
            (ITEM_OWNER to "documentJson") to listOf(roomRef("DocumentEntity", "json")),
            (ITEM_OWNER to "author") to listOf(roomRef("DocumentEntity", "author")),
        )

    fun legacyRefsFor(
        owner: String,
        field: String,
    ): List<SensitiveFieldRef> = legacyMappings[owner to field].orEmpty()

    fun primaryRef(
        owner: String,
        field: String,
    ): SensitiveFieldRef = roomRef(owner, field)

    fun decryptField(
        healer: SensitivePersistenceSelfHealer,
        binding: RoomFieldBinding,
        value: String?,
        sourceSide: String = PersistenceBoundary.ROOM.name,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): String? =
        healer.decryptForReadWithLegacyFallback(
            ref = primaryRef(binding.owner, binding.field),
            legacyRefs = legacyRefsFor(binding.owner, binding.field),
            entityId = binding.entityId,
            value = value,
            sourceSide = sourceSide,
            readRepairs = readRepairs,
        )

    fun encryptField(
        healer: SensitivePersistenceSelfHealer,
        binding: RoomFieldBinding,
        value: String?,
        sourceSide: String = PersistenceBoundary.ROOM.name,
    ): String? =
        healer.requireEncrypted(
            ref = primaryRef(binding.owner, binding.field),
            entityId = binding.entityId,
            value = value,
            sourceSide = sourceSide,
        )

    private fun roomRef(
        owner: String,
        field: String,
    ): SensitiveFieldRef = SensitiveFieldRef(owner, field, PersistenceBoundary.ROOM)
}
