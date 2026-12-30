package com.browntowndev.enclave.application.port.telemetry

/**
 * Remote Config gate for verbose decision tracing (ENC-1354). The flag
 * gates only `VERBOSE` trace emission; it never changes behavior, and
 * `DECISION`-level traces are always emitted subject to normal
 * telemetry consent inside the Telemetry implementation.
 */
interface DecisionTracingVerbosePort {
    fun isVerboseEnabled(): Boolean
}

/** Verbose tracing always off; the default for manual constructions (ENC-1354). */
object NoopDecisionTracingVerbosePort : DecisionTracingVerbosePort {
    override fun isVerboseEnabled(): Boolean = false
}
