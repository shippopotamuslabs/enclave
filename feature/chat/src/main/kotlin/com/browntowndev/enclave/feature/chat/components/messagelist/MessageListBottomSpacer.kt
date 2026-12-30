package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp

/**
 * Bottom spacer that keeps the active turn at the active-interaction minimum
 * height. Its height is resolved inside its own layout pass from the committed
 * heights in [heightTracker]; the snapshot-backed read subscribes this layout
 * node, so streaming growth remeasures the spacer (and collapses it at the
 * target) in the same pass cycle, still with no Composition-phase state
 * involved (ENC-1096, ENC-1324). The minimum
 * height itself is derived in the same layout pass from the viewport height
 * the tracker recorded (ENC-1100). The element height includes the item
 * spacing that the lazy arrangement previously added in front of the
 * standalone spacer item; it collapses to zero when the active turn already
 * meets the minimum height.
 */
@Composable
internal fun MessageListBottomSpacer(
    heightTracker: MessageListHeightTracker,
    activeTurnMessageHeightKeys: List<String>,
    verticalContentPadding: Dp,
    itemSpacing: Dp,
) {
    Spacer(
        modifier =
            Modifier.layout { measurable, constraints ->
                val itemSpacingPx = itemSpacing.toPx()
                val targetMinHeightPx =
                    heightTracker.activeInteractionMinHeight(verticalContentPadding).toPx()
                val elementHeightPx =
                    messageListBottomSpacerElementHeightPx(
                        targetMinHeightPx = targetMinHeightPx,
                        activeTurnContentHeightPx =
                            heightTracker.activeTurnContentHeightPx(
                                heightKeys = activeTurnMessageHeightKeys,
                                itemSpacingPx = itemSpacingPx,
                            ),
                        itemSpacingPx = itemSpacingPx,
                    )
                val placeable =
                    measurable.measure(
                        constraints.copy(
                            minHeight = elementHeightPx,
                            maxHeight = elementHeightPx,
                        ),
                    )
                layout(placeable.width, elementHeightPx) {
                    placeable.placeRelative(0, 0)
                }
            },
    )
}
