package com.browntowndev.enclave.domain.model.telemetry

/**
 * Canon classification of a failure (CODE-STYLE-GOSPEL section 11):
 * expected failures are the system doing its job and are recorded as outcome
 * telemetry; exceptional failures are the system broken and are alert-worthy
 * exception records. Classification by semantic owner, never by mechanism.
 */
enum class FailureClassification {
    EXPECTED,
    EXCEPTIONAL,
}
