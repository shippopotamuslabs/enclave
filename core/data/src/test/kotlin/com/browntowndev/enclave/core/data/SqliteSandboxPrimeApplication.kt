package com.browntowndev.enclave.core.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.browntowndev.enclave.core.data.local.EnclaveDatabase
import java.io.File
import java.io.FileOutputStream

/**
 * Opens an in-memory Room database on the main thread as the sandbox starts
 * (ENC-399).
 *
 * [AaaSqliteWarmUpTest] sorts first, but Gradle assigns classes round-robin
 * across [org.gradle.api.tasks.testing.Test.maxParallelForks], so that class
 * primes only one JVM. The other fork's first SQLite caller was
 * DownloadFinalizeWorkerTest, and all 27 of its methods then failed with
 * UnsatisfiedLinkError from SQLiteConnectionNatives.nativeOpen. Doing the
 * same open here runs inside every sandbox, on the Robolectric main thread,
 * before @BeforeEach. The file lock keeps two forks from loading
 * libandroid_runtime at the same time.
 */
class SqliteSandboxPrimeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        primeNativeSqlite(this)
    }
}

private val primeLock = Any()

internal fun primeNativeSqlite(context: Context) {
    synchronized(primeLock) {
        val lockFile = File(System.getProperty("java.io.tmpdir"), "enclave-robolectric-sqlite.lock")
        FileOutputStream(lockFile, true).use { stream ->
            stream.channel.lock().use {
                openAndClose(context)
            }
        }
    }
}

private fun openAndClose(context: Context) {
    val database =
        Room
            .inMemoryDatabaseBuilder(context, EnclaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    try {
        check(database.openHelper.writableDatabase.isOpen)
    } finally {
        database.close()
    }
}
