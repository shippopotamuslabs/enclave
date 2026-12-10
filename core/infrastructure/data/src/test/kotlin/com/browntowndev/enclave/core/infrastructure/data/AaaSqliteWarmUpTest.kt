package com.browntowndev.enclave.core.infrastructure.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Cheap SQLite warm-up (ENC-253). The open stays inside the test (ENC-400).
 * This class has one method, and the open is the assertion, so a class-scoped
 * database would not change it.
 *
 * Fork assignment is round-robin, so this class primes only the JVM that
 * runs it. [SqliteSandboxPrimeApplication] loads native SQLite in every
 * sandbox before the first test method.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AaaSqliteWarmUpTest {
    @Test
    fun `warm up opens in-memory SQLite database`() {
        val database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
        try {
            assertTrue(database.openHelper.writableDatabase.isOpen)
        } finally {
            database.close()
        }
    }
}
