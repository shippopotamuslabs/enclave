package com.browntowndev.enclave.core.infrastructure.inference.appendonly

internal object ProviderAppendOnlyContextFactory {
    fun create(onLogCleared: ((reason: String) -> Unit)? = null): ProviderAppendOnlyContext =
        ProviderAppendOnlyContext(onLogCleared = onLogCleared)
}
