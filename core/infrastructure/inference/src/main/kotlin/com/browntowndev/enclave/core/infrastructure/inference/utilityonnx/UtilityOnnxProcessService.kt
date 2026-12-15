package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException

/**
 * Isolated worker service hosted in `android:process=":utility_onnx"` (ENC-870).
 *
 * Runs ONNX Runtime utility sessions (chat title generation and compaction summarization)
 * out-of-process so a native abort (`SIGABRT`/`SIGSEGV`) or OOM inside ONNX Runtime can
 * never terminate the main Enclave application process.
 *
 * Intentionally avoids Hilt injection, DataStore, Room, and `android.util.Log`.
 */
class UtilityOnnxProcessService : Service() {
    private val executor = DirectUtilityOnnxExecutor()

    private val binder =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                if (code != UtilityOnnxIpcContract.TRANSACTION_GENERATE) {
                    return super.onTransact(code, data, reply, flags)
                }
                if (Binder.getCallingUid() != Process.myUid()) {
                    throw SecurityException("Unauthorized caller UID for UtilityOnnxProcessService")
                }
                val request = UtilityOnnxIpcContract.readGenerateRequest(data) ?: return true
                val outcome =
                    executor.execute(
                        graphPath = request.graphPath,
                        tokenizerPath = request.tokenizerPath,
                        configJson = request.configJson,
                        userMessage = request.userMessage,
                    )
                sendReply(request.callbackBinder, outcome)
                return true
            }
        }

    override fun onBind(intent: Intent?): IBinder = binder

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
}
