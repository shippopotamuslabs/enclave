package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser
import javax.inject.Inject

/**
 * Application boundary for append-blocks artifact-id extraction (ENC-788
 * slice 7): feature delegates call this use case instead of invoking the
 * domain wire-format parser directly, so JSON tool-result decoding stays
 * behind the application layer. Behavior is exactly
 * [AppendBlocksToolResultParser.artifactIdFromResultJson]: the artifact id
 * when present, or null for a null, blank, malformed, or id-less payload.
 */
open class ParseAppendBlocksArtifactIdUseCase
    @Inject
    constructor() {
        open fun execute(resultJson: String?): String? =
            AppendBlocksToolResultParser.artifactIdFromResultJson(resultJson)
    }
