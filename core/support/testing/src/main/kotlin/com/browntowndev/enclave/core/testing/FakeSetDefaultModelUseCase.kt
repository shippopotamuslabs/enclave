package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase

/**
 * Recording [SetDefaultModelUseCase] fake (ENC-28; consolidated under ENC-784).
 *
 * [Args]/[calls] record the sealed target in call order. Outcomes are
 * returned from [outcomeQueue] in order, falling back to [outcomeToReturn]
 * once the queue is exhausted. When [onSuccess] is set, a successful
 * assignment also invokes it (ENC-1455: tests that need the assignment
 * visible in a defaults port wire the port write explicitly; the
 * default null leaves the assignment invisible).
 */
class FakeSetDefaultModelUseCase : SetDefaultModelUseCase {
    data class Args(
        val modelType: ModelType,
        val target: DefaultModelTarget,
    )

    val calls = mutableListOf<Args>()

    /** Outcomes returned in order; [outcomeToReturn] once exhausted. */
    val outcomeQueue = mutableListOf<SetDefaultModelOutcome>()

    var outcomeToReturn: SetDefaultModelOutcome = SetDefaultModelOutcome.Success

    /** Runs after a successful assignment; null by default (invisible assignment). */
    var onSuccess: (suspend (ModelType, DefaultModelTarget) -> Unit)? = null

    override suspend fun invoke(
        modelType: ModelType,
        target: DefaultModelTarget,
    ): SetDefaultModelOutcome {
        calls += Args(modelType, target)
        val outcome = if (outcomeQueue.isEmpty()) outcomeToReturn else outcomeQueue.removeAt(0)
        if (outcome == SetDefaultModelOutcome.Success) {
            onSuccess?.invoke(modelType, target)
        }
        return outcome
    }
}
