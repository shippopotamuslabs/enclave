package com.browntowndev.enclave.domain.model.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LibrarySyncStateTest {
    @Test
    fun fromStorageValue_roundTripsAllEntries() {
        LibrarySyncState.entries.forEach { state ->
            assertEquals(state, LibrarySyncState.fromStorageValue(state.storageValue))
        }
    }

    @Test
    fun fromStorageValue_unknownValueFallsBackToLocalOnly() {
        assertEquals(LibrarySyncState.LOCAL_ONLY, LibrarySyncState.fromStorageValue("MYSTERY_STATE"))
        assertEquals(LibrarySyncState.LOCAL_ONLY, LibrarySyncState.fromStorageValue(""))
    }
}
