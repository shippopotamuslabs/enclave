package com.browntowndev.enclave.domain.model.config

/**
 * Classifies a model catalog asset or pack as either [ESSENTIAL] (app-owned
 * utilities required for core app functionality) or [OPTIONAL] (user-chosen
 * capability payloads such as local chat or image generation models/packs).
 *
 * BYOK cloud providers are configuration, not downloadable assets, and are
 * never part of this classification.
 */
enum class CatalogAssetRequirement(
    val apiValue: String,
) {
    ESSENTIAL("essential"),
    OPTIONAL("optional"),
    ;

    val isEssential: Boolean
        get() = this == ESSENTIAL

    val isOptional: Boolean
        get() = this == OPTIONAL

    companion object {
        fun fromApiValue(value: String?): CatalogAssetRequirement? =
            entries.firstOrNull { entry -> entry.apiValue == value }

        /**
         * Fallback classification used only when decoding a legacy live/cached
         * catalog that predates the explicit `requirement` field.
         */
        fun defaultForAsset(utilityType: UtilityType?): CatalogAssetRequirement =
            if (utilityType != null && utilityType.isEssentialUtility) {
                ESSENTIAL
            } else {
                OPTIONAL
            }

        /**
         * Fallback classification for model packs when a legacy live/cached
         * catalog predates the explicit `requirement` field.
         */
        fun defaultForPack(): CatalogAssetRequirement = OPTIONAL
    }
}
