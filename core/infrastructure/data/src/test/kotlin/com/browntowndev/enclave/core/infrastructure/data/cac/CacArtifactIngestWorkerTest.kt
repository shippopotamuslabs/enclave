package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.cac.IngestCacSessionArtifactsUseCase
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeCacArtifactPort
import com.browntowndev.enclave.core.testing.FakeLibraryFileStorePort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLivingPublishGatePort
import com.browntowndev.enclave.core.testing.FakeLibraryItemTitlePort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.security.MessageDigest

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacArtifactIngestWorker")
class CacArtifactIngestWorkerTest {
    private lateinit var context: Context
    private val artifactPort = FakeCacArtifactPort()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()

    private inner class IngestWorkerFactory(
        private val useCase: IngestCacSessionArtifactsUseCase,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            CacArtifactIngestWorker(
                appContext,
                workerParameters,
                useCase,
                loggingPort,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                TestClock(0L),
            )
    }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun useCase(): IngestCacSessionArtifactsUseCase =
        IngestCacSessionArtifactsUseCase(
            artifactPort,
            IngestLibraryItemUseCase(FakeLibraryItemPort(), TestClock(0L), FakeLivingPublishGatePort(), FakeLibraryItemStatePort()),
            FakeLibraryFileStorePort(),
            FakeLibraryItemTitlePort(),
            FakeMessagePort(),
        )

    private fun buildWorker(input: androidx.work.Data): ListenableWorker =
        TestListenableWorkerBuilder<CacArtifactIngestWorker>(context)
            .setWorkerFactory(IngestWorkerFactory(useCase()))
            .setInputData(input)
            .build()

    @Test
    fun `missing session id fails without retry`() =
        runTest {
            val result = buildWorker(workDataOf()).startWork().get()

            assertTrue(result is ListenableWorker.Result.Failure)
        }

    @Test
    fun `gone session fails without retry`() =
        runTest {
            artifactPort.listFailure = CacRemoteException.SessionGone("sess-1")

            val result =
                buildWorker(workDataOf(CacArtifactIngestWorker.KEY_SESSION_ID to "sess-1")).startWork().get()

            assertTrue(result is ListenableWorker.Result.Failure)
        }

    @Test
    fun `drained session succeeds`() =
        runTest {
            seedArtifact(bytes = "hello".toByteArray())

            val result =
                buildWorker(workDataOf(CacArtifactIngestWorker.KEY_SESSION_ID to "sess-1")).startWork().get()

            assertTrue(result is ListenableWorker.Result.Success)
            assertEquals(listOf("art-1"), artifactPort.ackedArtifactIds)
        }

    @Test
    fun `partial drain retries`() =
        runTest {
            seedArtifact(bytes = "hello".toByteArray())
            artifactPort.downloadFailures["art-1"] = IllegalStateException("drop")

            val result =
                buildWorker(workDataOf(CacArtifactIngestWorker.KEY_SESSION_ID to "sess-1")).startWork().get()

            assertTrue(result is ListenableWorker.Result.Retry)
        }

    @Test
    fun `list failure retries`() =
        runTest {
            artifactPort.listFailure = IllegalStateException("unreachable")

            val result =
                buildWorker(workDataOf(CacArtifactIngestWorker.KEY_SESSION_ID to "sess-1")).startWork().get()

            assertTrue(result is ListenableWorker.Result.Retry)
        }

    private fun seedArtifact(bytes: ByteArray) {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        artifactPort.seed(
            "sess-1",
            CacArtifactInfo("art-1", "notes.txt", "text/plain", bytes.size.toLong(), sha),
            CacArtifactDownload(bytes, "text/plain"),
        )
    }
}
