package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LivingPublishGateOutcome
import com.browntowndev.enclave.application.port.repository.LivingPublishGatePort
import com.browntowndev.enclave.application.port.repository.LivingPublishGateRequest
import com.browntowndev.enclave.domain.model.cac.CacStateSchemaExtractor
import com.browntowndev.enclave.domain.model.cac.LivingPublishGateInput
import com.browntowndev.enclave.domain.model.cac.LivingPublishGatePolicy
import com.browntowndev.enclave.domain.model.cac.LivingPublishPrecheck
import com.browntowndev.enclave.domain.model.cac.PublishGateFailure
import com.browntowndev.enclave.domain.model.cac.PublishGateFailureReason

/**
 * Fake publish gate (ENC-1096): runs the real pure domain checks and
 * simulates the WebView load test via [loadErrors]. Set [forcedFailures]
 * to refuse every candidate with fixed reasons.
 */
class FakeLivingPublishGatePort : LivingPublishGatePort {
    var loadErrors: List<String> = emptyList()
    var loadTimedOut: Boolean = false
    var forcedFailures: List<PublishGateFailure>? = null
    val requests = mutableListOf<LivingPublishGateRequest>()

    override suspend fun evaluate(request: LivingPublishGateRequest): LivingPublishGateOutcome {
        requests += request
        forcedFailures?.let { return LivingPublishGateOutcome.Failed(it) }
        val precheck =
            LivingPublishGatePolicy.check(
                LivingPublishGateInput(
                    htmlText = request.htmlText,
                    extraction = CacStateSchemaExtractor.extract(request.htmlText),
                    savedStateJson = request.savedStateJson,
                    migrations = request.migrations,
                    existingCarriesStateOrSchema = request.existingCarriesStateOrSchema,
                    manifestSchemaVersion = request.manifestSchemaVersion,
                    manifestSchemaHash = request.manifestSchemaHash,
                ),
            )
        return when (precheck) {
            is LivingPublishPrecheck.Failed -> LivingPublishGateOutcome.Failed(precheck.reasons)
            is LivingPublishPrecheck.Passed -> loadOutcome(precheck)
        }
    }

    private fun loadOutcome(precheck: LivingPublishPrecheck.Passed): LivingPublishGateOutcome {
        if (!precheck.plan.loadTestRequired) return LivingPublishGateOutcome.Passed(precheck.plan)
        if (loadTimedOut) {
            return LivingPublishGateOutcome.Failed(listOf(PublishGateFailure(PublishGateFailureReason.LOAD_TIMEOUT)))
        }
        if (loadErrors.isNotEmpty()) {
            val failures = loadErrors.map { PublishGateFailure(PublishGateFailureReason.LOAD_ERROR, detail = it) }
            return LivingPublishGateOutcome.Failed(failures)
        }
        return LivingPublishGateOutcome.Passed(precheck.plan)
    }
}
