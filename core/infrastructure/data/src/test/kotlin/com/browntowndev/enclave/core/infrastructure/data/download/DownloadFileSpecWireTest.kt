package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Wire characterization for the [DownloadFileSpecDto] <-> [DownloadFileSpec]
 * mapping (ENC-942). Pins field names, declaration order, and defaults so
 * WorkManager payloads enqueued by older app versions keep decoding. The
 * DTO mirrors the domain fields because wire ownership is
 * contract-mandated to infrastructure (recorded CPD exclusion).
 */
class DownloadFileSpecWireTest {
    private val fullSpec =
        DownloadFileSpec(
            remoteFileName = "model.gguf",
            localFileName = "model-local.gguf",
            sha256 = "abc123",
            sizeInBytes = 1000L,
            huggingFaceModelName = "test/model",
            huggingFacePath = "path/model.gguf",
            huggingFaceRevision = "deadbeef",
            source = "CUSTOM",
            modelFileFormat = "GGUF",
            utilityType = "EMBEDDING",
            mmprojRemoteFileName = "mmproj.gguf",
            mmprojLocalFileName = "mmproj-local.gguf",
            mmprojSha256 = "def456",
            mmprojSizeInBytes = 2000L,
        )

    @Test
    fun `encoding with defaults pins field names and declaration order`() {
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(fullSpec.toDto())
        assertEquals(
            """{"remoteFileName":"model.gguf","localFileName":"model-local.gguf","sha256":"abc123","sizeInBytes":1000,"huggingFaceModelName":"test/model","huggingFacePath":"path/model.gguf","huggingFaceRevision":"deadbeef","source":"CUSTOM","modelFileFormat":"GGUF","utilityType":"EMBEDDING","mmprojRemoteFileName":"mmproj.gguf","mmprojLocalFileName":"mmproj-local.gguf","mmprojSha256":"def456","mmprojSizeInBytes":2000}""",
            encoded,
        )
    }

    @Test
    fun `legacy payload with only required fields decodes with documented defaults`() {
        val legacy = """{"remoteFileName":"m.gguf","localFileName":"m.gguf","sha256":"sha","sizeInBytes":42}"""
        val decoded = Json.decodeFromString<DownloadFileSpecDto>(legacy).toDomain()
        assertEquals("m.gguf", decoded.remoteFileName)
        assertEquals(42L, decoded.sizeInBytes)
        assertEquals("", decoded.huggingFaceModelName)
        assertNull(decoded.huggingFacePath)
        assertNull(decoded.huggingFaceRevision)
        assertEquals("HUGGING_FACE", decoded.source)
        assertEquals("LITERTLM", decoded.modelFileFormat)
        assertNull(decoded.utilityType)
        assertNull(decoded.mmprojRemoteFileName)
        assertNull(decoded.mmprojLocalFileName)
        assertNull(decoded.mmprojSha256)
        assertNull(decoded.mmprojSizeInBytes)
    }

    @Test
    fun `default Json roundtrip through scheduler encoding preserves the spec`() {
        val encoded = Json.encodeToString(fullSpec.toDto())
        val decoded = Json.decodeFromString<DownloadFileSpecDto>(encoded).toDomain()
        assertEquals(fullSpec, decoded)
    }

    @Test
    fun `toDto and toDomain preserve every field`() {
        assertEquals(fullSpec, fullSpec.toDto().toDomain())
        val dto = fullSpec.toDto()
        assertEquals(fullSpec.remoteFileName, dto.remoteFileName)
        assertEquals(fullSpec.mmprojSizeInBytes, dto.mmprojSizeInBytes)
    }
}
