package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Dynamic URL provider supporting multiple download sources.
 * - Config (model_config.json) comes from the public config bucket behind
 *   config.enclave-app.com; that behaviour is unchanged.
 * - HUGGING_FACE specs resolve directly against Hugging Face, pinned to the
 *   catalog's immutable [DownloadFileSpec.huggingFaceRevision] when present
 *   (ENC-869) so an upstream re-publish cannot change bytes under the pinned
 *   sha256. Absent revision (legacy live/cached catalog, or a spec rebuilt
 *   from Room, which does not persist the revision) falls back to the default
 *   branch `main` — migration-safe, but no longer immutable.
 * - HUGGING_FACE_PROXY specs (Gemma) exchange the validated file name for a
 *   short-lived HF CDN signed URL via the `resolveGemmaDownloadUrl` Firebase
 *   callable. The HF token stays server-side; the multi-GB bytes flow from
 *   HF's CDN straight to the client. Callable failures propagate so the
 *   download fails visibly instead of silently falling back to a public URL.
 *   The revision for this path is pinned server-side in the callable
 *   (`GEMMA_HF_REVISION` in functions/), not by the client spec.
 */
class DynamicModelUrlProvider internal constructor(
    private val gemmaUrlResolver: GemmaModelDownloadUrlResolver,
) : ModelUrlProviderPort {
    companion object {
        private val CONFIG_BUCKET_URL = "https://config.enclave-app.com".toHttpUrl()
        private val HF_BASE_URL = "https://huggingface.co".toHttpUrl()

        /** Fallback only for specs without a catalog revision pin (ENC-869). */
        private const val DEFAULT_HF_REVISION = "main"
    }

    override fun getConfigUrl(): String =
        CONFIG_BUCKET_URL
            .newBuilder()
            .addPathSegment("model_config.json")
            .build()
            .toString()

    override suspend fun getModelDownloadUrl(spec: DownloadFileSpec): String {
        val source = resolveSource(spec.source)
        return when (source) {
            DownloadSource.HUGGING_FACE_PROXY -> {
                val fileName =
                    DownloadSecurity.requireSafeFileName(spec.remoteFileName, "remoteFileName")
                gemmaUrlResolver.resolveGemmaDownloadUrl(fileName).url
            }
            DownloadSource.HUGGING_FACE -> {
                val (owner, repo) = DownloadSecurity.requireHuggingFaceRepoId(spec.huggingFaceModelName)
                val fileName = DownloadSecurity.requireSafeFileName(spec.remoteFileName, "remoteFileName")
                val revision =
                    spec.huggingFaceRevision
                        ?.takeIf { it.isNotBlank() }
                        ?.let(DownloadSecurity::requireHuggingFaceRevision)
                        ?: DEFAULT_HF_REVISION

                val builder =
                    HF_BASE_URL
                        .newBuilder()
                        .addPathSegment(owner)
                        .addPathSegment(repo)
                        .addPathSegment("resolve")
                        .addPathSegment(revision)

                spec.huggingFacePath?.takeIf { it.isNotBlank() }?.let { path ->
                    path.split('/').forEach { builder.addPathSegment(it) }
                }

                builder
                    .addPathSegment(fileName)
                    .build()
                    .toString()
            }
        }
    }

    /**
     * Resolves a catalog source token into a [DownloadSource].
     *
     * Accepts both the enum name (`HUGGING_FACE`, `HUGGING_FACE_PROXY`) used by
     * persisted metadata and the short catalog token (`HF`, `HF_PROXY`) used
     * directly in `model_config.json`.
     */
    private fun resolveSource(raw: String): DownloadSource =
        runCatching { DownloadSource.valueOf(raw) }
            .getOrNull()
            ?: DownloadSource.entries.firstOrNull { it.sourceName.equals(raw, ignoreCase = true) }
            ?: throw IllegalArgumentException(
                "Unknown download source: '$raw'. " +
                    "Valid sources: ${DownloadSource.entries.joinToString { "${it.name}/${it.sourceName}" }}",
            )
}
