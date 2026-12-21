package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser
import com.browntowndev.enclave.domain.util.ParseOutcome
import javax.inject.Inject

/**
 * Application boundary for append-blocks artifact-id extraction (ENC-788
 * slice 7): feature delegates call this use case instead of invoking the
 * domain wire-format parser directly, so JSON tool-result decoding stays
 * behind the application layer. Behavior is exactly
 * [AppendBlocksToolResultParser.artifactIdFromResultJson], lifted into a
 * typed [ParseOutcome]: a present id is [ParseOutcome.Parsed]; a null,
 * blank, malformed, or id-less payload is [ParseOutcome.NotThisFormat].
 */
open class ParseAppendBlocksArtifactIdUseCase
    @Inject
    constructor() {
        open fun execute(resultJson: String?): ParseOutcome<String> =
            AppendBlocksToolResultParser.artifactIdFromResultJson(resultJson)?.let { id ->
                ParseOutcome.Parsed(id)
            } ?: ParseOutcome.NotThisFormat
    }
