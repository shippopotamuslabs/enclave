package com.browntowndev.enclave.domain.util.telemetry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelemetryPiiScrubberTest {
    @Test
    fun `scrub redacts email addresses`() {
        val result = TelemetryPiiScrubber.scrub("Contact user@example.com for help")
        assertEquals("Contact ${TelemetryPiiScrubber.REDACTED_EMAIL} for help", result)
    }

    @Test
    fun `scrub redacts spaced credit card numbers`() {
        val result = TelemetryPiiScrubber.scrub("Payment failed for card 4111 1111 1111 1111")
        assertEquals("Payment failed for card ${TelemetryPiiScrubber.REDACTED_CARD}", result)
    }

    @Test
    fun `scrub redacts dashed credit card numbers`() {
        val result = TelemetryPiiScrubber.scrub("Invalid card 3782-822463-10005")
        assertEquals("Invalid card ${TelemetryPiiScrubber.REDACTED_CARD}", result)
    }

    @Test
    fun `scrub redacts unix paths`() {
        val result = TelemetryPiiScrubber.scrub("Missing file /home/user/secret.txt")
        assertEquals("Missing file ${TelemetryPiiScrubber.REDACTED_PATH}", result)
    }

    @Test
    fun `scrub leaves null and blank unchanged`() {
        assertNull(TelemetryPiiScrubber.scrub(null))
        assertEquals("", TelemetryPiiScrubber.scrub(""))
    }

    @Test
    fun `scrub applies all redactions in one pass`() {
        val input = "user@example.com paid with 4111-1111-1111-1111 at /home/user/wallet.txt"
        val result = TelemetryPiiScrubber.scrub(input).orEmpty()
        assertFalse(result.contains("user@example.com"))
        assertFalse(result.contains("4111-1111-1111-1111"))
        assertFalse(result.contains("/home/user/wallet.txt"))
    }

    @Test
    fun `scrub redacts auth headers and provider API tokens`() {
        val input =
            listOf(
                "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
                "Authorization: Key fal-secret-1234567890",
                "x-goog-api-key: AIzaSyDummyGoogleApiKey1234567890",
                "x-api-key=sk-ant-api03-secretTokenValue123456",
                "Bearer openAiToken1234567890",
                "Key falTokenValue1234567890",
                "key=sk-proj-abc123def456ghi789",
                "token=glc_eyJvIjoiMTIzNDU2In0=",
                "tavily=tvly-abcdef1234567890",
            ).joinToString(" | ")

        val scrubbed = TelemetryPiiScrubber.scrub(input).orEmpty()

        assertTrue(scrubbed.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(scrubbed.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
        assertFalse(scrubbed.contains("fal-secret-1234567890"))
        assertFalse(scrubbed.contains("AIzaSyDummyGoogleApiKey1234567890"))
        assertFalse(scrubbed.contains("sk-ant-api03-secretTokenValue123456"))
        assertFalse(scrubbed.contains("openAiToken1234567890"))
        assertFalse(scrubbed.contains("falTokenValue1234567890"))
        assertFalse(scrubbed.contains("sk-proj-abc123def456ghi789"))
        assertFalse(scrubbed.contains("glc_eyJvIjoiMTIzNDU2In0="))
        assertFalse(scrubbed.contains("tvly-abcdef1234567890"))
    }

    @Test
    fun `scrub removes bare JWTs and scheme-less authorization values`() {
        val jwt = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepart123456"
        val scrubbedBare = TelemetryPiiScrubber.scrub("token $jwt end").orEmpty()
        assertFalse(scrubbedBare.contains(jwt))
        assertTrue(scrubbedBare.contains(TelemetryPiiScrubber.REDACTED_SECRET))

        val scrubbedHeader = TelemetryPiiScrubber.scrub("Authorization: $jwt").orEmpty()
        assertFalse(scrubbedHeader.contains(jwt))
    }

    @Test
    fun `sanitizeThrowable scrubs secrets across causes, bounds length, and preserves stack trace`() {
        val rootCause = IllegalStateException("Auth failed for user@example.com with Key fal-secret-1234567890")
        val oversizedBody = "HTTP 500 x-api-key=sk-ant-secretValue123456789 " + "x".repeat(1_000)
        val outer = RuntimeException(oversizedBody, rootCause)

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(outer)

        assertNotSame(outer, sanitized)
        val sanitizedMsg = sanitized.message.orEmpty()
        assertTrue(sanitizedMsg.contains("RuntimeException"))
        assertTrue(sanitizedMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(sanitizedMsg.contains("sk-ant-secretValue123456789"))
        assertTrue(sanitizedMsg.endsWith("..."))
        assertTrue(sanitizedMsg.length < 600)

        val sanitizedCauseMsg = sanitized.cause?.message.orEmpty()
        assertTrue(sanitizedCauseMsg.contains("IllegalStateException"))
        assertTrue(sanitizedCauseMsg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertTrue(sanitizedCauseMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(sanitizedCauseMsg.contains("user@example.com"))
        assertFalse(sanitizedCauseMsg.contains("fal-secret-1234567890"))
        assertEquals(outer.stackTrace.toList(), sanitized.stackTrace.toList())
    }

    @Test
    fun `sanitizeThrowable scrubs canaries across primary, cause chain, and nested suppressed exceptions`() {
        val suppressedCause =
            IllegalArgumentException(
                "bad path /home/alice/key.pem card 4111-1111-1111-1111",
            )
        val suppressed =
            IllegalStateException(
                "suppressed user@example.com Bearer secretSuppressedToken999",
                suppressedCause,
            )
        val rootCause =
            RuntimeException(
                "cause x-api-key=sk-ant-causeSecret123456 at /var/log/app.log",
            )
        val outer =
            IllegalStateException(
                "outer alice@example.com Key fal-outerSecret123456 card 3782-822463-10005 /Users/alice/chat.db",
                rootCause,
            ).apply {
                addSuppressed(suppressed)
            }

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(outer)

        val allCanaries =
            listOf(
                "user@example.com",
                "alice@example.com",
                "secretSuppressedToken999",
                "sk-ant-causeSecret123456",
                "fal-outerSecret123456",
                "4111-1111-1111-1111",
                "3782-822463-10005",
                "/home/alice/key.pem",
                "/var/log/app.log",
                "/Users/alice/chat.db",
            )

        fun collectAll(root: Throwable): List<Throwable> {
            val result = mutableListOf<Throwable>()
            val queue = ArrayDeque<Throwable>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                result.add(current)
                current.cause?.let(queue::add)
                current.suppressed.forEach(queue::add)
            }
            return result
        }

        val allNodes = collectAll(sanitized)
        assertEquals(4, allNodes.size)
        for (node in allNodes) {
            val msg = node.message.orEmpty()
            for (canary in allCanaries) {
                assertFalse(msg.contains(canary), "Canary '$canary' leaked in: $msg")
            }
        }

        assertTrue(sanitized.message.orEmpty().startsWith("java.lang.IllegalStateException:"))
        assertEquals(outer.stackTrace.toList(), sanitized.stackTrace.toList())

        val sanitizedCause = sanitized.cause!!
        assertTrue(sanitizedCause.message.orEmpty().startsWith("java.lang.RuntimeException:"))
        assertEquals(rootCause.stackTrace.toList(), sanitizedCause.stackTrace.toList())

        val sanitizedSuppressed = sanitized.suppressed.single()
        assertTrue(sanitizedSuppressed.message.orEmpty().startsWith("java.lang.IllegalStateException:"))
        assertTrue(sanitizedSuppressed.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertTrue(sanitizedSuppressed.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertEquals(suppressed.stackTrace.toList(), sanitizedSuppressed.stackTrace.toList())

        val sanitizedSuppressedCause = sanitizedSuppressed.cause!!
        assertTrue(sanitizedSuppressedCause.message.orEmpty().startsWith("java.lang.IllegalArgumentException:"))
        assertTrue(sanitizedSuppressedCause.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_PATH))
        assertTrue(sanitizedSuppressedCause.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_CARD))
        assertEquals(suppressedCause.stackTrace.toList(), sanitizedSuppressedCause.stackTrace.toList())
    }

    @Test
    fun `sanitizeThrowable handles cyclic suppressed and cause chains without overflowing`() {
        val a = RuntimeException("root user@example.com")
        val b = IllegalStateException("child Bearer secretCycleToken999", a)
        a.addSuppressed(b)

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(a)

        assertTrue(sanitized.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertFalse(sanitized.message.orEmpty().contains("user@example.com"))
        val sanitizedChild = sanitized.suppressed.single()
        assertTrue(sanitizedChild.message.orEmpty().contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(sanitizedChild.message.orEmpty().contains("secretCycleToken999"))
        assertNull(sanitizedChild.cause)
        assertEquals(0, sanitizedChild.suppressed.size)
    }

    @Test
    fun `sanitizeThrowable respects max depth on deep suppressed chains`() {
        val chain =
            (0..12).map { index ->
                RuntimeException("level-$index user$index@example.com")
            }
        for (i in 0 until chain.lastIndex) {
            chain[i].addSuppressed(chain[i + 1])
        }

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(chain.first())

        var depth = 0
        var current: Throwable? = sanitized
        while (current != null) {
            val msg = current.message.orEmpty()
            assertFalse(msg.contains("@example.com"), "Unredacted email at depth $depth: $msg")
            assertTrue(msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            current = current.suppressed.singleOrNull()
            if (current != null) depth++
        }
        assertEquals(TelemetryPiiScrubber.MAX_EXCEPTION_DEPTH, depth)
    }

    @Test
    fun `sanitizeThrowable caps suppressed fan-out per throwable`() {
        val outer = RuntimeException("outer user@example.com")
        repeat(TelemetryPiiScrubber.MAX_SUPPRESSED_PER_THROWABLE + 15) { index ->
            outer.addSuppressed(IllegalStateException("suppressed-$index user$index@example.com"))
        }

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(outer)

        assertEquals(TelemetryPiiScrubber.MAX_SUPPRESSED_PER_THROWABLE, sanitized.suppressed.size)
        for (suppressed in sanitized.suppressed) {
            val msg = suppressed.message.orEmpty()
            assertTrue(msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(msg.contains("@example.com"), "Unredacted email leaked: $msg")
        }
    }

    @Test
    fun `sanitizeThrowable caps total throwable nodes across wide trees`() {
        val outer = RuntimeException("outer user@example.com")
        repeat(6) { parentIdx ->
            val parent = IllegalStateException("parent-$parentIdx parent$parentIdx@example.com")
            repeat(8) { childIdx ->
                parent.addSuppressed(IllegalArgumentException("child-$parentIdx-$childIdx c$childIdx@example.com"))
            }
            outer.addSuppressed(parent)
        }

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(outer)

        val allNodes = mutableListOf<Throwable>()
        val queue = ArrayDeque<Throwable>()
        queue.add(sanitized)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            allNodes.add(current)
            current.cause?.let(queue::add)
            current.suppressed.forEach(queue::add)
        }

        assertEquals(TelemetryPiiScrubber.MAX_TOTAL_THROWABLE_NODES, allNodes.size)
        for (node in allNodes) {
            val msg = node.message.orEmpty()
            assertTrue(msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(msg.contains("@example.com"), "Unredacted email leaked: $msg")
        }
    }
}
