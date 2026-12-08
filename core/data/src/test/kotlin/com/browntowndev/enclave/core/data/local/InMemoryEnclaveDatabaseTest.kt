package com.browntowndev.enclave.core.data.local

import com.browntowndev.enclave.core.data.repository.createInMemoryEnclaveDatabase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.concurrent.ConcurrentHashMap

/**
 * One in-memory [EnclaveDatabase] for each concrete test class (ENC-400).
 *
 * [prepareInMemoryEnclaveDatabase] opens it on the first test and clears it
 * before every later test. That method runs on the Robolectric test thread,
 * after instrumentation is registered. [InMemoryEnclaveDatabaseExtension]
 * closes it after the class. Declare that extension next to
 * [tech.apter.junit.jupiter.robolectric.RobolectricExtension]; the Apter
 * runner does not apply an [ExtendWith] inherited from this base.
 *
 * The type lives in `:core:data` test sources because it names
 * [EnclaveDatabase]. `:core:testing` already sits under `:core:data` and
 * cannot take that dependency. `contracts/UNIT_TESTING.md` is unchanged
 * until the contract owner waives an edit.
 */
@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
abstract class InMemoryEnclaveDatabaseTest {
    @BeforeEach
    fun prepareInMemoryEnclaveDatabase() {
        val key = javaClass
        val existing = openDatabases[key]
        if (existing == null) {
            openDatabases[key] = createInMemoryEnclaveDatabase()
        } else {
            existing.clearForNextTest()
        }
    }

    protected fun currentInMemoryEnclaveDatabase(): EnclaveDatabase =
        checkNotNull(openDatabases[javaClass]) { "in-memory EnclaveDatabase was not opened" }

    companion object {
        internal val openDatabases = ConcurrentHashMap<Class<*>, EnclaveDatabase>()
    }
}

class InMemoryEnclaveDatabaseExtension : AfterAllCallback {
    override fun afterAll(context: ExtensionContext) {
        InMemoryEnclaveDatabaseTest.openDatabases.remove(context.requiredTestClass)?.close()
    }
}

internal fun EnclaveDatabase.clearForNextTest() {
    clearAllTables()
    val sqlite = openHelper.writableDatabase
    sqlite.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'").use { cursor ->
        if (cursor.moveToFirst()) {
            sqlite.execSQL("DELETE FROM sqlite_sequence")
        }
    }
}
