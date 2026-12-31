package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable

/** Mirror of domain dictation style (ENC-1157). */
@Immutable
enum class DictationStyleUi(
    val displayName: String,
) {
    RAW("Raw"),
    POLISHED("Polished"),
}

internal fun DictationStyleUi.toDomain(): com.browntowndev.enclave.domain.model.settings.DictationStyle =
    when (this) {
        DictationStyleUi.RAW -> com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW
        DictationStyleUi.POLISHED -> com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED
    }

internal fun com.browntowndev.enclave.domain.model.settings.DictationStyle.toUi(): DictationStyleUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW -> DictationStyleUi.RAW
        com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED -> DictationStyleUi.POLISHED
    }
