package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable

internal const val ENABLED_MODELS_REFRESH_FAILED_MESSAGE =
    "Could not refresh models. Check your connection and try again."

/** Typed reason for the Enabled Models blocked banner (ENC-1331 S5). */
sealed interface EnabledModelsBlockedReason {
    @Immutable
    data object RefreshFailed : EnabledModelsBlockedReason

    @Immutable
    data class ToggleBlocked(
        val message: String,
    ) : EnabledModelsBlockedReason
}

/** Display text for either [EnabledModelsBlockedReason] case. */
internal val EnabledModelsBlockedReason.displayText: String
    get() =
        when (this) {
            EnabledModelsBlockedReason.RefreshFailed -> ENABLED_MODELS_REFRESH_FAILED_MESSAGE
            is EnabledModelsBlockedReason.ToggleBlocked -> message
        }

/** Sort choices for the Enabled Models list (ENC-644). */
@Immutable
enum class EnabledModelsSortUi(
    /** Direction a field starts in when newly picked from the sort sheet (ENC-1075). */
    val defaultDirection: EnabledModelsSortDirectionUi,
) {
    NAME(EnabledModelsSortDirectionUi.ASCENDING),
    PRICE(EnabledModelsSortDirectionUi.ASCENDING),
    CONTEXT(EnabledModelsSortDirectionUi.DESCENDING),
    CATEGORY(EnabledModelsSortDirectionUi.ASCENDING),
    ;

    /** The option this field selects at its [defaultDirection]. */
    val defaultOption: EnabledModelsSortOptionUi
        get() =
            EnabledModelsSortOptionUi.entries.first { option ->
                option.sort == this && option.direction == defaultDirection
            }
}

/** Sort fields available for each Enabled Models source tab. */
internal fun allowedEnabledModelsSortFields(sourceTab: EnabledModelsSourceTabUi): List<EnabledModelsSortUi> =
    when (sourceTab) {
        EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
        EnabledModelsSourceTabUi.BYOK,
        -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.PRICE, EnabledModelsSortUi.CONTEXT)
        EnabledModelsSourceTabUi.LOCAL -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.CONTEXT)
        EnabledModelsSourceTabUi.MEDIA -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.CATEGORY)
    }

/** Keeps this option for [sourceTab] when its field is allowed there, else falls back to name ascending. */
internal fun EnabledModelsSortOptionUi.clampedTo(sourceTab: EnabledModelsSourceTabUi): EnabledModelsSortOptionUi =
    takeIf { it.sort in allowedEnabledModelsSortFields(sourceTab) } ?: EnabledModelsSortOptionUi.NAME_ASCENDING

/** Sort direction for the Enabled Models list (ENC-1075). */
@Immutable
enum class EnabledModelsSortDirectionUi {
    ASCENDING,
    DESCENDING,
}

/**
 * One sort choice for the Enabled Models list (ENC-1075): field and
 * direction travel together, modeled on `ProviderSortOption`. [label] is
 * the sort-sheet row text; [fieldLabel] is the chip text ("Sort: Name").
 */
@Immutable
enum class EnabledModelsSortOptionUi(
    val sort: EnabledModelsSortUi,
    val direction: EnabledModelsSortDirectionUi,
    val label: String,
) {
    NAME_ASCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.ASCENDING, "Name ascending"),
    NAME_DESCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.DESCENDING, "Name descending"),
    PRICE_ASCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.ASCENDING, "Price ascending"),
    PRICE_DESCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.DESCENDING, "Price descending"),
    CONTEXT_ASCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.ASCENDING, "Context ascending"),
    CONTEXT_DESCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.DESCENDING, "Context descending"),
    CATEGORY_ASCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.ASCENDING, "Category ascending"),
    CATEGORY_DESCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.DESCENDING, "Category descending"),
    ;

    val fieldLabel: String
        get() =
            when (sort) {
                EnabledModelsSortUi.NAME -> "Name"
                EnabledModelsSortUi.PRICE -> "Price"
                EnabledModelsSortUi.CONTEXT -> "Context"
                EnabledModelsSortUi.CATEGORY -> "Category"
            }

    /** Same field, opposite direction (the sort sheet's tap-to-flip, ENC-1075). */
    val flipped: EnabledModelsSortOptionUi
        get() = entries.first { it.sort == sort && it.direction != direction }
}

/** One row in the Enabled Models section. Presentation strings only (ENC-644). */
@Immutable
data class EnabledModelUi(
    val id: String,
    val displayName: String,
    val lab: String,
    val priceLabel: String,
    val contextLabel: String,
    val capabilityLabel: String,
    val isEnabled: Boolean,
    val assignedSlotLabels: List<String> = emptyList(),
    /** True when every catalog endpoint is known down (ENC-1077, Provided rows only). */
    val allProvidersDown: Boolean = false,
    /** True when every live endpoint requires data collection (ENC-1306, Provided rows only). */
    val requiresDataCollection: Boolean = false,
    /** Media category chip text (e.g. "Text to image"); blank for non-media rows. */
    val categoryLabel: String = "",
    /** 1-based rank badge when displayed inside the Trending section. */
    val trendingRank: Int? = null,
)

/** Explicit state of the server-side Fal search section on the Media tab. */
@Immutable
enum class MediaSearchStatusUi {
    IDLE,
    LOADING,
    LOADED,
    BACKOFF,
    FAILED,
}

@Immutable
data class MediaSearchUiState(
    val query: String = "",
    val category: String? = null,
    val statusFilter: String = MEDIA_STATUS_ACTIVE,
    val status: MediaSearchStatusUi = MediaSearchStatusUi.IDLE,
    val results: List<EnabledModelUi> = emptyList(),
    val message: String? = null,
)

/** Explicit catalog load state shown on Enabled Models (ENC-1081). */
@Immutable
enum class EnabledModelsCatalogStatusUi {
    LOADING,
    SIGNED_OUT,
    LOADED,
    FAILED,
}

/** Source filter tab inside Enabled Models (ENC-1157), matching the model picker order. */
@Immutable
enum class EnabledModelsSourceTabUi(
    val label: String,
) {
    ENCLAVE_CLOUD("Cloud"),
    BYOK("BYOK"),
    LOCAL("Local"),
    MEDIA("Media"),
}

/** Cloud (Provided) section rows and counts (ENC-1331 S7). */
@Immutable
data class CloudSectionUi(
    val enabledModels: List<EnabledModelUi> = emptyList(),
    val trendingModels: List<EnabledModelUi> = emptyList(),
    /** Browse rows, already filtered and sorted. */
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
)

/** BYOK section rows and counts (ENC-1331 S7). */
@Immutable
data class ByokSectionUi(
    val enabledModels: List<EnabledModelUi> = emptyList(),
    /** Browse rows, already filtered and sorted. */
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
)

/** Local section rows and counts (ENC-1331 S7). */
@Immutable
data class LocalSectionUi(
    val enabledModels: List<EnabledModelUi> = emptyList(),
    /** Browse rows, already filtered and sorted. */
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
)

/** Media section rows, counts, catalog state, and explicit search state (ENC-1331 S7). */
@Immutable
data class MediaSectionUi(
    val enabledModels: List<EnabledModelUi> = emptyList(),
    val trendingModels: List<EnabledModelUi> = emptyList(),
    /** Catalog browse rows, already filtered and sorted. */
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
    /** Fal catalog load state for the Media tab (ENC-1158). */
    val catalogStatus: EnabledModelsCatalogStatusUi = EnabledModelsCatalogStatusUi.LOADING,
    val search: MediaSearchUiState = MediaSearchUiState(),
)

/** The four media-search callbacks as one holder (ENC-1331 S2). */
@Immutable
data class MediaSearchHandlers(
    val onQueryChange: (String) -> Unit = {},
    val onCategoryChange: (String?) -> Unit = {},
    val onStatusFilterChange: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
)

/** Enabled Models section state (ENC-644, ENC-1081). Section rows are already filtered and sorted. */
@Immutable
data class EnabledModelsUiState(
    val accountPresence: AccountPresenceUi = AccountPresenceUi.NO_ACCOUNT,
    val sourceTab: EnabledModelsSourceTabUi = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
    val catalogStatus: EnabledModelsCatalogStatusUi = EnabledModelsCatalogStatusUi.LOADING,
    val builtAtMillis: Long? = null,
    val searchQuery: String = "",
    val selectedLabs: Set<String> = emptySet(),
    val labs: List<String> = emptyList(),
    /** True hides Provided models with no usable provider (ENC-1075). */
    val availableOnly: Boolean = false,
    /** True shows enabled models only, in every source tab (ENC-1159). */
    val enabledOnly: Boolean = false,
    val sortOption: EnabledModelsSortOptionUi = EnabledModelsSortOptionUi.NAME_ASCENDING,
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
    val blockedMessage: EnabledModelsBlockedReason? = null,
    val cloud: CloudSectionUi = CloudSectionUi(),
    val byok: ByokSectionUi = ByokSectionUi(),
    val local: LocalSectionUi = LocalSectionUi(),
    val media: MediaSectionUi = MediaSectionUi(),
)
