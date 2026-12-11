package com.browntowndev.enclave.core.infrastructure.data.download.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DownloadSecurityTest {
    @Test
    fun `requireTrustedDownloadUrl accepts HF CDN signed host over https`() {
        val url =
            DownloadSecurity.requireTrustedDownloadUrl(
                "https://us.aws.cdn.hf.co/xet-bridge-us/abc/gemma-4-E4B-it.litertlm?Expires=1796843902&Signature=test",
            )
        assertEquals("us.aws.cdn.hf.co", url.host)
    }

    @Test
    fun `requireTrustedDownloadUrl rejects http scheme`() {
        assertThrows<SecurityException> {
            DownloadSecurity.requireTrustedDownloadUrl(
                "http://us.aws.cdn.hf.co.evil.com/gemma-4-E4B-it.litertlm?sig=test",
            )
        }
        assertThrows<SecurityException> {
            DownloadSecurity.requireTrustedDownloadUrl(
                "http://huggingface.co/user/repo/resolve/main/model.gguf",
            )
        }
    }

    @Test
    fun `requireTrustedRedirect allows huggingface resolve redirecting to HF CDN`() {
        val original =
            "https://huggingface.co/LiquidAI/LFM2.5-350M-ONNX/resolve/main/onnx/model_q4.onnx".toHttpUrl()
        val final = "https://us.aws.cdn.hf.co/xet-bridge-us/abc/model_q4.onnx?sig=1".toHttpUrl()

        assertDoesNotThrow {
            DownloadSecurity.requireTrustedRedirect(original, final)
        }
    }

    @Test
    fun `requireTrustedRedirect allows HF CDN redirecting to itself`() {
        val original = "https://us.aws.cdn.hf.co/xet/gemma.litertlm?sig=1".toHttpUrl()
        val final = "https://us.aws.cdn.hf.co/xet/gemma.litertlm?sig=2".toHttpUrl()

        assertDoesNotThrow {
            DownloadSecurity.requireTrustedRedirect(original, final)
        }
    }

    @Test
    fun `requireTrustedRedirect rejects HF host redirecting to evil lookalike`() {
        val original = "https://huggingface.co/user/repo/resolve/main/model.gguf".toHttpUrl()
        val final = "https://hf.co.evil.com/model.gguf".toHttpUrl()

        assertThrows<SecurityException> {
            DownloadSecurity.requireTrustedRedirect(original, final)
        }
    }

    @Test
    fun `requireTrustedRedirect rejects HF CDN redirecting to http`() {
        val original = "https://us.aws.cdn.hf.co/xet/gemma.litertlm?sig=1".toHttpUrl()
        val final = "http://us.aws.cdn.hf.co/xet/gemma.litertlm?sig=1".toHttpUrl()

        assertThrows<SecurityException> {
            DownloadSecurity.requireTrustedRedirect(original, final)
        }
    }

    @Test
    fun `requireTrustedRedirect keeps same-origin rule for config host`() {
        val original = "https://config.enclave-app.com/model.gguf".toHttpUrl()

        assertDoesNotThrow {
            DownloadSecurity.requireTrustedRedirect(original, "https://config.enclave-app.com/model.gguf".toHttpUrl())
        }
        assertThrows<SecurityException> {
            DownloadSecurity.requireTrustedRedirect(
                original,
                "https://us.aws.cdn.hf.co/model.gguf?sig=1".toHttpUrl(),
            )
        }
    }
}
