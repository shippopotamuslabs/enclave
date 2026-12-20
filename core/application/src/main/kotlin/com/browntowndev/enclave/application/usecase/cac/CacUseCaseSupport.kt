package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.CancellationException

/** Shared CAC use-case wrapper: rethrow cancellation, map [CacRemoteException] to a typed result. */
internal suspend fun <R> runCac(
    block: suspend () -> R,
    onRemote: (CacRemoteException) -> R,
): R =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: CacRemoteException) {
        onRemote(error)
    }
