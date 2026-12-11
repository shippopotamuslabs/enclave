package com.browntowndev.enclave.app

import com.browntowndev.enclave.core.infrastructure.inference.SafeRedirectInterceptor
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.ProtocolException

class SafeRedirectInterceptorTest {
    @Test
    fun `provideOkHttpClient disables automatic redirects and installs SafeRedirectInterceptor`() {
        val client = NetworkModule.provideOkHttpClient()

        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(1, client.interceptors.count { it is SafeRedirectInterceptor })
    }

    @Test
    fun `cross-host redirect strips custom and standard auth headers`() {
        val recordedRequests = mutableListOf<Request>()
        val client =
            clientWithTerminal { request ->
                recordedRequests += request
                when (request.url.host) {
                    "api.example.com" ->
                        redirectResponse(request, code = 302, location = "https://cdn.other.test/asset.mp4")
                    else -> okResponse(request, "downloaded")
                }
            }

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url("https://api.example.com/v1/files/1")
                        .header("Authorization", "Bearer secret")
                        .header("Proxy-Authorization", "Basic proxy")
                        .header("x-goog-api-key", "goog-secret")
                        .header("x-api-key", "anthropic-secret")
                        .header("api-key", "azure-secret")
                        .header("x-auth-token", "token-secret")
                        .header("Cookie", "session=abc")
                        .header("Accept", "video/mp4")
                        .build(),
                ).execute()

        assertEquals(200, response.code)
        assertEquals("downloaded", response.body.string())
        assertEquals(2, recordedRequests.size)

        val upstream = recordedRequests[1]
        assertEquals("https://cdn.other.test/asset.mp4", upstream.url.toString())
        assertNull(upstream.header("Authorization"))
        assertNull(upstream.header("Proxy-Authorization"))
        assertNull(upstream.header("x-goog-api-key"))
        assertNull(upstream.header("x-api-key"))
        assertNull(upstream.header("api-key"))
        assertNull(upstream.header("x-auth-token"))
        assertNull(upstream.header("Cookie"))
        assertEquals("video/mp4", upstream.header("Accept"))
    }

    @Test
    fun `cross-port redirect on same host strips custom auth headers`() {
        val recordedRequests = mutableListOf<Request>()
        val client =
            clientWithTerminal { request ->
                recordedRequests += request
                when (request.url.port) {
                    443 -> redirectResponse(request, code = 302, location = "https://api.example.com:8443/next")
                    else -> okResponse(request, "ok")
                }
            }

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url("https://api.example.com/start")
                        .header("x-goog-api-key", "goog-secret")
                        .header("x-api-key", "anthropic-secret")
                        .build(),
                ).execute()

        assertEquals(200, response.code)
        assertEquals(2, recordedRequests.size)
        assertNull(recordedRequests[1].header("x-goog-api-key"))
        assertNull(recordedRequests[1].header("x-api-key"))
    }

    @Test
    fun `same-origin redirect preserves custom auth headers`() {
        val recordedRequests = mutableListOf<Request>()
        val client =
            clientWithTerminal { request ->
                recordedRequests += request
                when (request.url.encodedPath) {
                    "/old" -> redirectResponse(request, code = 302, location = "/new")
                    else -> okResponse(request, "ok")
                }
            }

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url("https://api.example.com/old")
                        .header("x-goog-api-key", "goog-secret")
                        .header("x-api-key", "anthropic-secret")
                        .build(),
                ).execute()

        assertEquals(200, response.code)
        assertEquals(2, recordedRequests.size)
        assertEquals("https://api.example.com/new", recordedRequests[1].url.toString())
        assertEquals("goog-secret", recordedRequests[1].header("x-goog-api-key"))
        assertEquals("anthropic-secret", recordedRequests[1].header("x-api-key"))
    }

    @Test
    fun `https to http downgrade redirect is refused`() {
        val recordedRequests = mutableListOf<Request>()
        val client =
            clientWithTerminal { request ->
                recordedRequests += request
                redirectResponse(request, code = 302, location = "http://insecure.example.com/steal")
            }

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url("https://api.example.com/download")
                        .header("x-goog-api-key", "goog-secret")
                        .build(),
                ).execute()

        assertEquals(302, response.code)
        assertEquals(1, recordedRequests.size)
    }

    @Test
    fun `307 redirect preserves POST method and body while stripping auth headers cross-origin`() {
        val recordedRequests = mutableListOf<Request>()
        val client =
            clientWithTerminal { request ->
                recordedRequests += request
                when (request.url.host) {
                    "api.example.com" ->
                        redirectResponse(request, code = 307, location = "https://other.example.com/ingest")
                    else -> okResponse(request, "accepted")
                }
            }

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url("https://api.example.com/ingest")
                        .header("x-api-key", "secret-key")
                        .post("""{"ok":true}""".toRequestBody("application/json".toMediaType()))
                        .build(),
                ).execute()

        assertEquals(200, response.code)
        assertEquals(2, recordedRequests.size)
        val redirected = recordedRequests[1]
        assertEquals("POST", redirected.method)
        assertEquals("application/json; charset=utf-8", redirected.body?.contentType().toString())
        assertNull(redirected.header("x-api-key"))
    }

    @Test
    fun `excessive redirect loop throws ProtocolException`() {
        val client =
            clientWithTerminal { request ->
                redirectResponse(request, code = 302, location = "https://api.example.com/loop")
            }

        assertThrows(ProtocolException::class.java) {
            client
                .newCall(
                    Request.Builder().url("https://api.example.com/loop").build(),
                ).execute()
        }
    }

    private fun clientWithTerminal(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SafeRedirectInterceptor())
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun redirectResponse(
        request: Request,
        code: Int,
        location: String,
    ): Response =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Redirect")
            .header("Location", location)
            .body(ByteArray(0).toResponseBody(null))
            .build()

    private fun okResponse(
        request: Request,
        body: String,
    ): Response =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("text/plain".toMediaType()))
            .build()
}
