package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult

/** Gen 2 function name for Provided inference (the proxy) (ENC-1148). */
const val PROVIDED_INFERENCE_PROXY_FUNCTION = "inferenceProxy"

/** Gen 2 function name for the unified inference gateway (ENC-1504): one POST surface for Provided and BYOK turns. */
const val INFERENCE_GATEWAY_FUNCTION = "inferenceGateway"

/** Gen 2 function name for the live Provided catalog read (ENC-1043). */
const val PROVIDED_LIVE_CATALOG_FUNCTION = "providedLiveCatalog"

/** Gen 2 function name for the Provided monthly-usage read (ENC-1155). */
const val PROVIDED_USAGE_FUNCTION = "providedUsage"

/** Gen 2 function name for Provided Tavily web search (ENC-1156). */
const val PROVIDED_WEB_SEARCH_FUNCTION = "providedWebSearch"

/** Gen 2 function name for Provided Tavily web extract (ENC-1156). */
const val PROVIDED_WEB_EXTRACT_FUNCTION = "providedWebExtract"

/** Gen 2 function name for Provided Exa web search (ENC-1156). */
const val PROVIDED_EXA_SEARCH_FUNCTION = "providedExaSearch"

/** Gen 2 function name for Provided Exa contents/extract (ENC-1156). */
const val PROVIDED_EXA_CONTENTS_FUNCTION = "providedExaContents"

/** Gen 2 function name for Provided X recent search (ENC-1156). */
const val PROVIDED_X_SEARCH_FUNCTION = "providedXSearch"

/** Gen 2 function name for Provided fal image generation (ENC-1164). */
const val PROVIDED_IMAGE_GENERATION_FUNCTION = "providedImageGeneration"

/** Gen 2 function name for Provided fal video generation (ENC-1164). */
const val PROVIDED_VIDEO_GENERATION_FUNCTION = "providedVideoGeneration"

/** Gen 2 function name for the live fal model catalog and OpenAPI descriptor producer (ENC-1027). */
const val PROVIDED_FAL_MODEL_CATALOG_FUNCTION = "providedFalModelCatalog"

/**
 * Supplies the signed-in user's Firebase ID token for Provided (proxy)
 * inference requests (ENC-1148). Returns null when nobody is signed in;
 * callers must not invent a token.
 */
fun interface ProvidedInferenceTokenPort {
    suspend fun idToken(): String?
}

/**
 * Supplies Provided endpoint URLs by Gen 2 function name (ENC-1148,
 * ENC-1155): one port for both the inference proxy and the usage read,
 * derived from the shipped Firebase project id (not a credential) the
 * same way as the CAC gateway URL. Returns null when the URL cannot be
 * derived (dark builds); callers treat null as not configured.
 */
fun interface ProvidedEndpointsPort {
    fun url(functionName: String): String?
}

/**
 * Reads the signed-in user's current-month Provided-pool usage
 * (ENC-1155) from the user-authed `providedUsage` function. Returns a
 * sealed [ProvidedMonthlyUsageResult] rather than throwing: signed-out
 * is an ordinary state for this read, and every failure variant stays
 * distinct from a successful zero-usage read.
 */
fun interface ProvidedMonthlyUsagePort {
    suspend fun monthlyUsage(): ProvidedMonthlyUsageResult
}
