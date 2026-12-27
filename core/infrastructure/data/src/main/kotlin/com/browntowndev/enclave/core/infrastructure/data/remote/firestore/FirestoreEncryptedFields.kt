package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRefMapping
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.google.firebase.firestore.DocumentSnapshot

internal fun String.encryptedForFirestore(
    ctx: FirestoreSyncContext,
    collectionPath: String,
    entityId: String,
    firestoreSnakeField: String,
): String =
    ctx.sensitiveSelfHealer.requireEncrypted(
        ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, firestoreSnakeField),
        entityId = entityId,
        value = this,
        sourceSide = "ROOM",
    ) ?: this

/**
 * Decrypts a field stored in Room under [roomOwner]/[roomField] (falling back to legacy AADs if
 * provided) and re-encrypts it under the Firestore collection's wire AAD so existing remote
 * documents stay compatible.
 */
@Suppress("LongParameterList")
internal fun String.reencryptForFirestore(
    ctx: FirestoreSyncContext,
    roomOwner: String,
    roomField: String,
    legacyRoomRefs: List<Pair<String, String>>,
    collectionPath: String,
    entityId: String,
    firestoreSnakeField: String,
): String {
    val plaintext =
        ctx.sensitiveSelfHealer.decryptForReadWithLegacyFallback(
            ref = SensitiveFieldRef(roomOwner, roomField, PersistenceBoundary.ROOM),
            legacyRefs = legacyRoomRefs.map { (o, f) -> SensitiveFieldRef(o, f, PersistenceBoundary.ROOM) },
            entityId = entityId,
            value = this,
            sourceSide = "ROOM",
        ) ?: return this
    return ctx.sensitiveSelfHealer.requireEncrypted(
        ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, firestoreSnakeField),
        entityId = entityId,
        value = plaintext,
        sourceSide = "ROOM",
    ) ?: plaintext
}

internal fun DocumentSnapshot.getEncryptedField(
    ctx: FirestoreSyncContext,
    field: String,
): String? {
    val collectionPath = reference.parent.id
    val stringValue = getString(field)
    if (!stringValue.isNullOrEmpty()) {
        return ctx.sensitiveSelfHealer.requireEncrypted(
            ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field),
            entityId = id,
            value = stringValue,
            sourceSide = "FIRESTORE",
        )
    }
    return getBlob(field)?.toBytes()?.takeIf { it.isNotEmpty() }?.decodeToString()
}

/**
 * Reads a Firestore-encrypted field and re-encrypts it under the Room [roomOwner]/[roomField] AAD
 * so synced rows written to Room match local persistence encryption.
 */
internal fun DocumentSnapshot.getEncryptedFieldForRoom(
    ctx: FirestoreSyncContext,
    field: String,
    roomOwner: String,
    roomField: String,
): String? {
    val collectionPath = reference.parent.id
    val raw = getEncryptedField(ctx, field) ?: return null
    val plaintext =
        ctx.sensitiveSelfHealer.decryptForRead(
            ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field),
            entityId = id,
            value = raw,
            sourceSide = "FIRESTORE",
        ) ?: return null
    return ctx.sensitiveSelfHealer.requireEncrypted(
        ref = SensitiveFieldRef(roomOwner, roomField, PersistenceBoundary.ROOM),
        entityId = id,
        value = plaintext,
        sourceSide = "FIRESTORE",
    ) ?: plaintext
}
