package com.browntowndev.enclave.core.logging

/**
 * Outer-layer logging port (ENC-270: owned by :core:infrastructure:logging, never by
 * :core:domain). Strictly local operational logging (ENC-271, ENC-1288): unexpected
 * failures route through `CrashBoundary` in `:core:crash-boundary`, not through
 * this port.
 */
interface LoggingPort : LocalLoggingPort
