package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.artifact.mergeArtifactGenerationRequests
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot

/**
 * Adds media uris not already present, aligning ids/types/prompts by index when
 * supplied (order is assumed preserved between uris, ids, types, prompts).
 */
internal fun addMediaIfAbsent(
    accumulator: MessageAccumulator,
    mediaUris: List<String>,
    mediaIds: List<String>,
    mediaTypes: List<String>,
    prompts: List<String>,
) {
    mediaUris.forEachIndexed { index, newUri ->
        if (accumulator.generatedMediaUris.none { it == newUri }) {
            accumulator.generatedMediaUris.add(newUri)
            if (index < mediaIds.size) accumulator.generatedMediaAssetIds.add(mediaIds[index])
            if (index < mediaTypes.size) accumulator.generatedMediaTypes.add(mediaTypes[index])
            if (index < prompts.size) accumulator.generatedMediaPrompts.add(prompts[index])
        }
    }
}

/** Merges snapshot artifacts (port-attached placeholders upgrade when inference emits the full doc). */
internal fun syncSnapshotArtifacts(
    accumulator: MessageAccumulator,
    snapshot: MessageSnapshot,
) {
    val mergedArtifacts =
        mergeArtifactGenerationRequests(accumulator.artifacts.toList(), snapshot.artifacts)
    accumulator.artifacts.clear()
    accumulator.artifacts.addAll(mergedArtifacts)
}

/** Adds snapshot web search sources whose URLs are not already present. */
internal fun syncSnapshotSources(
    accumulator: MessageAccumulator,
    snapshot: MessageSnapshot,
) {
    snapshot.webSearchSources.forEach { snapshotSource ->
        if (accumulator.webSearchSources.none { it.url == snapshotSource.url }) {
            accumulator.webSearchSources.add(snapshotSource)
        }
    }
}
