package com.browntowndev.enclave.core.infrastructure.data

/**
 * Single derivation of a Gen 2 Cloud Functions URL (ENC-1148): the
 * project id comes from the Firebase app config already shipped with
 * the APK (`google-services.json`); it is not a credential. Every
 * Firebase-backed endpoint (`cacGateway`, `otelProxy`, `inferenceGateway`)
 * expresses its URL through here so the host template lives in one place.
 */
fun cloudFunctionsUrl(
    projectId: String,
    functionName: String,
): String = "https://us-central1-$projectId.cloudfunctions.net/$functionName"
