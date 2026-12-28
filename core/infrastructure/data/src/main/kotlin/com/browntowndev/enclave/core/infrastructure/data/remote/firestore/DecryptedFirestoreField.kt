package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

internal sealed interface DecryptedFirestoreField {
    data object Absent : DecryptedFirestoreField

    data class Value(
        val plaintext: String,
    ) : DecryptedFirestoreField

    data object Failed : DecryptedFirestoreField
}
