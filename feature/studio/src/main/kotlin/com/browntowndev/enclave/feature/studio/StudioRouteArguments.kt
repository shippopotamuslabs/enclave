package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable

/**
 * The navigation primitives the Studio graph hands its route, grouped
 * into one value (ENC-1047): the Route forwards this to
 * [MultimodalViewModel.onStudioRouteArguments], which owns the
 * edit / animate / idle-clear decision the arguments imply. The Route
 * itself only collects state and forwards events.
 */
@Immutable
data class StudioRouteArguments(
    val editAssetId: String? = null,
    val animateAssetId: String? = null,
    val animatePrompt: String? = null,
    val autoAnimate: Boolean = false,
    val rehydrateIds: List<String>? = null,
    val rehydrateUris: List<String>? = null,
    val rehydrateTypes: List<String>? = null,
    val rehydratePrompts: List<String>? = null,
)
