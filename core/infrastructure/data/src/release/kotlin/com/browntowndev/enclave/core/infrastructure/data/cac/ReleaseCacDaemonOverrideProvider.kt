package com.browntowndev.enclave.core.infrastructure.data.cac

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Release builds never override the CAC gateway (ENC-1032).
 */
@Singleton
class ReleaseCacDaemonOverrideProvider
    @Inject
    constructor() : CacDaemonOverrideProvider {
        override fun override(): CacDaemonOverride? = null
    }
