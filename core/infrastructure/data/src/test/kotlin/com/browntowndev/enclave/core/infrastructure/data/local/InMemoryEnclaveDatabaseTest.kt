package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.useWriterConnection
import com.browntowndev.enclave.core.infrastructure.data.repository.createInMemoryEnclaveDatabase
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.concurrent.ConcurrentHashMap

/**
 * One in-memory [EnclaveDatabase] for each concrete test class (ENC-400).
 *
 * [prepareInMemoryEnclaveDatabase] opens it on the first test and clears it
 * before every later test, via the bundled-driver opener in
 * `createInMemoryEnclaveDatabase` — no Android Context is involved, so
 * subclasses run as plain JUnit. Robolectric subclasses work too (they
 * declare [org.robolectric.junit.jupiter.RobolectricExtension]
 * themselves; the Robolectric extension does not apply an [ExtendWith] inherited
 * from this base). [InMemoryEnclaveDatabaseExtension] closes the database
 * after the class; declare it next to any other extension.
 *
 * The type lives in `:core:infrastructure:data` test sources because it names
 * [EnclaveDatabase]. `:core:support:testing` already sits under `:core:infrastructure:data` and
 * cannot take that dependency.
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

/**
 * Driver-side clear (ENC-460): `openHelper` throws when only a
 * `SQLiteDriver` is configured, so the `sqlite_sequence` reset goes
 * through a writer connection instead of a Cursor.
 */
internal fun EnclaveDatabase.clearForNextTest() {
    clearAllTables()
    runBlocking<Unit> {
        useWriterConnection { connection ->
            val hasSequenceTable =
                connection.usePrepared(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'",
                ) { it.step() }
            if (hasSequenceTable) {
                connection.usePrepared("DELETE FROM sqlite_sequence") { it.step() }
            }
            Unit
        }
    }
}
