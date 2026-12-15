package com.browntowndev.enclave.application.usecase.download

import javax.inject.Inject

/** Bundled use cases for observing and acting on in-feature optional-pack prompts (ENC-862). */
class InFeatureOptionalPackUseCases
    @Inject
    constructor(
        val observePrompt: ObserveInFeatureOptionalPackPromptUseCase,
        val executeAction: ExecuteInFeaturePackActionUseCase,
    )
