package com.browntowndev.enclave.application.qualifier

import javax.inject.Qualifier

/**
 * Qualifier for the confined single-thread dispatcher that runs the
 * chat UI reducer. The reducer collaborators hold non-thread-safe
 * caches, so the dispatcher must never execute tasks concurrently.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.VALUE_PARAMETER,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.FIELD,
)
annotation class ChatReducerDispatcher
