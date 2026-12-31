package com.browntowndev.enclave.feature.studio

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
