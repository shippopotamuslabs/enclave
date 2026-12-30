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

/** Switches [sourceTab] and clamps the current sort option to a field that tab allows. */
internal fun withSourceTabClampedSort(
    current: EnabledModelsTransientState,
    sourceTab: EnabledModelsSourceTabUi,
): EnabledModelsTransientState =
    current.copy(
        sourceTab = sourceTab,
        sortOption = current.sortOption.clampedTo(sourceTab),
    )

/** Sort direction for the Enabled Models list (ENC-1075). */
@Immutable
enum class EnabledModelsSortDirectionUi {
    ASCENDING,
    DESCENDING,
}

/**
 * One sort choice for the Enabled Models list (ENC-1075): field and
 * direction travel together, modeled on `ProviderSortOption`.
 * [fieldLabel] is the only display text (sort-sheet row and chip).
 */
@Immutable
enum class EnabledModelsSortOptionUi(
    val sort: EnabledModelsSortUi,
    val direction: EnabledModelsSortDirectionUi,
) {
    NAME_ASCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.ASCENDING),
    NAME_DESCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.DESCENDING),
    PRICE_ASCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.ASCENDING),
    PRICE_DESCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.DESCENDING),
    CONTEXT_ASCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.ASCENDING),
    CONTEXT_DESCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.DESCENDING),
    CATEGORY_ASCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.ASCENDING),
    CATEGORY_DESCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.DESCENDING),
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

/** Section rows and counts shared by every Enabled Models source tab (ENC-1331 S7). */
@Immutable
data class EnabledModelsSectionRowsUi(
    val enabledModels: List<EnabledModelUi> = emptyList(),
    val trendingModels: List<EnabledModelUi> = emptyList(),
    /** Browse rows, already filtered and sorted. */
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
)

/** Media section rows plus catalog state and explicit search state (ENC-1331 S7). */
@Immutable
data class MediaSectionUi(
    private val rows: EnabledModelsSectionRowsUi = EnabledModelsSectionRowsUi(),
    /** Fal catalog load state for the Media tab (ENC-1158). */
    val catalogStatus: EnabledModelsCatalogStatusUi = EnabledModelsCatalogStatusUi.LOADING,
    val search: MediaSearchUiState = MediaSearchUiState(),
) {
    val enabledModels: List<EnabledModelUi> get() = rows.enabledModels
    val trendingModels: List<EnabledModelUi> get() = rows.trendingModels
    val models: List<EnabledModelUi> get() = rows.models
    val enabledCount: Int get() = rows.enabledCount
    val totalCount: Int get() = rows.totalCount
}

/** The four media-search callbacks as one holder (ENC-1331 S2). */
@Immutable
data class MediaSearchHandlers(
    val onQueryChange: (String) -> Unit = {},
    val onCategoryChange: (String?) -> Unit = {},
    val onStatusFilterChange: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
)

/** Every Enabled Models callback as one actions holder, built once in the route (ENC-1331). */
@Immutable
data class EnabledModelsActions(
    val onSourceTabChange: (EnabledModelsSourceTabUi) -> Unit = {},
    val onSearchQueryChange: (String) -> Unit = {},
    val onLabToggle: (String) -> Unit = {},
    val onSelectAllLabs: (Boolean) -> Unit = {},
    val onSortSelection: (EnabledModelsSortOptionUi) -> Unit = {},
    val onAvailableOnlyChange: (Boolean) -> Unit = {},
    val onEnabledOnlyChange: (Boolean) -> Unit = {},
    val onToggleEnabledModel: (String, Boolean) -> Unit = { _, _ -> },
    val onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onToggleProvidedMediaModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onRetryProvidedMediaCatalog: () -> Unit = {},
    val mediaSearch: MediaSearchHandlers = MediaSearchHandlers(),
    val onRetryCatalog: () -> Unit = {},
    val onRefreshCatalog: () -> Unit = {},
    val onOpenProvidedModel: (String) -> Unit = {},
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
    val blockedMessage: EnabledModelsBlockedReason? = null,
    val cloud: EnabledModelsSectionRowsUi = EnabledModelsSectionRowsUi(),
    val byok: EnabledModelsSectionRowsUi = EnabledModelsSectionRowsUi(),
    val local: EnabledModelsSectionRowsUi = EnabledModelsSectionRowsUi(),
    val media: MediaSectionUi = MediaSectionUi(),
) {
    /** Headline enabled total: the sum of the four section counts. */
    val enabledCount: Int get() = cloud.enabledCount + byok.enabledCount + local.enabledCount + media.enabledCount

    /** Headline model total: the sum of the four section counts. */
    val totalCount: Int get() = cloud.totalCount + byok.totalCount + local.totalCount + media.totalCount
}
