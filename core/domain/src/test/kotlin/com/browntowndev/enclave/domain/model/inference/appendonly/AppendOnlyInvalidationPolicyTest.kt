package com.browntowndev.enclave.domain.model.inference.appendonly

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppendOnlyInvalidationPolicyTest {
    private val prefix = StablePrefixSnapshot(systemPrompt = "sys", toolsFingerprint = "tools:1", version = 3)

    @Test
    fun shouldReuseStablePrefixOnlyWhenBothHalvesUnchanged() {
        assertFalse(AppendOnlyInvalidationPolicy.shouldReuseStablePrefix(null, "sys", "tools:1"))
        assertTrue(AppendOnlyInvalidationPolicy.shouldReuseStablePrefix(prefix, "sys", "tools:1"))
        assertFalse(AppendOnlyInvalidationPolicy.shouldReuseStablePrefix(prefix, "other", "tools:1"))
        assertFalse(AppendOnlyInvalidationPolicy.shouldReuseStablePrefix(prefix, "sys", "tools:2"))
    }

    @Test
    fun nextStablePrefixVersionIncrementsFromExisting() {
        assertEquals(1, AppendOnlyInvalidationPolicy.nextStablePrefixVersion(null))
        assertEquals(4, AppendOnlyInvalidationPolicy.nextStablePrefixVersion(prefix))
    }

    @Test
    fun shouldClearOnRevisionAdvanceOnlyWhenRevisionIncreases() {
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(null, 5L))
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(5L, null))
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(5L, 5L))
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(5L, 4L))
        assertTrue(AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(5L, 6L))
    }

    @Test
    fun shouldClearOnDigestMismatchSkipsReanchorEmptyAndShorterCases() {
        // Turn-boundary reanchor: committed rehydrate drift is expected, never a mismatch.
        assertFalse(
            AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
                skipOnReanchor = true,
                lastSyncCount = 2,
                normalizedSize = 3,
                syncedDigest = 111u,
                prefixDigest = { 222u },
            ),
        )
        assertFalse(
            AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
                skipOnReanchor = false,
                lastSyncCount = 0,
                normalizedSize = 3,
                syncedDigest = 111u,
                prefixDigest = { 222u },
            ),
        )
        assertFalse(
            AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
                skipOnReanchor = false,
                lastSyncCount = 4,
                normalizedSize = 3,
                syncedDigest = 111u,
                prefixDigest = { 222u },
            ),
        )
    }

    @Test
    fun shouldClearOnDigestMismatchComparesPrefixDigest() {
        assertTrue(
            AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
                skipOnReanchor = false,
                lastSyncCount = 2,
                normalizedSize = 3,
                syncedDigest = 111u,
                prefixDigest = { 222u },
            ),
        )
        assertFalse(
            AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
                skipOnReanchor = false,
                lastSyncCount = 2,
                normalizedSize = 3,
                syncedDigest = 111u,
                prefixDigest = { 111u },
            ),
        )
    }

    @Test
    fun shouldClearOnShorterArrayOnlyWhenShrunk() {
        assertTrue(AppendOnlyInvalidationPolicy.shouldClearOnShorterArray(normalizedSize = 2, lastSyncCount = 3))
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnShorterArray(normalizedSize = 3, lastSyncCount = 3))
        assertFalse(AppendOnlyInvalidationPolicy.shouldClearOnShorterArray(normalizedSize = 4, lastSyncCount = 3))
    }

    @Test
    fun messageLogAppendExtendReplaceTailAndClear() {
        val first = AppendOnlyMessage(role = "user", content = "one")
        val second = AppendOnlyMessage(role = "assistant", content = "two")
        val replacement = AppendOnlyMessage(role = "assistant", content = "two (compacted)")
        val log = AppendOnlyMessageLog()

        log.append(first)
        log.extend(listOf(second))
        assertEquals(listOf(first, second), log.toMessages())

        log.replaceTail(replacement)
        assertEquals(listOf(first, replacement), log.toMessages())

        log.clear()
        assertEquals(0, log.size)
    }

    @Test
    fun messageDigestIsDeterministicAndPrefixSensitive() {
        val messages =
            listOf(
                AppendOnlyMessage(role = "user", content = "one"),
                AppendOnlyMessage(role = "assistant", content = "two"),
            )
        val rewrittenPrefix =
            listOf(
                AppendOnlyMessage(role = "user", content = "one (edited)"),
                AppendOnlyMessage(role = "assistant", content = "two"),
            )

        assertEquals(
            AppendOnlyMessageDigest.compute(messages),
            AppendOnlyMessageDigest.compute(messages),
        )
        assertFalse(
            AppendOnlyMessageDigest.compute(messages) ==
                AppendOnlyMessageDigest.compute(rewrittenPrefix),
        )
    }
}
