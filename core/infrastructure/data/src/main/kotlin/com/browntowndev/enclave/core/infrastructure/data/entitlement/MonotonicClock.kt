package com.browntowndev.enclave.core.infrastructure.data.entitlement

import javax.inject.Inject
import javax.inject.Singleton

interface MonotonicClock {
    fun elapsedRealtimeMillis(): Long
}

@Singleton
class SystemMonotonicClock
    @Inject
    constructor() : MonotonicClock {
        override fun elapsedRealtimeMillis(): Long = android.os.SystemClock.elapsedRealtime()
    }
