package com.browntowndev.enclave.feature.history

data class HistoryRouteNavCallbacks(
    val onNavigateBack: () -> Unit,
    val onNavigateToChat: (String?) -> Unit,
    val onNavigateToStudio: () -> Unit,
    val onNavigateToLibrary: () -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onNavigateToDocumentItem: (String) -> Unit,
)
