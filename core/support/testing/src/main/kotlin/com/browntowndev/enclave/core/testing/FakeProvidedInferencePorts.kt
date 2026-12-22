package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_LIST_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_CONTENTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_INFERENCE_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_TRANSCRIPTION_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_TTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_USAGE_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_EXTRACT_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_X_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.application.port.inference.ProvidedTranscriptionPort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.inference.ProvidedTranscriptionResult

/** Fake for the Provided inference token port (ENC-1148). */
class FakeProvidedInferenceTokenPort(
    var token: String? = "test-id-token",
) : ProvidedInferenceTokenPort {
    override suspend fun idToken(): String? = token
}

/** Fake for the Provided endpoints port (ENC-1148, ENC-1155, ENC-1156). */
class FakeProvidedEndpointsPort(
    var inferenceUrl: String? = "https://example.test/inferenceProxy",
    var usageUrl: String? = "https://example.test/providedUsage",
    var webSearchUrl: String? = "https://example.test/providedWebSearch",
    var webExtractUrl: String? = "https://example.test/providedWebExtract",
    var exaSearchUrl: String? = "https://example.test/providedExaSearch",
    var exaContentsUrl: String? = "https://example.test/providedExaContents",
    var xSearchUrl: String? = "https://example.test/providedXSearch",
    var transcriptionUrl: String? = "https://example.test/providedTranscription",
    var ttsUrl: String? = "https://example.test/providedTts",
    var byokProxyUrl: String? = "https://example.test/byokProxy",
    var byokEnrollUrl: String? = "https://example.test/byokCredentialEnroll",
    var byokListUrl: String? = "https://example.test/byokCredentialList",
    var byokDeleteUrl: String? = "https://example.test/byokCredentialDelete",
) : ProvidedEndpointsPort {
    override fun url(functionName: String): String? =
        when (functionName) {
            PROVIDED_INFERENCE_PROXY_FUNCTION -> inferenceUrl
            PROVIDED_USAGE_FUNCTION -> usageUrl
            PROVIDED_WEB_SEARCH_FUNCTION -> webSearchUrl
            PROVIDED_WEB_EXTRACT_FUNCTION -> webExtractUrl
            PROVIDED_EXA_SEARCH_FUNCTION -> exaSearchUrl
            PROVIDED_EXA_CONTENTS_FUNCTION -> exaContentsUrl
            PROVIDED_X_SEARCH_FUNCTION -> xSearchUrl
            PROVIDED_TRANSCRIPTION_FUNCTION -> transcriptionUrl
            PROVIDED_TTS_FUNCTION -> ttsUrl
            BYOK_PROXY_FUNCTION -> byokProxyUrl
            BYOK_CREDENTIAL_ENROLL_FUNCTION -> byokEnrollUrl
            BYOK_CREDENTIAL_LIST_FUNCTION -> byokListUrl
            BYOK_CREDENTIAL_DELETE_FUNCTION -> byokDeleteUrl
            else -> null
        }
}

/** Fake for the Provided monthly-usage port (ENC-1155). */
class FakeProvidedMonthlyUsagePort(
    var result: ProvidedMonthlyUsageResult = ProvidedMonthlyUsageResult.SignedOut,
) : ProvidedMonthlyUsagePort {
    override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult = result
}

/** Fake for the Provided transcription port (ENC-1157). */
class FakeProvidedTranscriptionPort(
    var result: ProvidedTranscriptionResult = ProvidedTranscriptionResult.SignedOut,
) : ProvidedTranscriptionPort {
    var lastWavBytes: ByteArray? = null
        private set

    override suspend fun transcribe(wavBytes: ByteArray): ProvidedTranscriptionResult {
        lastWavBytes = wavBytes
        return result
    }
}
