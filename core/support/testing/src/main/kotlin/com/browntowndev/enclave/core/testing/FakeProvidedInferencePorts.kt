package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_MODEL_DISCOVERY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_CONTENTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_FAL_MODEL_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_INFERENCE_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_LIVE_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_USAGE_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_EXTRACT_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_X_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult

/** Fake for the Provided inference token port (ENC-1148). */
class FakeProvidedInferenceTokenPort(
    var token: String? = "test-id-token",
) : ProvidedInferenceTokenPort {
    override suspend fun idToken(): String? = token
}

/** Fake for the Provided endpoints port (ENC-1148, ENC-1155, ENC-1156). */
// ENC-943 (LongParameterList, 12 params): Test fake mirrors the substituted port's signature.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
class FakeProvidedEndpointsPort(
    var inferenceUrl: String? = "https://example.test/inferenceProxy",
    var usageUrl: String? = "https://example.test/providedUsage",
    var webSearchUrl: String? = "https://example.test/providedWebSearch",
    var webExtractUrl: String? = "https://example.test/providedWebExtract",
    var exaSearchUrl: String? = "https://example.test/providedExaSearch",
    var exaContentsUrl: String? = "https://example.test/providedExaContents",
    var xSearchUrl: String? = "https://example.test/providedXSearch",
    var byokEnrollUrl: String? = "https://example.test/byokCredentialEnroll",
    var byokDeleteUrl: String? = "https://example.test/byokCredentialDelete",
    var byokDiscoveryUrl: String? = "https://example.test/byokModelDiscovery",
    var liveCatalogUrl: String? = "https://example.test/providedLiveCatalog",
    var falModelCatalogUrl: String? = "https://example.test/providedFalModelCatalog",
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
            BYOK_CREDENTIAL_ENROLL_FUNCTION -> byokEnrollUrl
            BYOK_CREDENTIAL_DELETE_FUNCTION -> byokDeleteUrl
            BYOK_MODEL_DISCOVERY_FUNCTION -> byokDiscoveryUrl
            PROVIDED_LIVE_CATALOG_FUNCTION -> liveCatalogUrl
            PROVIDED_FAL_MODEL_CATALOG_FUNCTION -> falModelCatalogUrl
            else -> null
        }
}

/** Fake for the Provided monthly-usage port (ENC-1155). */
class FakeProvidedMonthlyUsagePort(
    var result: ProvidedMonthlyUsageResult = ProvidedMonthlyUsageResult.SignedOut,
) : ProvidedMonthlyUsagePort {
    override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult = result
}
