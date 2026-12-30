package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.support.debuglog.DebugLogSink
import com.browntowndev.enclave.core.support.debuglog.DebugLogTestApi
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * ENC-1043: the live catalog client POSTs to `providedLiveCatalog`
 * with the ID token and maps `{models}` rows onto roster rows.
 * Failures keep the prior catalog on the SAME instance and never
 * throw (ENC-1043 R1).
 */
class LiveProvidedCatalogRepositoryImplTest {
    private val token = "test-" + "id-token"
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null
    private val requestCount = AtomicInteger(0)

    /** Mutable scripted response so one repo instance sees many outcomes. */
    private class Script {
        var status: Int = 200
        var body: String = """{"models":[{"id":"openai/gpt-5"}]}"""
        var failure: Throwable? = null
        var gateEntered: CountDownLatch? = null
        var gateRelease: CountDownLatch? = null
    }

    private fun repoWith(
        script: Script = Script(),
        token: String? = "test-id-token",
        liveCatalogUrl: String? = "https://example.test/providedLiveCatalog",
    ): LiveProvidedCatalogRepositoryImpl {
        val endpoints = FakeProvidedEndpointsPort()
        endpoints.liveCatalogUrl = liveCatalogUrl
        val interceptor =
            Interceptor { chain ->
                requestCount.incrementAndGet()
                val request = chain.request()
                capturedRequest = request
                capturedBody =
                    request.body?.let { requestBody ->
                        val buffer = Buffer()
                        requestBody.writeTo(buffer)
                        buffer.readUtf8()
                    }
                script.gateEntered?.countDown()
                script.gateRelease?.await(10, TimeUnit.SECONDS)
                script.failure?.let { throw it }
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(script.status)
                    .message("response")
                    .body(script.body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return LiveProvidedCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointsPort = endpoints,
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        ).apply {
            // Tests script many refreshes per instance; cooldown has
            // its own dedicated test with a fake clock.
            minRefreshIntervalMillis = 0
        }
    }

    private fun ids(repo: LiveProvidedCatalogRepositoryImpl): List<String> =
        repo.catalog.value.map { it.modelId }

    @Test
    fun `refresh maps live rows with defaults for absent fields`() =
        runTest {
            val script =
                Script().apply {
                    body =
                        """{"models":[
                        {"id":"openai/gpt-5","name":"OpenAI: GPT-5","isMultimodal":true,"contextWindowTokens":400000,"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0},
                        {"id":"acme/special-model"}
                        ]}"""
                }
            val repo = repoWith(script)

            repo.refresh()

            val catalog = repo.catalog.value
            assertEquals(listOf("openai/gpt-5", "acme/special-model"), catalog.map { it.modelId })
            val gpt5 = catalog.first()
            assertEquals("OpenAI: GPT-5", gpt5.displayName)
            assertTrue(gpt5.isMultimodal)
            assertEquals(400000, gpt5.contextLength)
            assertEquals(1.25, gpt5.promptUsdPerMillion)
            assertEquals(10.0, gpt5.completionUsdPerMillion)
            // The endpoint sends no reasoning flag today.
            assertTrue(!gpt5.supportsReasoning)
            val special = catalog.last()
            assertEquals("acme/special-model", special.displayName)
            assertTrue(!special.isMultimodal)
            assertEquals(0, special.contextLength)
            assertEquals(0.0, special.promptUsdPerMillion)
            assertEquals(0.0, special.completionUsdPerMillion)
            assertEquals("https://example.test/providedLiveCatalog", capturedRequest?.url.toString())
            assertEquals("Bearer $token", capturedRequest?.header("Authorization"))
            assertEquals("POST", capturedRequest?.method)
            assertEquals("{}", capturedBody)
        }

    @Test
    fun `refresh parses builtAt endpoints and allProvidersDown from merged payload`() =
        runTest {
            val script =
                Script().apply {
                    body =
                        """{"builtAt":1700000000000,"models":[
                        {"id":"nvidia/nemotron:free","name":"Nemotron Free","requiresDataCollection":true,"endpoints":[
                            {"name":"Nvidia | n","providerName":"Nvidia","tag":"nvidia","quantization":"fp8","status":-2,"contextLength":1000000,"maxCompletionTokens":131072,"pricing":{"promptUsdPerMillion":0,"completionUsdPerMillion":0},"uptimeLast30m":10.5,"uptimeLast1d":88.0}
                        ]},
                        {"id":"openai/gpt-5","name":"GPT-5","endpoints":[
                            {"name":"OpenAI | g","providerName":"OpenAI","tag":"openai","status":0,"pricing":{"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0}},
                            {"name":"Other | g","providerName":"Other","tag":"other","pricing":{"promptUsdPerMillion":2.0,"completionUsdPerMillion":12.0}}
                        ]}
                        ]}"""
                }
            val repo = repoWith(script)

            repo.refresh()

            val loaded = repo.state.value as com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loaded
            assertEquals(1700000000000L, loaded.builtAtMillis)
            assertTrue(loaded.models[0].allProvidersDown)
            assertEquals(-2, loaded.models[0].endpoints.single().status)
            assertEquals(88.0, loaded.models[0].endpoints.single().uptime1d)
            assertEquals(false, loaded.models[1].allProvidersDown)
            assertTrue(loaded.models[0].requiresDataCollection)
            assertEquals(false, loaded.models[1].requiresDataCollection)
            assertNull(loaded.models[1].endpoints[1].status)
            assertTrue(loaded.models[1].endpoints[1].isOperational)
            assertEquals(false, loaded.models[0].endpoints.single().isOperational)
        }

    @Test
    fun `refresh reads requiresDataCollection strict boolean only`() =
        runTest {
            val script =
                Script().apply {
                    body =
                        """{"models":[
                        {"id":"acme/flagged","requiresDataCollection":true},
                        {"id":"acme/unflagged","requiresDataCollection":false},
                        {"id":"acme/absent"},
                        {"id":"acme/string-flag","requiresDataCollection":"true"},
                        {"id":"acme/numeric-flag","requiresDataCollection":1}
                        ]}"""
                }
            val repo = repoWith(script)

            repo.refresh()

            val catalog = repo.catalog.value
            assertEquals(
                listOf(true, false, false, false, false),
                catalog.map { it.requiresDataCollection },
            )
        }

    @Test
    fun `refresh parses deduplicated trendingModelIds strings and ignores invalid entries`() =
        runTest {
            val script =
                Script().apply {
                    body =
                        """{"builtAt":1700000000000,
                        "trendingModelIds":[" openai/gpt-5 ","",42,true,"openai/gpt-5","anthropic/claude-sonnet-4.5"],
                        "models":[{"id":"openai/gpt-5"}]}"""
                }
            val repo = repoWith(script)

            repo.refresh()

            val loaded =
                repo.state.value as com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loaded
            assertEquals(listOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"), loaded.trendingModelIds)
        }

    @Test
    fun `forced fetch failure after Loaded reports failure and keeps prior models`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)

            assertTrue(repo.refresh(forceRefresh = true))
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.failure = IOException("transport boom")
            assertEquals(false, repo.refresh(forceRefresh = true))
            val loaded =
                repo.state.value as com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loaded
            assertEquals(listOf("openai/gpt-5"), loaded.models.map { it.modelId })
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.failure = null
            script.body = """{"models":[{"id":"acme/new-model"}]}"""
            assertTrue(repo.refresh(forceRefresh = true))
            assertEquals(listOf("acme/new-model"), ids(repo))
        }

    @Test
    fun `refresh emits Failed with HTTP_ERROR when initial load returns 502`() =
        runTest {
            val httpRepo = repoWith(Script().apply { status = 502; body = """{"error":{"code":"upstream_error"}}""" })
            httpRepo.refresh()
            assertEquals(
                com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Failed(
                    com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason.HTTP_ERROR,
                    httpStatus = 502,
                ),
                httpRepo.state.value,
            )
        }

    @Test
    fun `refresh emits Failed with MALFORMED_PAYLOAD when initial payload lacks models`() =
        runTest {
            val malformedRepo = repoWith(Script().apply { body = """{"nope":true}""" })
            malformedRepo.refresh()
            assertEquals(
                com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Failed(
                    com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason.MALFORMED_PAYLOAD,
                ),
                malformedRepo.state.value,
            )
        }

    @Test
    fun `refresh emits SignedOut when no ID token is present`() =
        runTest {
            val signedOutRepo = repoWith(token = null)
            signedOutRepo.refresh()
            assertEquals(
                com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.SignedOut,
                signedOutRepo.state.value,
            )
        }

    @Test
    fun `retry from Failed transitions through Loading back to Loaded`() =
        runTest {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val script = Script().apply { status = 500; body = """{"error":{"code":"boom"}}""" }
            val repo = repoWith(script)

            repo.refresh()
            assertTrue(repo.state.value is com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Failed)

            script.status = 200
            script.body = """{"models":[{"id":"openai/gpt-5"}]}"""
            script.gateEntered = entered
            script.gateRelease = release

            val retryJob = async { repo.refresh() }
            withContext(Dispatchers.IO) { assertTrue(entered.await(10, TimeUnit.SECONDS)) }
            assertEquals(
                com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loading,
                repo.state.value,
            )
            release.countDown()
            retryJob.await()
            assertTrue(repo.state.value is com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loaded)
        }

    @Test
    fun `forceRefresh joining an in-flight non-forced fetch triggers a forced follow-up`() =
        runTest {
            val entered1 = CountDownLatch(1)
            val release1 = CountDownLatch(1)
            val script = Script().apply { gateEntered = entered1; gateRelease = release1 }
            val repo = repoWith(script)
            val bodies = mutableListOf<String?>()
            val endpoints = FakeProvidedEndpointsPort().apply { liveCatalogUrl = "https://example.test/providedLiveCatalog" }
            val interceptor =
                Interceptor { chain ->
                    requestCount.incrementAndGet()
                    val request = chain.request()
                    val body =
                        request.body?.let { rb ->
                            val buffer = Buffer()
                            rb.writeTo(buffer)
                            buffer.readUtf8()
                        }
                    synchronized(bodies) { bodies.add(body) }
                    script.gateEntered?.countDown()
                    script.gateRelease?.await(10, TimeUnit.SECONDS)
                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(script.status)
                        .message("response")
                        .body(script.body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            val trackingRepo =
                LiveProvidedCatalogRepositoryImpl(
                    tokenPort = FakeProvidedInferenceTokenPort(token),
                    endpointsPort = endpoints,
                    okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
                ).apply { minRefreshIntervalMillis = 0 }

            val first = async { trackingRepo.refresh(forceRefresh = false) }
            withContext(Dispatchers.IO) { assertTrue(entered1.await(10, TimeUnit.SECONDS)) }
            script.gateEntered = null
            script.gateRelease = null
            val forced = async { trackingRepo.refresh(forceRefresh = true) }
            testScheduler.runCurrent()

            release1.countDown()
            awaitAll(first, forced)

            assertEquals(listOf("{}", """{"refresh":true}"""), bodies)
        }

    @Test
    fun `forceRefresh sends refresh true body and bypasses cooldown`() =
        runTest {
            val repo = repoWith(Script())
            repo.minRefreshIntervalMillis = 60_000L
            repo.refresh()
            repo.refresh(forceRefresh = true)
            assertEquals("""{"refresh":true}""", capturedBody)
            assertEquals(2, requestCount.get())
        }

    @Test
    fun `refresh keeps prior catalog on http errors same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            listOf(401, 403, 500).forEach { status ->
                script.status = status
                script.body = """{"error":{"code":"x","message":"no"}}"""
                repo.refresh()
                assertEquals(listOf("openai/gpt-5"), ids(repo), "status $status")
            }

            // A later success still replaces the catalog (not stuck).
            script.status = 200
            script.body = """{"models":[{"id":"acme/new-model"}]}"""
            repo.refresh()
            assertEquals(listOf("acme/new-model"), ids(repo))
        }

    @Test
    fun `refresh keeps prior catalog on malformed payloads same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            listOf("not json", """{"models":[]}""", """{"unexpected":true}""", """{"models":"nope"}""").forEach { body ->
                script.body = body
                repo.refresh()
                assertEquals(listOf("openai/gpt-5"), ids(repo), body)
            }
        }

    @Test
    fun `mostly malformed payload rejects whole catalog same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            // One bad row among good rows: all-or-nothing keeps prior.
            script.body = """{"models":[{"id":"a/one"},{"name":"no id"},{"id":"a/two"}]}"""
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            // All-good payload replaces.
            script.body = """{"models":[{"id":"a/one"},{"id":"a/two"}]}"""
            repo.refresh()
            assertEquals(listOf("a/one", "a/two"), ids(repo))
        }

    @Test
    fun `transport failure keeps prior catalog and does not throw same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.failure = IOException("connection reset")
            repo.refresh()

            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `non-exception throwable from transport keeps prior catalog and completes`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.failure = AssertionError("transport exploded")
            repo.refresh()

            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `refresh makes no request when token or endpoint blank or missing`() =
        runTest {
            val signedOut = repoWith(token = null)
            signedOut.refresh()
            assertTrue(signedOut.catalog.value.isEmpty())
            assertNull(capturedRequest)

            val blankToken = repoWith(token = "  ")
            blankToken.refresh()
            assertTrue(blankToken.catalog.value.isEmpty())
            assertNull(capturedRequest)

            val noEndpoint = repoWith(liveCatalogUrl = null)
            noEndpoint.refresh()
            assertTrue(noEndpoint.catalog.value.isEmpty())
            assertNull(capturedRequest)

            val blankEndpoint = repoWith(liveCatalogUrl = " ")
            blankEndpoint.refresh()
            assertTrue(blankEndpoint.catalog.value.isEmpty())
            assertNull(capturedRequest)
        }

    @Test
    fun `mapping coercions clamp and default`() =
        runTest {
            val script =
                Script().apply {
                    body =
                        """{"models":[
                        {"id":"a/one","isMultimodal":"yes","contextWindowTokens":-5,"promptUsdPerMillion":-1.5,"completionUsdPerMillion":"x"},
                        {"id":"a/two","contextWindowTokens":3000000000}
                        ]}"""
                }
            val repo = repoWith(script)

            repo.refresh()

            val (one, two) = repo.catalog.value
            assertTrue(!one.isMultimodal)
            assertEquals(0, one.contextLength)
            assertEquals(0.0, one.promptUsdPerMillion)
            assertEquals(0.0, one.completionUsdPerMillion)
            assertEquals(Int.MAX_VALUE, two.contextLength)
        }

    @Test
    fun `non-string id or name rejects whole payload same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.body = """{"models":[{"id":"a/one"},{"id":42}]}"""
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.body = """{"models":[{"id":"a/one"},{"id":"a/two","name":42}]}"""
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `clear empties catalog and resets cooldown same instance`() =
        runTest {
            var now = 1_000L
            val script = Script()
            val repo = repoWith(script)
            repo.minRefreshIntervalMillis = 60_000
            repo.clockMillis = { now }
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            repo.clear()

            assertEquals(emptyList<ProvidedRosterModel>(), repo.catalog.value)
            // Cooldown reset: an immediate refresh fetches again.
            val before = requestCount.get()
            repo.refresh()
            assertEquals(before + 1, requestCount.get())
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `cooldown skips second fetch inside interval and fetches after it`() =
        runTest {
            var now = 10_000L
            val script = Script()
            val repo = repoWith(script)
            repo.minRefreshIntervalMillis = 60_000
            repo.clockMillis = { now }

            repo.refresh()
            assertEquals(1, requestCount.get())

            repo.refresh()
            assertEquals(1, requestCount.get())

            now += 60_001
            script.body = """{"models":[{"id":"acme/fresh"}]}"""
            repo.refresh()
            assertEquals(2, requestCount.get())
            assertEquals(listOf("acme/fresh"), ids(repo))
        }

    @Test
    fun `concurrent refreshes share one in-flight call deterministically`() =
        runTest {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val script = Script().apply { gateEntered = entered; gateRelease = release }
            val repo = repoWith(script)

            val owner = async { repo.refresh() }
            // Owner reaches the interceptor and blocks on the gate.
            withContext(Dispatchers.IO) { assertTrue(entered.await(10, TimeUnit.SECONDS)) }
            val waiter = async { repo.refresh() }
            testScheduler.runCurrent()

            release.countDown()
            awaitAll(owner, waiter)

            assertEquals(1, requestCount.get())
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `owner cancellation makes waiter retry as owner with its own fetch`() =
        runTest {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val script = Script().apply { gateEntered = entered; gateRelease = release }
            val repo = repoWith(script)

            val owner = async { repo.refresh() }
            withContext(Dispatchers.IO) { assertTrue(entered.await(10, TimeUnit.SECONDS)) }
            val waiter = async { repo.refresh() }
            testScheduler.runCurrent()

            owner.cancel()
            release.countDown()

            // The waiter must not be abandoned with the owner: it
            // re-claims the slot and completes its own fetch.
            waiter.await()
            var ownerCancelled = false
            try {
                owner.await()
            } catch (_: CancellationException) {
                ownerCancelled = true
            }
            assertTrue(ownerCancelled)
            assertEquals(2, requestCount.get())
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `duplicate ids and non-object rows reject whole payload same instance`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.body = """{"models":[{"id":"a/one"},{"id":"a/one"}]}"""
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))

            script.body = """{"models":[{"id":"a/one"},"not-an-object"]}"""
            repo.refresh()
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `clear during in-flight fetch discards the stale response and stamp`() =
        runTest {
            var now = 1_000L
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val script = Script().apply { gateEntered = entered; gateRelease = release }
            val repo = repoWith(script)
            repo.minRefreshIntervalMillis = 60_000
            repo.clockMillis = { now }

            val staleFetch = async { repo.refresh() }
            withContext(Dispatchers.IO) { assertTrue(entered.await(10, TimeUnit.SECONDS)) }
            val staleWaiter = async { repo.refresh() }
            testScheduler.runCurrent()

            repo.clear()
            assertTrue(repo.catalog.value.isEmpty())

            release.countDown()
            staleFetch.await()
            // The waiter on the detached fetch is released by the
            // clear, not left suspended and not joined to a new fetch.
            staleWaiter.await()

            // The pre-clear response landed after clear(): it must
            // not repopulate the catalog or stamp the cooldown.
            assertTrue(repo.catalog.value.isEmpty())
            assertEquals(1, requestCount.get())

            // The next refresh claims a fresh fetch (no cooldown
            // stamp from the stale response) and populates again.
            repo.refresh()
            assertEquals(2, requestCount.get())
            assertEquals(listOf("openai/gpt-5"), ids(repo))
        }

    @Test
    fun `post-clear fetch retains catalog and cooldown stamp after clear`() =
        runTest {
            var now = 1_000L
            val entered1 = CountDownLatch(1)
            val release1 = CountDownLatch(1)
            val script = Script().apply { gateEntered = entered1; gateRelease = release1 }
            val repo = repoWith(script)
            repo.minRefreshIntervalMillis = 60_000
            repo.clockMillis = { now }

            // Pre-clear fetch gated in flight; clear() detaches it.
            val staleFetch = async { repo.refresh() }
            withContext(Dispatchers.IO) { assertTrue(entered1.await(10, TimeUnit.SECONDS)) }
            repo.clear()
            assertTrue(repo.catalog.value.isEmpty())

            // Post-clear fetch claims the fresh generation and gates.
            val entered2 = CountDownLatch(1)
            val release2 = CountDownLatch(1)
            script.gateEntered = entered2
            script.gateRelease = release2
            script.body = """{"models":[{"id":"acme/post-clear"}]}"""
            val postClearFetch = async { repo.refresh() }
            withContext(Dispatchers.IO) { assertTrue(entered2.await(10, TimeUnit.SECONDS)) }

            // Both fetches complete: the stale one writes nothing; the
            // post-clear generation-matched write lands after the
            // clear's in-lock catalog write, so the catalog retains
            // the fetched value together with its cooldown stamp.
            release1.countDown()
            release2.countDown()
            staleFetch.await()
            postClearFetch.await()

            assertEquals(listOf("acme/post-clear"), ids(repo))
            val before = requestCount.get()
            repo.refresh()
            assertEquals(before, requestCount.get())
            assertEquals(listOf("acme/post-clear"), ids(repo))
        }

    @OptIn(DebugLogTestApi::class)
    @Test
    fun `logging failure during failure handling still completes refresh`() =
        runTest {
            val script = Script()
            val repo = repoWith(script)
            val throwingSink =
                object : DebugLogSink {
                    override fun d(
                        tag: String,
                        message: String,
                    ) = Unit

                    override fun i(
                        tag: String,
                        message: String,
                    ) = Unit

                    override fun w(
                        tag: String,
                        message: String,
                        throwable: Throwable?,
                    ): Unit = throw IllegalStateException("logging broke")

                    override fun e(
                        tag: String,
                        message: String,
                        throwable: Throwable?,
                    ) = Unit
                }
            val previousSink = DebugLog.setSinkForTesting(throwingSink)
            try {
                repo.refresh()
                assertEquals(listOf("openai/gpt-5"), ids(repo))

                script.failure = IOException("transport down")
                repo.refresh()

                assertEquals(listOf("openai/gpt-5"), ids(repo))
            } finally {
                DebugLog.setSinkForTesting(previousSink)
            }
        }
}
