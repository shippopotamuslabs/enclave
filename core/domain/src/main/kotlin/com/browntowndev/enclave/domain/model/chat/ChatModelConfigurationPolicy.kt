package com.browntowndev.enclave.domain.model.chat

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Policy for determining whether at least one chat inference model slot
 * has a configured local or BYOK backend (ENC-861, ENC-855 rule 5).
 */
object ChatModelConfigurationPolicy {
    val CHAT_MODEL_TYPES: Set<ModelType> =
        setOf(
            ModelType.FAST,
            ModelType.THINKING,
            ModelType.MAIN,
            ModelType.DRAFT_ONE,
            ModelType.DRAFT_TWO,
            ModelType.FINAL_SYNTHESIS,
        )

    fun hasConfiguredChatModel(assignments: List<DefaultModelAssignment>): Boolean =
        assignments.any { assignment ->
            assignment.modelType in CHAT_MODEL_TYPES &&
                (assignment.localConfigId != null ||
                    assignment.apiConfigId != null ||
                    assignment.source == ModelSource.PROVIDED)
        }
}
