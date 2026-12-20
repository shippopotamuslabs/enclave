package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.util.ArtifactIntentPolicy
import com.browntowndev.enclave.domain.util.CodingIntentPolicy
import com.browntowndev.enclave.domain.util.SearchIntentPolicy

data class ToolIntentActivationDecision(
    val activateArtifactTools: Boolean,
    val activateCodingTools: Boolean,
    val activateSearchX: Boolean,
    val runWebPreRetrieval: Boolean,
)

object ToolIntentActivationPolicy {
    fun resolve(
        prompt: String,
        embedding: FloatArray?,
        settings: SettingsData,
        classifier: SearchIntentClassifierPort,
        cacAccess: CacAccess = CacAccess.Hidden,
    ): ToolIntentActivationDecision {
        val activateArtifactTools = ArtifactIntentPolicy.needsArtifactTools(prompt)
        // Coding fires like the artifact lane: computed before the embedding /
        // web-search early returns, gated on live CAC access (ENC-971/ENC-1032).
        val activateCodingTools =
            cacAccess == CacAccess.Live && CodingIntentPolicy.needsCodingTools(prompt)

        var activateSearchX = false
        var runWebPreRetrieval = false

        if (embedding != null && settings.isWebSearchSkillConfigured) {
            val heuristicNonSearch = SearchIntentPolicy.isHeuristicNonSearchPrompt(prompt)
            val researchBypass = SearchIntentPolicy.hasConcurrentResearchIntent(prompt)

            if (!(heuristicNonSearch && !researchBypass)) {
                val needsSearch =
                    classifier.requiresSearch(
                        embedding,
                        threshold = SearchIntentPolicy.PRE_RETRIEVAL_THRESHOLD,
                    )
                activateSearchX = needsSearch && settings.isXSearchSkillConfigured
                runWebPreRetrieval = needsSearch
            }
        }

        return ToolIntentActivationDecision(
            activateArtifactTools = activateArtifactTools,
            activateCodingTools = activateCodingTools,
            activateSearchX = activateSearchX,
            runWebPreRetrieval = runWebPreRetrieval,
        )
    }
}
