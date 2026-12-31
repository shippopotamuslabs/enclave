@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for WorkManager, an AndroidX SDK type whose constructor is internal in work-runtime 2.11, so no hand-writable fake exists (ENC-253).

package com.browntowndev.enclave.core.infrastructure.data

import android.content.Context
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.SerialExecutorImpl
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.taskexecutor.SerialExecutor
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.common.util.concurrent.Futures
import io.mockk.mockk
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Real test [WorkManager] backed by [WorkManagerTestInitHelper] (ENC-28).
 *
 * WorkManager's constructor is internal in work-runtime 2.11, so the former
 * hand-written subclass fake cannot exist; tests get the real implementation
 * instead. Returns the already-initialized instance when one is present (so a
 * test that installed a custom [Configuration] keeps it); otherwise installs a
 * synchronous-executor configuration. Enqueued work stays ENQUEUED unless the
 * owning test drives it — filler collaborators never trigger execution.
 */
fun testWorkManager(context: Context): WorkManager {
    runCatching { WorkManager.getInstance(context) }.getOrNull()?.let { return it }
    val config =
        Configuration
            .Builder()
            .setExecutor(SynchronousExecutor())
            .setTaskExecutor(SynchronousExecutor())
            .build()
    WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    return WorkManager.getInstance(context)
}

/** Real [WorkerParameters] for worker tests, backed by inert executors/updaters. */
fun testWorkerParameters(): WorkerParameters {
    val directExecutor = Executor { it.run() }
    return WorkerParameters(
        UUID.randomUUID(),
        Data.EMPTY,
        emptyList(),
        WorkerParameters.RuntimeExtras(),
        0,
        0,
        directExecutor,
        Dispatchers.Default,
        object : TaskExecutor {
            private val coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

            override fun getCoroutineScope(): CoroutineScope = coroutineScope

            override fun getMainThreadExecutor(): Executor = directExecutor

            override fun getSerialTaskExecutor(): SerialExecutor = SerialExecutorImpl(directExecutor)
        },
        object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = null
        },
        ProgressUpdater { _, _, _ -> Futures.immediateFuture(null) },
        ForegroundUpdater { _, _, _ -> Futures.immediateFuture(null) },
    )
}

/**
 * Inert [WorkManager] placeholder that never opens WorkManager's Room database
 * or loads native SQLite (ENC-253). [CloudSyncTrigger] and
 * [com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator]
 * take a [WorkManager] eagerly in their production constructors, so a test
 * double that overrides every enqueue path still needs an instance to pass to
 * `super(...)`. A relaxed MockK mock satisfies that slot without resolving a
 * real WorkManager; it must only be used where every enqueue method is
 * overridden (record-only) or the dispatching scope never runs. Tests that
 * actually enqueue work must pass a real instance from [testWorkManager].
 */
fun inertWorkManager(): WorkManager = mockk(relaxed = true)

/** No-op [CloudSyncTrigger] recording which trigger entry points fired. */
class FakeCloudSyncTrigger(
    workManager: WorkManager = inertWorkManager(),
) : CloudSyncTrigger(workManager, FakeEntitlementPort(), SyncExpectedFailureEmitter(FakeTelemetry(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) {
    var triggerCallCount = 0
    var triggerMetadataCallCount = 0
    var triggerMediaCallCount = 0
    var triggerMediaDownloadCallCount = 0
    var triggerFilesCallCount = 0
    var triggerCloudChatsPurgeCallCount = 0
    var triggerCloudMediaPurgeCallCount = 0
    var triggerCloudMemoriesPurgeCallCount = 0
    var triggerCloudArtifactsPurgeCallCount = 0

    override fun trigger() {
        triggerCallCount++
    }

    override fun triggerMetadata() {
        triggerMetadataCallCount++
    }

    override fun triggerMedia() {
        triggerMediaCallCount++
    }

    override fun triggerMediaDownload() {
        triggerMediaDownloadCallCount++
    }

    override fun triggerFiles() {
        triggerFilesCallCount++
    }

    override fun triggerCloudChatsPurge(cutoffMillis: Long) {
        triggerCloudChatsPurgeCallCount++
    }

    override fun triggerCloudMediaPurge(cutoffMillis: Long) {
        triggerCloudMediaPurgeCallCount++
    }

    override fun triggerCloudMemoriesPurge(cutoffMillis: Long) {
        triggerCloudMemoriesPurgeCallCount++
    }

    override fun triggerCloudArtifactsPurge(cutoffMillis: Long) {
        triggerCloudArtifactsPurgeCallCount++
    }
}
