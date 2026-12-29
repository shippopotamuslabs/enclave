package com.browntowndev.enclave.core.infrastructure.data.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Snapshot shim and settle decisions (ENC-1280); live WebView needs a device. */
class LibraryHtmlSnapshotRendererTest {
    @Test
    fun `shim inserts after doctype and prepends without one`() {
        val withDoctype = withDefaultCacBridge("<!DOCTYPE html><html><body>x</body></html>")
        assertTrue(withDoctype.startsWith("<!DOCTYPE html><script>window.CACBridge="))
        val without = withDefaultCacBridge("<html><body>x</body></html>")
        assertTrue(without.startsWith("<script>window.CACBridge="))
    }

    @Test
    fun `shim skips BOM comments and prologs before the doctype`() {
        val bom = withDefaultCacBridge("\uFEFF<!DOCTYPE html><html></html>")
        assertTrue(bom.startsWith("\uFEFF<!DOCTYPE html><script>"))
        val commented = withDefaultCacBridge("<!-- saved -->\n<!DOCTYPE html><html></html>")
        assertTrue(commented.startsWith("<!-- saved -->\n<!DOCTYPE html><script>"))
        val prolog = withDefaultCacBridge("<?xml version=\"1.0\"?>\n<!DOCTYPE html><html></html>")
        assertTrue(prolog.startsWith("<?xml version=\"1.0\"?>\n<!DOCTYPE html><script>"))
    }

    @Test
    fun `shim keeps in-page state across set and get`() {
        val shimmed = withDefaultCacBridge("<html></html>")
        assertTrue(shimmed.contains("JSON.stringify(s)"))
        assertTrue(shimmed.contains("s=v||{}"))
    }

    @Test
    fun `settle step counts equal signals and resets on change`() {
        assertEquals(Pair("a", 0), nextStablePoll(null, "a", 0))
        assertEquals(Pair("a", 1), nextStablePoll("a", "a", 0))
        assertEquals(Pair("a", 2), nextStablePoll("a", "a", 1))
        assertEquals(Pair("b", 0), nextStablePoll("a", "b", 2))
    }
}
