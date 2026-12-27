package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRefMapping
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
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

internal fun String.reencryptForFirestore(
    ctx: FirestoreSyncContext,
    binding: RoomFieldBinding,
    collectionPath: String,
    firestoreSnakeField: String,
): String {
    val plaintext =
        LibraryLegacyAadRegistry.decryptField(
            healer = ctx.sensitiveSelfHealer,
            binding = binding,
            value = this,
            sourceSide = PersistenceBoundary.ROOM.name,
        ) ?: throw IllegalStateException(
            "Failed to decrypt Room field ${binding.owner}.${binding.field} " +
                "for entity=${binding.entityId} before upload to $collectionPath.$firestoreSnakeField",
        )
    return ctx.sensitiveSelfHealer.requireEncrypted(
        ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, firestoreSnakeField),
        entityId = binding.entityId,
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

internal fun DocumentSnapshot.getDecryptedFirestoreField(
    ctx: FirestoreSyncContext,
    field: String,
): DecryptedFirestoreField {
    val collectionPath = reference.parent.id
    val raw = getEncryptedField(ctx, field) ?: return DecryptedFirestoreField.Absent
    val plaintext =
        ctx.sensitiveSelfHealer.decryptForRead(
            ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field),
            entityId = id,
            value = raw,
            sourceSide = "FIRESTORE",
        ) ?: return DecryptedFirestoreField.Failed
    return DecryptedFirestoreField.Value(plaintext)
}
