package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.media.FalImageGenerationAdapter
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class FalImageGenerationAdapterTest {
    private val falService = SequencedFalService()
    private val providedMediaClient = FakeProvidedMediaClient()
    private val adapter =
        FalImageGenerationAdapter(
            falService = falService,
            providedMediaClient = providedMediaClient,
        )

    @Test
    fun generateImage_withImageResolution_includesResolutionInRequestBody() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()

            adapter.generateImage(
                prompt = "draw",
                vaultCredentialId = null,
                modelId = "fal-ai/flux",
                settings = ImageGenerationSettings(imageResolution = "2K"),
            )

            val call = providedMediaClient.calls.single()
            assertEquals("providedImageGeneration", call.functionName)
            assertEquals("2K", call.body["resolution"]?.jsonPrimitive?.content)
            assertNull(call.body["credentialId"])
        }

    @Test
    fun generateImage_vaulted_includesCredentialIdInRequestBody() =
        runTest {
            providedMediaClient.result =
                buildJsonObject {
                    put(
                        "images",
                        buildJsonArray {
                            add(buildJsonObject { put("url", "https://cdn.test/image.png") })
                        },
                    )
                }
            falService.resolveMediaBytesResult = "png".toByteArray()

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = "cred-9",
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(aspectRatio = AspectRatio.SIXTEEN_NINE),
                    referenceImage = "ref".toByteArray(),
                )

            assertTrue(result.isSuccess)
            assertArrayEquals("png".toByteArray(), result.getOrThrow().single())
            assertEquals(
                "cred-9",
                providedMediaClient.calls
                    .single()
                    .body["credentialId"]
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun generateImage_finalUrlPrefersPrimaryOverPreview() =
        runTest {
            providedMediaClient.result =
                buildJsonObject {
                    put("image_url", "https://cdn.test/image.png")
                    put("preview_url", "https://cdn.test/preview.png")
                }
            falService.resolveMediaBytesResult = "png".toByteArray()

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(),
                )

            assertTrue(result.isSuccess)
            assertArrayEquals("png".toByteArray(), result.getOrThrow().single())
            assertTrue(falService.resolvedMediaUrls.none { it == "https://cdn.test/preview.png" })
        }

    @Test
    fun generateImage_resultHasDataUri_decodesWithoutDownload() =
        runTest {
            val bytes = "png".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(bytes)}"
            providedMediaClient.result = buildJsonObject { put("image_url", dataUri) }
            falService.resolveMediaBytesResult = bytes

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(),
                )

            assertTrue(result.isSuccess)
            assertArrayEquals(bytes, result.getOrThrow().single())
        }

    @Test
    fun generateImage_noUrls_returnsFailure() =
        runTest {
            providedMediaClient.result = buildJsonObject {}

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("No fal image URLs returned") == true)
        }

    @Test
    fun generateImage_fewerUrlsThanGenerationCount_returnsFailure() =
        runTest {
            providedMediaClient.result = buildJsonObject { put("image_url", "https://cdn.test/image1.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(generationCount = 2),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("Expected 2 images from fal, but received 1") == true)
        }

    @Test
    fun generateImage_clientFailure_returnsFailure() =
        runTest {
            providedMediaClient.failure = IllegalStateException("Media generation failed (upstream_error): boom")

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = ImageGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("upstream_error") == true)
        }

    @Test
    fun generateImage_nestedSchemaField_shapesReferenceImageAsUrlObject() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()
            val reference = "ref".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "vendor/custom",
                    settings = ImageGenerationSettings(),
                    referenceImage = reference,
                    supportsEdit = true,
                    referenceImageField = ReferenceImageField(name = "image", nestedUrlObject = true),
                )

            assertTrue(result.isSuccess)
            val body = providedMediaClient.calls.single().body
            assertEquals(dataUri, body["image"]?.jsonObject?.get("url")?.jsonPrimitive?.content)
            assertNull(body["image_url"])
        }

    @Test
    fun generateImage_flatSchemaField_shapesReferenceImageUnderDeclaredName() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()
            val reference = "ref".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "vendor/custom",
                    settings = ImageGenerationSettings(),
                    referenceImage = reference,
                    supportsEdit = true,
                    referenceImageField = ReferenceImageField(name = "input_image", nestedUrlObject = false),
                )

            assertTrue(result.isSuccess)
            val body = providedMediaClient.calls.single().body
            assertEquals(dataUri, body["input_image"]?.jsonPrimitive?.content)
        }

    @Test
    fun generateImage_arrayStringSchemaField_shapesReferenceImageAsStringArray() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()
            val reference = "ref".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/nano-banana/edit",
                    settings = ImageGenerationSettings(),
                    referenceImage = reference,
                    supportsEdit = true,
                    referenceImageField =
                        ReferenceImageField(name = "image_urls", nestedUrlObject = false, isArray = true),
                )

            assertTrue(result.isSuccess)
            val body = providedMediaClient.calls.single().body
            assertEquals(listOf(dataUri), body["image_urls"]?.jsonArray?.map { it.jsonPrimitive.content })
            assertNull(body["image_url"])
        }

    @Test
    fun generateImage_arrayNestedObjectSchemaField_shapesReferenceImageAsObjectArray() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()
            val reference = "ref".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "vendor/array-nested",
                    settings = ImageGenerationSettings(),
                    referenceImage = reference,
                    supportsEdit = true,
                    referenceImageField =
                        ReferenceImageField(name = "images", nestedUrlObject = true, isArray = true),
                )

            assertTrue(result.isSuccess)
            val body = providedMediaClient.calls.single().body
            assertEquals(
                dataUri,
                body["images"]
                    ?.jsonArray
                    ?.single()
                    ?.jsonObject
                    ?.get("url")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertNull(body["image_url"])
        }

    @Test
    fun generateImage_withoutSchemaField_defaultsToFlatImageUrlRegardlessOfModelId() =
        runTest {
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()
            val reference = "ref".toByteArray()
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"

            // ENC-950: no schema descriptor -> fal queue flat default for
            // every model id; the id text itself never selects the shape
            // (the former "kontext" substring branch is deleted).
            listOf("fal-ai/flux-pro/kontext", "vendor/plain").forEach { modelId ->
                val result =
                    adapter.generateImage(
                        prompt = "draw",
                        vaultCredentialId = null,
                        modelId = modelId,
                        settings = ImageGenerationSettings(),
                        referenceImage = reference,
                        supportsEdit = true,
                    )
                assertTrue(result.isSuccess)
            }

            providedMediaClient.calls.forEach { call ->
                assertEquals(dataUri, call.body["image_url"]?.jsonPrimitive?.content)
                assertNull(call.body["image"])
            }
        }

    @Test
    fun generateImage_supportsEditFalse_suppressesReferenceImageField() =
        runTest {
            // PR-Agent C (verified code path): putReferenceImage returns
            // early when edit is unsupported, so no reference field of
            // any shape is sent — even with bytes and a descriptor.
            providedMediaClient.result =
                buildJsonObject { put("image_url", "https://cdn.test/image.png") }
            falService.resolveMediaBytesResult = "png".toByteArray()

            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "vendor/custom",
                    settings = ImageGenerationSettings(),
                    referenceImage = "ref".toByteArray(),
                    supportsEdit = false,
                    referenceImageField = ReferenceImageField(name = "image", nestedUrlObject = true),
                )

            assertTrue(result.isSuccess)
            val body = providedMediaClient.calls.single().body
            assertNull(body["image_url"])
            assertNull(body["image"])
        }

    @Test
    fun generateImage_wrongSettingsType_returnsFailure() =
        runTest {
            val result =
                adapter.generateImage(
                    prompt = "draw",
                    vaultCredentialId = null,
                    modelId = "fal-ai/flux",
                    settings = MusicGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
}
