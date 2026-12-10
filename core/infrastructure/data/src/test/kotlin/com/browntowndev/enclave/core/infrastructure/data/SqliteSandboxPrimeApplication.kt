package com.browntowndev.enclave.core.infrastructure.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads Robolectric's native SQLite on the main thread as the sandbox starts
 * (ENC-399).
 *
 * [AaaSqliteWarmUpTest] sorts first, but Gradle assigns classes round-robin
 * across forks, so that class primes only one JVM. The other fork's first
 * SQLite caller was DownloadFinalizeWorkerTest, and all 27 of its methods
 * then failed with UnsatisfiedLinkError from SQLiteConnectionNatives.nativeOpen.
 * This open runs inside every sandbox, before @BeforeEach. It is once per
 * sandbox classloader: Robolectric calls [onCreate] again for later tests in
 * the same sandbox, and a full Room build there added minutes to :core:infrastructure:data.
 * The file lock keeps two forks from loading libandroid_runtime together.
 */
class SqliteSandboxPrimeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!primed.compareAndSet(false, true)) return
        val lockFile = File(System.getProperty("java.io.tmpdir"), "enclave-robolectric-sqlite.lock")
        FileOutputStream(lockFile, true).use { stream ->
            stream.channel.lock().use {
                val database = SQLiteDatabase.create(null)
                try {
                    check(database.isOpen)
                } finally {
                    database.close()
                }
            }
        }
    }

    private companion object {
        val primed = AtomicBoolean(false)
    }
}
