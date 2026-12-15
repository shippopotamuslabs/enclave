package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DynamicModelUrlProviderTest {
    /** Fake resolver: records the requested file name and returns a scripted URL. */
    private class FakeResolver(
        var resolvedUrl: String =
            "https://us.aws.cdn.hf.co/xet-bridge-us/abc/gemma-4-E4B-it.litertlm?Expires=1796843902&Signature=test",
        var failure: Throwable? = null,
    ) : GemmaModelDownloadUrlResolver {
        val requestedFileNames = mutableListOf<String>()

        override suspend fun resolveGemmaDownloadUrl(fileName: String): ResolvedGemmaDownloadUrl {
            requestedFileNames += fileName
            failure?.let { throw it }
            return ResolvedGemmaDownloadUrl(url = resolvedUrl, expiresAtMillis = 1_700_000_000_000L)
        }
    }

    private lateinit var resolver: FakeResolver
    private lateinit var urlProvider: DynamicModelUrlProvider

    @BeforeEach
    fun setup() {
        resolver = FakeResolver()
        urlProvider = DynamicModelUrlProvider(resolver)
    }

    @Test
    fun getModelDownloadUrl_resolvesViaProxy_whenSourceIsHuggingFaceProxy() =
        runTest {
            // Given
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE_PROXY",
                    fileName = "gemma-4-E4B-it.litertlm",
                    huggingFaceModelName = "litert-community/gemma-4-E4B-it-litert-lm",
                )

            // When
            val url = urlProvider.getModelDownloadUrl(spec)

            // Then: only the validated file name crosses to the callable; the
            // returned HF CDN signed URL is used directly by the downloader.
            assertEquals(listOf("gemma-4-E4B-it.litertlm"), resolver.requestedFileNames)
            assertEquals(resolver.resolvedUrl, url)
        }

    @Test
    fun getModelDownloadUrl_resolvesViaProxy_whenSourceIsHfProxyToken() =
        runTest {
            // Given: catalog token form used in model_config.json
            val spec =
                createFileSpec(
                    source = "HF_PROXY",
                    fileName = "gemma-4-E4B-it.litertlm",
                )

            // When
            val url = urlProvider.getModelDownloadUrl(spec)

            // Then
            assertEquals(listOf("gemma-4-E4B-it.litertlm"), resolver.requestedFileNames)
            assertEquals(resolver.resolvedUrl, url)
        }

    @Test
    fun getModelDownloadUrl_propagatesCallableFailure_withoutFallback() =
        runTest {
            // Given: the callable fails (e.g. permission-denied for non-subscribers)
            resolver.failure = RuntimeException("PERMISSION_DENIED")
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE_PROXY",
                    fileName = "gemma-4-E4B-it.litertlm",
                )

            // When / Then: the failure propagates; no direct HF URL is returned
            val error = runCatching { urlProvider.getModelDownloadUrl(spec) }.exceptionOrNull()
            assertTrue(error is RuntimeException)
            assertEquals("PERMISSION_DENIED", error?.message)
            assertEquals(listOf("gemma-4-E4B-it.litertlm"), resolver.requestedFileNames)
        }

    @Test
    fun getModelDownloadUrl_returnsHFUrl_whenSourceIsHF() =
        runTest {
            // Given: chat-title style direct HF spec (repo + subpath + file)
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE",
                    huggingFaceModelName = "LiquidAI/LFM2.5-350M-ONNX",
                    huggingFacePath = "onnx",
                    fileName = "model_q4.onnx",
                )

            // When
            val url = urlProvider.getModelDownloadUrl(spec)

            // Then: direct HF resolve URL, proxy resolver untouched
            assertEquals(
                "https://huggingface.co/LiquidAI/LFM2.5-350M-ONNX/resolve/main/onnx/model_q4.onnx",
                url,
            )
            assertTrue(resolver.requestedFileNames.isEmpty())
        }

    @Test
    fun getModelDownloadUrl_usesPinnedRevision_whenPresent() =
        runTest {
            val revision = "0123456789abcdef0123456789abcdef01234567"
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE",
                    huggingFaceModelName = "LiquidAI/LFM2.5-350M-ONNX",
                    huggingFacePath = "onnx",
                    fileName = "model_q4.onnx",
                    huggingFaceRevision = revision,
                )

            val url = urlProvider.getModelDownloadUrl(spec)

            assertEquals(
                "https://huggingface.co/LiquidAI/LFM2.5-350M-ONNX/resolve/$revision/onnx/model_q4.onnx",
                url,
            )
        }

    @Test
    fun getModelDownloadUrl_rejectsTraversalRevision() =
        runTest {
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE",
                    huggingFaceModelName = "owner/repo",
                    fileName = "model.gguf",
                    huggingFaceRevision = "main/../../other",
                )

            val error = runCatching { urlProvider.getModelDownloadUrl(spec) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }

    @Test
    fun getConfigUrl_returnsConfigUrl_unchanged() {
        assertEquals("https://config.enclave-app.com/model_config.json", urlProvider.getConfigUrl())
        assertTrue(resolver.requestedFileNames.isEmpty())
    }

    @Test
    fun getModelDownloadUrl_rejectsTraversalInRemoteFileName() =
        runTest {
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE_PROXY",
                    fileName = "../secrets.db",
                )

            val error = runCatching { urlProvider.getModelDownloadUrl(spec) }.exceptionOrNull()
            assertTrue(error is SecurityException)
            assertTrue(resolver.requestedFileNames.isEmpty())
        }

    @Test
    fun getModelDownloadUrl_rejectsInvalidHuggingFaceRepoId() =
        runTest {
            val spec =
                createFileSpec(
                    source = "HUGGING_FACE",
                    huggingFaceModelName = "user/repo/extra",
                    fileName = "model.gguf",
                )

            val error = runCatching { urlProvider.getModelDownloadUrl(spec) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(resolver.requestedFileNames.isEmpty())
        }

    private fun createFileSpec(
        source: String,
        fileName: String = "model.gguf",
        huggingFaceModelName: String = "",
        huggingFacePath: String? = null,
        huggingFaceRevision: String? = null,
    ): DownloadFileSpec =
        DownloadFileSpec(
            remoteFileName = fileName,
            localFileName = fileName,
            sha256 = "abc123",
            sizeInBytes = 1000L,
            huggingFaceModelName = huggingFaceModelName,
            huggingFacePath = huggingFacePath,
            huggingFaceRevision = huggingFaceRevision,
            source = source,
            modelFileFormat = "GGUF",
        )
}
