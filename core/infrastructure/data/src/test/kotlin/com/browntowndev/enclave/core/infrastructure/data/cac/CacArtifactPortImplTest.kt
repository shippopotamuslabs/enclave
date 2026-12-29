package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacArtifactPortImplTest {
    private val server = StubCacServer()
    private val port =
        CacArtifactPortImpl(
            server.okHttpClient,
            CacEndpointResolver(
                FirebaseIdTokenProvider { "test-id-token" },
                CacGatewayUrlProvider { BASE },
                CacDaemonOverrideProvider { null },
            ),
        )

    @Test
    fun listArtifacts_parsesDaemonListAndSendsBearer() =
        runTest {
            server.enqueue(
                StubResponse(
                    200,
                    """{"session_id":"sess-1","artifacts":[{"artifact_id":"art-1","filename":"repor̈t.pdf","mime":"application/pdf","size":42,"sha256":"abc"}]}""",
                ),
            )

            val artifacts = port.listArtifacts("sess-1")

            assertEquals(1, artifacts.size)
            assertEquals("art-1", artifacts.single().artifactId)
            assertEquals(42L, artifacts.single().sizeBytes)
            assertEquals("abc", artifacts.single().sha256)
            val req = server.requests.single()
            assertEquals("GET", req.method)
            assertEquals("$BASE/api/sessions/sess-1/artifacts", req.url)
            assertTrue(req.authorization?.startsWith("Bearer") == true)
        }

    @Test
    fun listArtifacts_404MapsToSessionGone() =
        runTest {
            server.enqueue(StubResponse(404, """{"error":"not found"}"""))

            assertThrows(CacRemoteException.SessionGone::class.java) {
                kotlinx.coroutines.runBlocking { port.listArtifacts("sess-1") }
            }
        }

    @Test
    fun downloadArtifact_returnsRawBytesAndContentType() =
        runTest {
            server.enqueue(StubResponse(200, bodyBytes = byteArrayOf(37, 80, 68, 70), contentType = "application/pdf"))

            val download = port.downloadArtifact("sess-1", "art-1")

            assertTrue(download.bytes.contentEquals(byteArrayOf(37, 80, 68, 70)))
            assertEquals("application/pdf", download.mimeType)
            assertEquals("$BASE/api/sessions/sess-1/artifacts/art-1", server.requests.single().url)
        }

    @Test
    fun ackArtifact_trueOnlyOn201() =
        runTest {
            server.enqueue(StubResponse(201, """{"ok":true}"""))
            assertTrue(port.ackArtifact("sess-1", "art-1"))
            assertEquals("POST", server.requests.single().method)
            assertTrue(server.requests.single().url.endsWith("/artifacts/art-1/ack"))

            server.enqueue(StubResponse(200, """{"ok":true}"""))
            assertFalse(
                try {
                    port.ackArtifact("sess-1", "art-1")
                } catch (_: CacRemoteException) {
                    false
                },
            )
        }

    private companion object {
        const val BASE: String = "https://gateway.example.com"
    }
}
