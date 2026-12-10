package com.browntowndev.enclave.core.ui.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StudioMediaFetcherTest {
    @Test
    fun `extractMediaId reads the id from an encoded Firebase Storage download URL`() {
        val url =
            "https://firebasestorage.googleapis.com/v0/b/enclave.appspot.com/o/" +
                "users%2Fuser-1%2Fmedia%2Fmedia-42?alt=media&token=abc"

        assertEquals("media-42", StudioMediaFetcher.extractMediaId(url))
    }

    @Test
    fun `extractMediaId reads the id from a plain slash separated path`() {
        val url = "https://example.com/users/user-1/media/media-7?alt=media"

        assertEquals("media-7", StudioMediaFetcher.extractMediaId(url))
    }

    @Test
    fun `extractMediaId returns null when the path has no media segment`() {
        assertNull(
            StudioMediaFetcher.extractMediaId(
                "https://firebasestorage.googleapis.com/v0/b/bucket/o/users%2Fuser-1%2Ffiles%2Ff-1?alt=media",
            ),
        )
        assertNull(StudioMediaFetcher.extractMediaId("https://example.com/images/cat.jpg"))
    }
}
