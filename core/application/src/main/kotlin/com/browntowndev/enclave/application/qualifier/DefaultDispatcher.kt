package com.browntowndev.enclave.application.qualifier

import javax.inject.Qualifier

/**
 * Qualifier for the `Dispatchers.Default` coroutine dispatcher.
 * The unqualified `CoroutineDispatcher` binding is `Dispatchers.IO`
 * (see `LlamaDispatchersModule.provideIoDispatcher`); consumers that
 * need the Default dispatcher (ENC-780) request it with this qualifier
 * instead of hardcoding `Dispatchers.Default`.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.VALUE_PARAMETER,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.FIELD,
)
annotation class DefaultDispatcher
