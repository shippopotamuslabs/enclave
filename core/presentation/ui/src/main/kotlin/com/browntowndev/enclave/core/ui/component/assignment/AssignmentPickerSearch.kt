package com.browntowndev.enclave.core.ui.component.assignment

private fun String?.asQuery(): String = this?.trim()?.lowercase().orEmpty()

private fun matchesQuery(
    query: String,
    haystacks: Iterable<String?>,
): Boolean {
    if (query.isEmpty()) return true
    return haystacks.any { it.asQuery().contains(query) }
}

/** Whole-picker search (ENC-639 item 5): display name, model id, or provider. */
internal fun ProvidedModelAssetUi.matchesProvidedPickerQuery(query: String): Boolean =
    matchesQuery(
        query.asQuery(),
        listOf(displayName, modelId, "Enclave Cloud", "OpenRouter"),
    )

/** Whole-picker search (ENC-639 item 5): asset or any preset display name, model id, or provider. */
internal fun ApiModelAssetUi.matchesApiPickerQuery(query: String): Boolean {
    val normalized = query.asQuery()
    if (normalized.isEmpty()) return true
    val assetHaystacks =
        listOf(displayName, provider.displayName) +
            configurations.flatMap { listOf(it.displayName, it.modelId) }
    return matchesQuery(normalized, assetHaystacks)
}

/** Whole-picker search (ENC-639 item 5): asset or any preset display name, model id, or provider. */
internal fun LocalModelAssetUi.matchesLocalPickerQuery(query: String): Boolean {
    val normalized = query.asQuery()
    if (normalized.isEmpty()) return true
    val assetHaystacks =
        listOf(friendlyName, huggingFaceModelName, providerName) +
            configurations.map { it.displayName }
    return matchesQuery(normalized, assetHaystacks)
}
