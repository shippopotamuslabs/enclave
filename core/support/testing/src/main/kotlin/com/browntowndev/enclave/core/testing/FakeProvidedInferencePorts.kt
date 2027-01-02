package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_UPDATE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_MODEL_DISCOVERY_FUNCTION
import com.browntowndev.enclave.application.port.inference.INFERENCE_GATEWAY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_CONTENTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_FAL_MODEL_CATALOG_FUNCTION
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
// ENC-1436 (LongParameterList): Test fixture mirrors ProvidedEndpointsPort URLs; external test modules construct it with named ctor args.
@Suppress("LongParameterList")
class FakeProvidedEndpointsPort(
    var gatewayUrl: String? = "https://example.test/inferenceGateway",
    var usageUrl: String? = "https://example.test/providedUsage",
    var webSearchUrl: String? = "https://example.test/providedWebSearch",
    var webExtractUrl: String? = "https://example.test/providedWebExtract",
    var exaSearchUrl: String? = "https://example.test/providedExaSearch",
    var exaContentsUrl: String? = "https://example.test/providedExaContents",
    var xSearchUrl: String? = "https://example.test/providedXSearch",
    var byokEnrollUrl: String? = "https://example.test/byokCredentialEnroll",
    var byokUpdateUrl: String? = "https://example.test/byokCredentialUpdate",
    var byokDeleteUrl: String? = "https://example.test/byokCredentialDelete",
    var byokCacRestoreUrl: String? = "https://example.test/byokCacCredentialRestore",
    var byokDiscoveryUrl: String? = "https://example.test/byokModelDiscovery",
    var liveCatalogUrl: String? = "https://example.test/providedLiveCatalog",
    var falModelCatalogUrl: String? = "https://example.test/providedFalModelCatalog",
) : ProvidedEndpointsPort {
    override fun url(functionName: String): String? =
        mapOf(
            INFERENCE_GATEWAY_FUNCTION to gatewayUrl,
            PROVIDED_USAGE_FUNCTION to usageUrl,
            PROVIDED_WEB_SEARCH_FUNCTION to webSearchUrl,
            PROVIDED_WEB_EXTRACT_FUNCTION to webExtractUrl,
            PROVIDED_EXA_SEARCH_FUNCTION to exaSearchUrl,
            PROVIDED_EXA_CONTENTS_FUNCTION to exaContentsUrl,
            PROVIDED_X_SEARCH_FUNCTION to xSearchUrl,
            BYOK_CREDENTIAL_ENROLL_FUNCTION to byokEnrollUrl,
            BYOK_CREDENTIAL_UPDATE_FUNCTION to byokUpdateUrl,
            BYOK_CREDENTIAL_DELETE_FUNCTION to byokDeleteUrl,
            BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION to byokCacRestoreUrl,
            BYOK_MODEL_DISCOVERY_FUNCTION to byokDiscoveryUrl,
            PROVIDED_LIVE_CATALOG_FUNCTION to liveCatalogUrl,
            PROVIDED_FAL_MODEL_CATALOG_FUNCTION to falModelCatalogUrl,
        )[functionName]
}

/** Fake for the Provided monthly-usage port (ENC-1155). */
class FakeProvidedMonthlyUsagePort(
    var result: ProvidedMonthlyUsageResult = ProvidedMonthlyUsageResult.SignedOut,
) : ProvidedMonthlyUsagePort {
    override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult = result
}
