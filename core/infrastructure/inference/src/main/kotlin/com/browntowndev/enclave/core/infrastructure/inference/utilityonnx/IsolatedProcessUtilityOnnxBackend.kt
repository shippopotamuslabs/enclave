package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

internal sealed interface UtilityOnnxRemoteResult {
    data class Completed(
        val text: String?,
        val warning: String?,
    ) : UtilityOnnxRemoteResult

    data class ProcessDied(
        val reason: String,
    ) : UtilityOnnxRemoteResult

    data class TransportFailed(
        val reason: String,
        val cause: Throwable? = null,
    ) : UtilityOnnxRemoteResult
}

internal fun interface UtilityOnnxProcessClient {
    suspend fun execute(
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
    ): UtilityOnnxRemoteResult
}

/**
 * Runs utility-ONNX inference in [UtilityOnnxProcessService] (`:utility_onnx`) via Binder IPC.
 *
 * If the remote worker process dies due to a native abort or crash, the main process receives
 * [UtilityOnnxRemoteResult.ProcessDied], logs a warning, and trips a session-scoped circuit breaker
 * so utility ONNX stays disabled for the remainder of the app session without affecting chat.
 */
@Singleton
class IsolatedProcessUtilityOnnxBackend
    internal constructor(
        private val loggingPort: LoggingPort,
        private val processClient: UtilityOnnxProcessClient,
    ) : UtilityOnnxExecutionBackend {
        @Inject
        constructor(
            @ApplicationContext context: Context,
            loggingPort: LoggingPort,
        ) : this(
            loggingPort = loggingPort,
            processClient = AndroidUtilityOnnxProcessClient(context),
        )

        @Volatile
        private var sessionDisabledByCrash = false

        override suspend fun generate(
            graphPath: String,
            tokenizerPath: String,
            configJson: String,
            userMessage: String,
        ): String? {
            if (sessionDisabledByCrash) {
                return null
            }
            return when (
                val result =
                    processClient.execute(
                        graphPath = graphPath,
                        tokenizerPath = tokenizerPath,
                        configJson = configJson,
                        userMessage = userMessage,
                    )
            ) {
                is UtilityOnnxRemoteResult.Completed -> {
                    if (result.warning != null) {
                        loggingPort.warning(TAG, result.warning)
                    }
                    result.text
                }
                is UtilityOnnxRemoteResult.ProcessDied -> {
                    sessionDisabledByCrash = true
                    loggingPort.warning(
                        TAG,
                        "Isolated utility ONNX worker crashed; disabling utility ONNX for this session: ${result.reason}",
                    )
                    null
                }
                is UtilityOnnxRemoteResult.TransportFailed -> {
                    if (result.cause != null) {
                        loggingPort.warning(
                            TAG,
                            "Isolated utility ONNX IPC failed: ${result.reason}",
                            result.cause,
                        )
                    } else {
                        loggingPort.warning(TAG, "Isolated utility ONNX IPC failed: ${result.reason}")
                    }
                    null
                }
            }
        }

        private companion object {
            const val TAG = "UtilityOnnxIsolate"
        }
    }

internal class AndroidUtilityOnnxProcessClient(
    private val context: Context,
    private val timeoutMs: Long = DEFAULT_IPC_TIMEOUT_MS,
) : UtilityOnnxProcessClient {
    override suspend fun execute(
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
    ): UtilityOnnxRemoteResult {
        val serviceDeferred = CompletableDeferred<IBinder?>()
        val resultDeferred = CompletableDeferred<UtilityOnnxRemoteResult>()

        val callbackBinder =
            object : Binder() {
                override fun onTransact(
                    code: Int,
                    data: Parcel,
                    reply: Parcel?,
                    flags: Int,
                ): Boolean {
                    if (code != UtilityOnnxIpcContract.TRANSACTION_ON_RESULT) {
                        return super.onTransact(code, data, reply, flags)
                    }
                    val parsed = UtilityOnnxIpcContract.readGenerateReply(data)
                    resultDeferred.complete(
                        UtilityOnnxRemoteResult.Completed(
                            text = parsed.text,
                            warning = parsed.warning,
                        ),
                    )
                    return true
                }
            }

        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    if (service == null) {
                        resultDeferred.complete(
                            UtilityOnnxRemoteResult.TransportFailed("Connected with null IBinder"),
                        )
                        serviceDeferred.complete(null)
                    } else {
                        serviceDeferred.complete(service)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    resultDeferred.complete(
                        UtilityOnnxRemoteResult.ProcessDied("Service disconnected"),
                    )
                    serviceDeferred.complete(null)
                }

                override fun onBindingDied(name: ComponentName?) {
                    resultDeferred.complete(
                        UtilityOnnxRemoteResult.ProcessDied("Binding died"),
                    )
                    serviceDeferred.complete(null)
                }

                override fun onNullBinding(name: ComponentName?) {
                    resultDeferred.complete(
                        UtilityOnnxRemoteResult.TransportFailed("Null binding returned by UtilityOnnxProcessService"),
                    )
                    serviceDeferred.complete(null)
                }
            }

        var bound = false
        var linkedService: IBinder? = null
        val deathRecipient =
            IBinder.DeathRecipient {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.ProcessDied("Remote binder died"),
                )
            }

        return try {
            val intent = Intent(context, UtilityOnnxProcessService::class.java)
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            if (!bound) {
                UtilityOnnxRemoteResult.TransportFailed("bindService returned false")
            } else {
                withTimeoutOrNull(timeoutMs) {
                    val service = serviceDeferred.await()
                    if (service != null) {
                        linkedService = service
                        dispatchRequest(
                            service = service,
                            deathRecipient = deathRecipient,
                            graphPath = graphPath,
                            tokenizerPath = tokenizerPath,
                            configJson = configJson,
                            userMessage = userMessage,
                            callbackBinder = callbackBinder,
                            resultDeferred = resultDeferred,
                        )
                    }
                    resultDeferred.await()
                } ?: UtilityOnnxRemoteResult.TransportFailed(
                    "Timed out after ${timeoutMs}ms waiting for utility ONNX worker",
                )
            }
        } finally {
            linkedService?.let { service ->
                try {
                    service.unlinkToDeath(deathRecipient, 0)
                } catch (ignored: NoSuchElementException) {
                    // DeathRecipient already fired or was never registered.
                }
            }
            if (bound) {
                try {
                    context.unbindService(connection)
                } catch (ignored: IllegalArgumentException) {
                    // Service was already unbound or worker process died before unbind.
                }
            }
        }
    }

    @Suppress("LongParameterList")
    private fun dispatchRequest(
        service: IBinder,
        deathRecipient: IBinder.DeathRecipient,
        graphPath: String,
        tokenizerPath: String,
        configJson: String,
        userMessage: String,
        callbackBinder: IBinder,
        resultDeferred: CompletableDeferred<UtilityOnnxRemoteResult>,
    ) {
        val requestParcel = Parcel.obtain()
        try {
            service.linkToDeath(deathRecipient, 0)
            if (resultDeferred.isCompleted) return
            UtilityOnnxIpcContract.writeGenerateRequest(
                data = requestParcel,
                graphPath = graphPath,
                tokenizerPath = tokenizerPath,
                configJson = configJson,
                userMessage = userMessage,
                callbackBinder = callbackBinder,
            )
            val accepted =
                service.transact(
                    UtilityOnnxIpcContract.TRANSACTION_GENERATE,
                    requestParcel,
                    null,
                    IBinder.FLAG_ONEWAY,
                )
            if (!accepted) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.TransportFailed("Remote transact returned false"),
                )
            }
        } catch (e: DeadObjectException) {
            resultDeferred.complete(
                UtilityOnnxRemoteResult.ProcessDied("Remote worker died during transact: ${e.message}"),
            )
        } catch (e: RemoteException) {
            resultDeferred.complete(
                UtilityOnnxRemoteResult.TransportFailed("RemoteException during transact: ${e.message}", e),
            )
        } finally {
            requestParcel.recycle()
        }
    }

    private companion object {
        const val DEFAULT_IPC_TIMEOUT_MS = 30_000L
    }
}
