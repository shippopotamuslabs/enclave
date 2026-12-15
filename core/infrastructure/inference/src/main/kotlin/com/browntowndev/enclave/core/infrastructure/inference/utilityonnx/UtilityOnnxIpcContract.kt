package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.os.IBinder
import android.os.Parcel

/**
 * Shared Binder parcel contract between the main process and [UtilityOnnxProcessService]
 * running in `:utility_onnx` (ENC-870).
 */
internal object UtilityOnnxIpcContract {
    const val PROCESS_SUFFIX = ":utility_onnx"
    const val SERVICE_DESCRIPTOR = "com.browntowndev.enclave.utilityonnx.IUtilityOnnxService"
    const val CALLBACK_DESCRIPTOR = "com.browntowndev.enclave.utilityonnx.IUtilityOnnxCallback"
    const val TRANSACTION_GENERATE = IBinder.FIRST_CALL_TRANSACTION
    const val TRANSACTION_ON_RESULT = IBinder.FIRST_CALL_TRANSACTION

    data class GenerateRequest(
        val graphPath: String,
        val tokenizerPath: String,
        val configJson: String,
        val userMessage: String,
        val callbackBinder: IBinder,
    )

    data class GenerateReply(
        val text: String?,
        val warning: String?,
    )

    fun writeGenerateRequest(
        data: Parcel,
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
        callbackBinder: IBinder,
    ) {
        data.writeInterfaceToken(SERVICE_DESCRIPTOR)
        data.writeString(graphPath)
        data.writeString(tokenizerPath)
        data.writeString(configJson)
        data.writeString(userMessage)
        data.writeStrongBinder(callbackBinder)
    }

    fun readGenerateRequest(data: Parcel): GenerateRequest? {
        data.enforceInterface(SERVICE_DESCRIPTOR)
        val fields = listOf(data.readString(), data.readString(), data.readString(), data.readString())
        val callbackBinder = data.readStrongBinder()
        val nonNullFields = fields.filterNotNull()
        return if (nonNullFields.size != fields.size || callbackBinder == null) {
            null
        } else {
            GenerateRequest(
                graphPath = nonNullFields[0],
                tokenizerPath = nonNullFields[1],
                configJson = nonNullFields[2],
                userMessage = nonNullFields[3],
                callbackBinder = callbackBinder,
            )
        }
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
