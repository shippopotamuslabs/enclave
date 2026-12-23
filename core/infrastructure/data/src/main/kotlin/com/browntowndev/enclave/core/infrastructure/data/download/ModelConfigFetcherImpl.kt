package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelConfigFetcherImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val okHttpClient: OkHttpClient,
        private val modelUrlProvider: ModelUrlProviderPort,
        private val loggingPort: LoggingPort,
    ) : ModelConfigFetcherPort {
        private val parseDelegate =
            ModelConfigFetcherImplParseDelegate(
                okHttpClient = okHttpClient,
                modelUrlProvider = modelUrlProvider,
                loggingPort = loggingPort,
                toLocalModelAssets = { assets -> toLocalModelAssets(assets) },
            )
        private val delegate = ModelConfigFetcherImplDelegate(context = context, loggingPort = loggingPort, parseDelegate = parseDelegate)

        @Volatile
        private var lastSuccessfulCatalog: ParsedModelCatalog? = null

        override suspend fun getPersistedParsedCatalog(): Result<ParsedModelCatalog> =
            withContext(Dispatchers.IO) {
                discardStaleCatalogCacheIfNeeded()
                lastSuccessfulCatalog?.let { cached ->
                    if (!delegate.isStaleCatalog(cached)) {
                        return@withContext Result.success(cached)
                    }
                    lastSuccessfulCatalog = null
                }
                delegate.loadCatalogFromDisk()?.let { catalog ->
                    lastSuccessfulCatalog = catalog
                    return@withContext Result.success(catalog)
                }
                Result.failure(IllegalStateException("No persisted model catalog available"))
            }

        override suspend fun fetchParsedCatalog(): Result<ParsedModelCatalog> =
            withContext(Dispatchers.IO) {
                discardStaleCatalogCacheIfNeeded()
                try {
                    val bodyString = parseDelegate.fetchRemoteConfigBody()
                    val parsed = parseDelegate.parseCatalogFromJson(bodyString)
                    lastSuccessfulCatalog = parsed.catalog
                    if (parsed.droppedCount == 0) {
                        delegate.persistCatalogJson(bodyString)
                    } else {
                        loggingPort.warning(
                            MODEL_CONFIG_FETCHER_TAG,
                            "Not persisting degraded model catalog " +
                                "(${parsed.droppedCount} skipped for unknown utility_type)",
                        )
                    }
                    Result.success(parsed.catalog)
                } catch (e: Exception) {
                    loggingPort.error(MODEL_CONFIG_FETCHER_TAG, "Failed to fetch model config: ${e.message}", e)
                    resolveCatalogAfterFetchFailure(e)
                }
            }

        override suspend fun fetchRemoteConfig(): Result<List<LocalModelAsset>> = fetchParsedCatalog().map { it.assets }

        private fun resolveCatalogAfterFetchFailure(cause: Exception): Result<ParsedModelCatalog> {
            lastSuccessfulCatalog?.let { cached ->
                if (!delegate.isStaleCatalog(cached)) {
                    loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Serving in-memory model catalog (${cached.packs.size} packs)")
                    return Result.success(cached)
                }
                lastSuccessfulCatalog = null
            }
            delegate.loadCatalogFromDisk()?.let { catalog ->
                lastSuccessfulCatalog = catalog
                loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Serving on-disk model catalog (${catalog.packs.size} packs)")
                return Result.success(catalog)
            }
            return Result.failure(cause)
        }

        private fun discardStaleCatalogCacheIfNeeded() {
            val file = delegate.catalogCacheFile()
            if (!file.exists()) {
                return
            }
            val body =
                runCatching { file.readText() }.getOrNull()
                    ?: return
            if (!delegate.isStaleCatalogJson(body)) {
                return
            }
            loggingPort.warning(MODEL_CONFIG_FETCHER_TAG, "Discarding stale model catalog cache (legacy SDXL GGUF filename)")
            file.delete()
            lastSuccessfulCatalog = null
        }

        /**
         * Converts RemoteModelAsset list to a list of LocalModelAsset.
         * Each asset naturally contains its configurations; no deduplication needed.
         */
        override fun toLocalModelAssets(assets: List<RemoteModelAsset>): List<LocalModelAsset> {
            val catalogIdentities =
                assets.map { asset ->
                    CatalogFileIdentity(
                        fileName = asset.fileName,
                        sha256 = asset.sha256,
                        huggingFacePath = asset.huggingFacePath,
                        utilityType = asset.utilityType,
                    )
                }
            return assets.map { asset ->
                parseDelegate.toLocalModelAsset(
                    asset = asset,
                    catalogIdentities = catalogIdentities,
                )
            }
        }
    }
