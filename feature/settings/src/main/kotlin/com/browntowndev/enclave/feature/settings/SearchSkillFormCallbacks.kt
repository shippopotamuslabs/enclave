package com.browntowndev.enclave.feature.settings

data class SearchSkillFormCallbacks(
    val onEnabledChange: (Boolean) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onClearSavedKey: () -> Unit,
)
