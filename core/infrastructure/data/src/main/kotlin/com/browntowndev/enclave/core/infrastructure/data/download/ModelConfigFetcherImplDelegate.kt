package com.browntowndev.enclave.core.infrastructure.data.download
import android.content.Context
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import java.io.File

internal class ModelConfigFetcherImplDelegate(
    private val context: Context,
    private val loggingPort: LoggingPort,
    private val parseDelegate: ModelConfigFetcherImplParseDelegate,
) {
    fun isStaleCatalogJson(bodyString: String): Boolean = bodyString.contains(LEGACY_SDXL_DIFFUSION_FILE)

    fun isStaleCatalog(catalog: ParsedModelCatalog): Boolean =
        catalog.assets.any { asset -> asset.metadata.localFileName == LEGACY_SDXL_DIFFUSION_FILE }

    fun catalogCacheFile(): File = File(context.filesDir, CATALOG_CACHE_FILE_NAME)

    fun persistCatalogJson(bodyString: String) {
        runCatching {
            catalogCacheFile().writeText(bodyString)
        }.onFailure { error ->
            loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Failed to persist model catalog cache: ${error.message}")
        }
    }

    fun loadCatalogFromDisk(): ParsedModelCatalog? {
        val file = catalogCacheFile()
        if (!file.exists()) {
            return null
        }
        val body =
            runCatching { file.readText() }
                .onFailure { error ->
                    loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Failed to read model catalog cache: ${error.message}")
                }.getOrNull()
                ?: return null
        if (isStaleCatalogJson(body)) {
            loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Discarding stale model catalog cache (legacy SDXL GGUF filename)")
            file.delete()
            return null
        }
        return runCatching {
            parseDelegate.parseCatalogFromJson(body).catalog
        }.onFailure { error ->
            loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Failed to parse model catalog cache: ${error.message}")
        }.getOrNull()
    }
}
