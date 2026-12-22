package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp

/**
 * Bottom spacer that keeps the active turn at the active-interaction minimum
 * height. Its height is resolved inside its own layout pass from the heights
 * the active-turn items recorded in [heightTracker] during their layout
 * passes, so no Composition-phase state is involved (ENC-1096). The minimum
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
    bottomContentPadding: Dp,
    itemSpacingPx: Float,
) {
    Spacer(
        modifier =
            Modifier.layout { measurable, constraints ->
                val targetMinHeightPx =
                    activeInteractionMinHeight(
                        viewportHeight = heightTracker.viewportHeight,
                        bottomContentPadding = bottomContentPadding,
                    ).toPx()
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
