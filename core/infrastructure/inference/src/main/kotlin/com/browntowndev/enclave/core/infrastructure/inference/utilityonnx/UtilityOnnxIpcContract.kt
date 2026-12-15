package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.os.IBinder
import android.os.Parcel

/**
 * Shared Binder parcel contract between the main process and [UtilityOnnxProcessService]
 * running in `:utility_onnx` (ENC-870).
 */
internal object UtilityOnnxIpcContract {
    const val SERVICE_DESCRIPTOR = "com.browntowndev.enclave.utilityonnx.IUtilityOnnxService"
    const val CALLBACK_DESCRIPTOR = "com.browntowndev.enclave.utilityonnx.IUtilityOnnxCallback"
    const val TRANSACTION_GENERATE = IBinder.FIRST_CALL_TRANSACTION
    const val TRANSACTION_CANCEL = IBinder.FIRST_CALL_TRANSACTION + 1
    const val TRANSACTION_ON_RESULT = IBinder.FIRST_CALL_TRANSACTION

    data class WireGenerateRequest(
        val requestId: Long,
        val request: UtilityOnnxGenerationRequest,
        val callbackBinder: IBinder,
    )

    data class WireCancelRequest(
        val requestId: Long,
        val terminateWorker: Boolean,
    )

    data class GenerateReply(
        val text: String?,
        val warning: String?,
    )

    fun writeGenerateRequest(
        data: Parcel,
        requestId: Long,
        request: UtilityOnnxGenerationRequest,
        callbackBinder: IBinder,
    ) {
        data.writeInterfaceToken(SERVICE_DESCRIPTOR)
        data.writeLong(requestId)
        data.writeString(request.graphPath)
        data.writeString(request.tokenizerPath)
        data.writeString(request.configJson)
        data.writeString(request.userMessage)
        data.writeLong(request.timeoutMs)
        data.writeStrongBinder(callbackBinder)
    }

    fun readGenerateRequest(data: Parcel): WireGenerateRequest? {
        data.enforceInterface(SERVICE_DESCRIPTOR)
        val requestId = data.readLong()
        val fields = listOf(data.readString(), data.readString(), data.readString(), data.readString())
        val timeoutMs = data.readLong()
        val callbackBinder = data.readStrongBinder()
        val nonNullFields = fields.filterNotNull()
        return if (nonNullFields.size != fields.size || callbackBinder == null) {
            null
        } else {
            WireGenerateRequest(
                requestId = requestId,
                request =
                    UtilityOnnxGenerationRequest(
                        graphPath = nonNullFields[0],
                        tokenizerPath = nonNullFields[1],
                        configJson = nonNullFields[2],
                        userMessage = nonNullFields[3],
                        timeoutMs = timeoutMs,
                    ),
                callbackBinder = callbackBinder,
            )
        }
    }

    fun writeCancelRequest(
        data: Parcel,
        requestId: Long,
        terminateWorker: Boolean,
    ) {
        data.writeInterfaceToken(SERVICE_DESCRIPTOR)
        data.writeLong(requestId)
        data.writeInt(if (terminateWorker) 1 else 0)
    }

    fun readCancelRequest(data: Parcel): WireCancelRequest {
        data.enforceInterface(SERVICE_DESCRIPTOR)
        val requestId = data.readLong()
        val terminateWorker = data.readInt() != 0
        return WireCancelRequest(
            requestId = requestId,
            terminateWorker = terminateWorker,
        )
    }

    fun writeGenerateReply(
        data: Parcel,
        text: String?,
        warning: String?,
    ) {
        data.writeInterfaceToken(CALLBACK_DESCRIPTOR)
        data.writeString(text)
        data.writeString(warning)
    }

    fun readGenerateReply(data: Parcel): GenerateReply {
        data.enforceInterface(CALLBACK_DESCRIPTOR)
        val text = data.readString()
        val warning = data.readString()
        return GenerateReply(text = text, warning = warning)
    }
}
