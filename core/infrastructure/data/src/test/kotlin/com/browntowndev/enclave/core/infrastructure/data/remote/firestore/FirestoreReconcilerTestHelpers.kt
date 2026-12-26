@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for Firebase Firestore SDK types (QuerySnapshot / CollectionReference / Query), which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Source
import io.mockk.every
import io.mockk.mockk

internal fun firestoreQuerySnapshotOf(
    documents: List<DocumentSnapshot>,
    fromCache: Boolean = false,
): QuerySnapshot {
    val metadata = mockk<SnapshotMetadata>(relaxed = true)
    every { metadata.isFromCache } returns fromCache
    val snapshot = mockk<QuerySnapshot>(relaxed = true)
    every { snapshot.metadata } returns metadata
    every { snapshot.documents } returns documents
    every { snapshot.size() } returns documents.size
    return snapshot
}

internal fun firestoreCollectionOf(snapshot: QuerySnapshot): CollectionReference {
    val query = mockk<Query>(relaxed = true)
    every { query.get(Source.SERVER) } returns Tasks.forResult(snapshot)
    val collection = mockk<CollectionReference>(relaxed = true)
    every { collection.limit(any()) } returns query
    return collection
}
