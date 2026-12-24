package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.runtime.Immutable

/**
 * Opt-in chat-picker chrome for [AssignmentSelectionBottomSheet] (ENC-639).
 * A null chrome keeps the legacy Settings role-assignment tab order and
 * behaviour: no search, no sort, no badges, no capability chips. The Api
 * tab title reads BYOK in both contexts (the ENC-639 rename).
 * The chat picker passes [AssignmentPickerChrome.Chat] to get the tabbed
 * Enclave Cloud / BYOK / Local order with counts, search, sort, and chips.
 */
@Immutable
data class AssignmentPickerChrome(
    val chatTabOrder: Boolean,
    val showTabBadges: Boolean,
    val showSearch: Boolean,
    val showSort: Boolean,
    val showCapabilityChips: Boolean,
) {
    companion object {
        val Chat: AssignmentPickerChrome =
            AssignmentPickerChrome(
                chatTabOrder = true,
                showTabBadges = true,
                showSearch = true,
                showSort = true,
                showCapabilityChips = true,
            )
    }
}

/** Sort keys offered by the chat picker (ENC-639 item 7). */
enum class AssignmentPickerSort(
    val label: String,
) {
    Name("Name"),
    Price("Price"),
    Context("Context"),
}

internal data class AssignmentTabCounts(
    val localCount: Int,
    val apiCount: Int,
    val providedCount: Int,
    val ttsCount: Int,
    val liveVoiceCount: Int,
    val mediaCount: Int,
)

internal class AssignmentPickerChromeState(
    val chrome: AssignmentPickerChrome?,
    val query: String,
    val sort: AssignmentPickerSort,
    val onQueryChange: (String) -> Unit,
    val onSortChange: (AssignmentPickerSort) -> Unit,
    val tabCounts: AssignmentTabCounts,
) {
    val showCapabilityChips: Boolean
        get() = chrome?.showCapabilityChips == true
}

/** Capability badge labels for a picker row (ENC-639 item 6). */
internal fun capabilityBadges(
    isVision: Boolean,
    isReasoning: Boolean,
): List<String> =
    listOfNotNull(
        "Vision".takeIf { isVision },
        "Reasoning".takeIf { isReasoning },
    )

internal fun ApiModelConfigUi.isReasoningCapable(): Boolean = reasoningEffort != null

internal fun LocalModelConfigUi.isReasoningCapable(): Boolean = thinkingEnabled

internal fun ProvidedModelAssetUi.isReasoningCapable(): Boolean = supportsReasoning
