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
 * once the queue is exhausted.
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

    override suspend fun invoke(
        modelType: ModelType,
        target: DefaultModelTarget,
    ): SetDefaultModelOutcome {
        calls += Args(modelType, target)
        return if (outcomeQueue.isEmpty()) outcomeToReturn else outcomeQueue.removeAt(0)
    }
}
