package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.domain.model.media.StudioTemplate

fun StudioTemplate.toUi(): StudioTemplateUi =
    StudioTemplateUi(
        id = id,
        name = name,
        exampleUri = exampleUri,
        promptPrefix = promptPrefix,
        promptSuffix = promptSuffix,
    )

fun StudioTemplateUi.toDomain(): StudioTemplate =
    StudioTemplate(
        id = id,
        name = name,
        exampleUri = exampleUri,
        promptPrefix = promptPrefix,
        promptSuffix = promptSuffix,
    )

fun SpeechState.toUi(): StudioSpeechStateUi =
    when (this) {
        is SpeechState.Idle -> StudioSpeechStateUi.Idle
        is SpeechState.ModelLoading -> StudioSpeechStateUi.ModelLoading
        is SpeechState.Listening -> StudioSpeechStateUi.Listening(volume = volume, tick = tick)
        is SpeechState.Partial -> StudioSpeechStateUi.Partial(text = text)
        is SpeechState.Transcribing -> StudioSpeechStateUi.Transcribing
        is SpeechState.FinalText -> StudioSpeechStateUi.FinalText(text = text)
        is SpeechState.Error -> StudioSpeechStateUi.Error(message = message)
    }

fun StudioSpeechStateUi.toDomain(): SpeechState =
    when (this) {
        is StudioSpeechStateUi.Idle -> SpeechState.Idle
        is StudioSpeechStateUi.ModelLoading -> SpeechState.ModelLoading
        is StudioSpeechStateUi.Listening -> SpeechState.Listening(volume = volume, tick = tick)
        is StudioSpeechStateUi.Partial -> SpeechState.Partial(text = text)
        is StudioSpeechStateUi.Transcribing -> SpeechState.Transcribing
        is StudioSpeechStateUi.FinalText -> SpeechState.FinalText(text = text)
        is StudioSpeechStateUi.Error -> SpeechState.Error(message = message)
    }
