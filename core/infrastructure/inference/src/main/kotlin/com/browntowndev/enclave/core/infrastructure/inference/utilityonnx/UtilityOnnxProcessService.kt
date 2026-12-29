package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Isolated worker service hosted in `android:process=":utility_onnx"` (ENC-870).
 *
 * Runs ONNX Runtime utility sessions (chat title generation and compaction summarization)
 * out-of-process so a native abort (`SIGABRT`/`SIGSEGV`) or OOM inside ONNX Runtime can
 * never terminate the main Enclave application process.
 *
 * Dispatches generation onto a dedicated worker thread so `TRANSACTION_CANCEL` is never
 * blocked behind native execution on the Binder thread, supports cooperative cancellation
 * between decode steps, and terminates the worker process on timeout-forced cancellation so
 * hung native work cannot starve subsequent requests.
 *
 * Intentionally avoids Hilt injection, DataStore, Room, and direct `android.util.Log`
 * (local logging goes through `DebugLog`).
 */
class UtilityOnnxProcessService internal constructor(
    private val executeBlock: (UtilityOnnxGenerationRequest, () -> Boolean) -> UtilityOnnxExecutionOutcome,
    private val workerExecutor: ExecutorService,
    private val terminateProcess: () -> Unit,
) : Service() {
    constructor() : this(
        executeBlock = createDefaultExecuteBlock(),
        workerExecutor = createDefaultWorkerExecutor(),
        terminateProcess = { Process.killProcess(Process.myPid()) },
    )

    private val activeRequestLock = Any()
    private var activeRequestId: Long = NO_ACTIVE_REQUEST
    private var activeCancelFlag: AtomicBoolean? = null
    private val cancelledRequestIds = LinkedHashSet<Long>()

    private val binder =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean =
                when (code) {
                    UtilityOnnxIpcContract.TRANSACTION_GENERATE -> {
                        requireSameUid()
                        UtilityOnnxIpcContract.readGenerateRequest(data)?.let { wire ->
                            workerExecutor.execute { executeRequest(wire) }
                        }
                        true
                    }
                    UtilityOnnxIpcContract.TRANSACTION_CANCEL -> {
                        requireSameUid()
                        handleCancel(UtilityOnnxIpcContract.readCancelRequest(data))
                        true
                    }
                    else -> super.onTransact(code, data, reply, flags)
                }
        }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        workerExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun requireSameUid() {
        if (Binder.getCallingUid() != Process.myUid()) {
            throw SecurityException("Unauthorized caller UID for UtilityOnnxProcessService")
        }
    }

    private fun executeRequest(wire: UtilityOnnxIpcContract.WireGenerateRequest) {
        val cancelFlag = AtomicBoolean(false)
        synchronized(activeRequestLock) {
            if (cancelledRequestIds.remove(wire.requestId)) {
                return
            }
            activeRequestId = wire.requestId
            activeCancelFlag = cancelFlag
        }
        try {
            val outcome = executeBlock(wire.request) { cancelFlag.get() }
            if (!cancelFlag.get()) {
                sendReply(wire.callbackBinder, outcome)
            }
        } finally {
            synchronized(activeRequestLock) {
                if (activeRequestId == wire.requestId) {
                    activeRequestId = NO_ACTIVE_REQUEST
                    activeCancelFlag = null
                }
                cancelledRequestIds.remove(wire.requestId)
            }
        }
    }

    private fun handleCancel(cancel: UtilityOnnxIpcContract.WireCancelRequest) {
        val shouldTerminate =
            synchronized(activeRequestLock) {
                cancelledRequestIds.add(cancel.requestId)
                if (cancelledRequestIds.size > MAX_CANCELLED_IDS) {
                    cancelledRequestIds.firstOrNull()?.let { oldest -> cancelledRequestIds.remove(oldest) }
                }
                val isActive = activeRequestId == cancel.requestId
                if (isActive) {
                    activeCancelFlag?.set(true)
                }
                isActive && cancel.terminateWorker
            }
        if (shouldTerminate) {
            terminateProcess()
        }
    }

    private fun sendReply(
        callbackBinder: IBinder,
        outcome: UtilityOnnxExecutionOutcome,
    ) {
        val replyParcel = Parcel.obtain()
        try {
            UtilityOnnxIpcContract.writeGenerateReply(
                data = replyParcel,
                text = outcome.text,
                warning = outcome.warning,
            )
            callbackBinder.transact(
                UtilityOnnxIpcContract.TRANSACTION_ON_RESULT,
                replyParcel,
                null,
                IBinder.FLAG_ONEWAY,
            )
        } catch (ignored: RemoteException) {
            // Caller process disconnected or timed out before the reply arrived.
        } finally {
            replyParcel.recycle()
        }
    }

    companion object {
        const val PROCESS_SUFFIX = ":utility_onnx"
        private const val NO_ACTIVE_REQUEST = -1L
        private const val MAX_CANCELLED_IDS = 64

        private fun createDefaultExecuteBlock(): (UtilityOnnxGenerationRequest, () -> Boolean) -> UtilityOnnxExecutionOutcome {
            val executor = DirectUtilityOnnxExecutor()
            return { request, isCancelled -> executor.execute(request, isCancelled = isCancelled) }
        }

        private fun createDefaultWorkerExecutor(): ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "UtilityOnnxWorker").apply { isDaemon = true }
            }
    }
}
