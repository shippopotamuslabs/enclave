package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Reconciles stored local-model entries against a successfully loaded catalog
 * (ENC-1313). A catalog-sourced entry whose SHA is absent from the catalog is
 * pruned: slot assignments referencing it are cleared (the catalog sync that
 * follows reassigns downloaded replacements, as after a user deletion), its
 * downloaded files are deleted through [ModelFileScannerPort], and its stored
 * metadata is deleted through [LocalModelPort].
 *
 * Provenance: the catalog parse stamps every catalog configuration
 * `isSystemPreset = true`; user-created configurations carry `false`. A
 * stored asset is catalog-sourced only when every configuration is a system
 * preset, so an asset holding any user-created configuration is never pruned.
 * Asset identity against the catalog is the SHA-256, the key the registry
 * sync upserts by.
 *
 * An empty catalog prunes nothing. Callers must only invoke this after a
 * successful catalog load; a failed load never reaches this use case.
 *
 * Pruning is best-effort maintenance: a failure for one asset is contained
 * to that asset and never stops pruning the remaining stale assets or
 * escapes this use case, so it cannot break the catalog sync that follows.
 */
open class PruneStaleLocalModelsUseCase
    @Inject
    constructor(
        private val localModelPort: LocalModelPort,
        private val defaultModelPort: DefaultModelPort,
        private val modelFileScanner: ModelFileScannerPort,
    ) {
        open suspend operator fun invoke(catalog: ParsedModelCatalog) {
            if (catalog.assets.isEmpty()) return

            val catalogShas = catalog.assets.mapTo(mutableSetOf()) { it.metadata.sha256.lowercase() }
            val staleAssets =
                localModelPort.getAllLocalAssets().filter { asset ->
                    asset.isCatalogSourced() && asset.metadata.sha256.lowercase() !in catalogShas
                }

            staleAssets.forEach { asset ->
                try {
                    clearAssignmentsReferencing(asset)
                    modelFileScanner.deleteModelFile(asset.metadata.id)
                    localModelPort.deleteLocalModelMetadata(asset.metadata.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (@Suppress("SwallowedException") e: Exception) {
                    // Best-effort prune: one asset's failure must not stop the
                    // remaining assets or break catalog sync.
                }
            }
        }

        private suspend fun clearAssignmentsReferencing(asset: LocalModelAsset) {
            val configIds = asset.configurations.mapTo(mutableSetOf()) { it.id }
            defaultModelPort
                .observeDefaults()
                .first()
                .filter { default -> default.localConfigId in configIds }
                .forEach { default -> defaultModelPort.clearDefault(default.modelType) }
        }
    }

/** Catalog-sourced when the asset holds at least one configuration and all are system presets. */
internal fun LocalModelAsset.isCatalogSourced(): Boolean =
    configurations.isNotEmpty() && configurations.all { it.isSystemPreset }
