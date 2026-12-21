package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.util.NativeToolResultFormatter
import javax.inject.Inject

/**
 * Application boundary for live-voice tool-result payloads (ENC-788
 * slice 7): feature delegates call this use case instead of invoking the
 * domain formatter directly. JSON encoding stays in
 * [NativeToolResultFormatter] (the existing domain-held wire-format
 * precedent); this use case only routes to it, so behavior is unchanged.
 */
open class FormatLiveVoiceToolResultUseCase
    @Inject
    constructor() {
        open fun toolNotAllowedResultJson(toolName: String): String =
            NativeToolResultFormatter.toolNotAllowedResultJson(toolName)

        open fun toolErrorResultJson(message: String?): String =
            NativeToolResultFormatter.toolErrorResultJson(message)

        open fun toolOutboundBlockedResultJson(): String =
            NativeToolResultFormatter.toolOutboundBlockedResultJson()
    }
