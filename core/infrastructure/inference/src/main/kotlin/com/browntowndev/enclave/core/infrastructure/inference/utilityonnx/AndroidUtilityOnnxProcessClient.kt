package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Build
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import com.browntowndev.enclave.domain.model.inference.UtilityOnnxRuntimeRequirements
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * Binder IPC client that binds to [UtilityOnnxProcessService], dispatches a single
 * [UtilityOnnxGenerationRequest] under its workload timeout budget, and sends
 * `TRANSACTION_CANCEL` if the coroutine is cancelled or the timeout expires.
 */
/** Binder handles for one utility-ONNX dispatch (ENC-1434 grouping). */
internal data class UtilityOnnxDispatchBinders(
    val service: IBinder,
    val deathRecipient: IBinder.DeathRecipient,
    val callbackBinder: IBinder,
)

internal class AndroidUtilityOnnxProcessClient(
    private val context: Context,
    private val supportedAbisProvider: () -> List<String> = { Build.SUPPORTED_ABIS.toList() },
) : UtilityOnnxProcessClient {
    private val requestIdGenerator = AtomicLong(1L)

    override suspend fun execute(request: UtilityOnnxGenerationRequest): UtilityOnnxRemoteResult {
        // Unsupported ABI (e.g. x86_64 emulator): never bind/start the worker
        // process or touch ONNX native code. TransportFailed keeps the
        // existing silent fallback (backend returns null).
        val supportedAbis = supportedAbisProvider()
        if (!UtilityOnnxRuntimeRequirements.isSupportedAbi(supportedAbis)) {
            return UtilityOnnxRemoteResult.TransportFailed(
                "Utility ONNX unsupported on this ABI $supportedAbis",
            )
        }
        val requestId = requestIdGenerator.getAndIncrement()
        val serviceDeferred = CompletableDeferred<IBinder?>()
        val resultDeferred = CompletableDeferred<UtilityOnnxRemoteResult>()
        val callbackBinder = createCallbackBinder(resultDeferred)
        val connection = createServiceConnection(serviceDeferred, resultDeferred)
        val deathRecipient =
            IBinder.DeathRecipient {
                resultDeferred.complete(UtilityOnnxRemoteResult.ProcessDied("Remote binder died"))
            }

        var bound = false
        var linkedService: IBinder? = null
        var timedOut = false
        try {
            val intent = Intent(context, UtilityOnnxProcessService::class.java)
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            if (!bound) {
                return UtilityOnnxRemoteResult.TransportFailed("bindService returned false")
            }
            val awaited =
                withTimeoutOrNull(request.timeoutMs) {
                    val service = serviceDeferred.await()
                    if (service != null) {
                        linkedService = service
                        dispatchRequest(
                            binders =
                                UtilityOnnxDispatchBinders(
                                    service = service,
                                    deathRecipient = deathRecipient,
                                    callbackBinder = callbackBinder,
                                ),
                            requestId = requestId,
                            request = request,
                            resultDeferred = resultDeferred,
                        )
                    }
                    resultDeferred.await()
                }
            if (awaited == null) {
                timedOut = true
                return UtilityOnnxRemoteResult.TransportFailed(
                    "Timed out after ${request.timeoutMs}ms waiting for utility ONNX worker",
                )
            }
            return awaited
        } finally {
            if (!resultDeferred.isCompleted) {
                sendCancel(linkedService, requestId = requestId, terminateWorker = timedOut)
            }
            cleanupConnection(bound, connection, linkedService, deathRecipient)
        }
    }

    private fun createCallbackBinder(
        resultDeferred: CompletableDeferred<UtilityOnnxRemoteResult>,
    ): Binder =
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

    private fun createServiceConnection(
        serviceDeferred: CompletableDeferred<IBinder?>,
        resultDeferred: CompletableDeferred<UtilityOnnxRemoteResult>,
    ): ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) {
                if (service == null) {
                    resultDeferred.complete(
                        UtilityOnnxRemoteResult.TransportFailed("Connected with null IBinder"),
                    )
                }
                serviceDeferred.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                resultDeferred.complete(UtilityOnnxRemoteResult.ProcessDied("Service disconnected"))
                serviceDeferred.complete(null)
            }

            override fun onBindingDied(name: ComponentName?) {
                resultDeferred.complete(UtilityOnnxRemoteResult.ProcessDied("Binding died"))
                serviceDeferred.complete(null)
            }

            override fun onNullBinding(name: ComponentName?) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.TransportFailed("Null binding returned by UtilityOnnxProcessService"),
                )
                serviceDeferred.complete(null)
            }
        }

    private fun cleanupConnection(
        bound: Boolean,
        connection: ServiceConnection,
        linkedService: IBinder?,
        deathRecipient: IBinder.DeathRecipient,
    ) {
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

    internal companion object {
        fun dispatchRequest(
            binders: UtilityOnnxDispatchBinders,
            requestId: Long,
            request: UtilityOnnxGenerationRequest,
            resultDeferred: CompletableDeferred<UtilityOnnxRemoteResult>,
        ) {
            val service = binders.service
            val deathRecipient = binders.deathRecipient
            val callbackBinder = binders.callbackBinder
            if (!linkDeathRecipient(service, deathRecipient, resultDeferred)) return
            if (resultDeferred.isCompleted) return
            val requestParcel = Parcel.obtain()
            try {
                UtilityOnnxIpcContract.writeGenerateRequest(
                    data = requestParcel,
                    requestId = requestId,
                    request = request,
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

        private fun linkDeathRecipient(
            service: IBinder,
            deathRecipient: IBinder.DeathRecipient,
            resultDeferred: CompletableDeferred<UtilityOnnxRemoteResult>,
        ): Boolean =
            try {
                service.linkToDeath(deathRecipient, 0)
                true
            } catch (e: DeadObjectException) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.ProcessDied("Worker died before linkToDeath: ${e.message}"),
                )
                false
            } catch (e: RemoteException) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.ProcessDied("linkToDeath failed: ${e.message}"),
                )
                false
            } catch (e: NoSuchElementException) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.ProcessDied("Worker died during linkToDeath: ${e.message}"),
                )
                false
            } catch (e: RuntimeException) {
                resultDeferred.complete(
                    UtilityOnnxRemoteResult.ProcessDied("Unexpected linkToDeath failure: ${e.message}"),
                )
                false
            }

        fun sendCancel(
            service: IBinder?,
            requestId: Long,
            terminateWorker: Boolean,
        ) {
            if (service == null) return
            val cancelParcel = Parcel.obtain()
            try {
                UtilityOnnxIpcContract.writeCancelRequest(
                    data = cancelParcel,
                    requestId = requestId,
                    terminateWorker = terminateWorker,
                )
                service.transact(
                    UtilityOnnxIpcContract.TRANSACTION_CANCEL,
                    cancelParcel,
                    null,
                    IBinder.FLAG_ONEWAY,
                )
            } catch (ignored: RemoteException) {
                // Worker already disconnected or died before cancel could be delivered.
            } finally {
                cancelParcel.recycle()
            }
        }
    }
}
