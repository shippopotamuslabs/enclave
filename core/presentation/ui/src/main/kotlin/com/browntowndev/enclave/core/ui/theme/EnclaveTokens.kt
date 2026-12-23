package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared layout tokens for Enclave surfaces (ENC-1050: re-homed from the
 * deleted neo tokens object with values unchanged).
 *
 * Colors always come from [androidx.compose.material3.MaterialTheme.colorScheme];
 * this object only defines geometry and spacing so settings, sheets, and future
 * screens stay consistent.
 */
object EnclaveTokens {
    /** Corner radius for panels, chips, and icon wells. */
    val cornerRadius: Dp = 4.dp

    val shape = RoundedCornerShape(cornerRadius)

    /** Bottom-docked input bar (rounded top edge only). */
    val inputBarShape =
        RoundedCornerShape(
            topStart = cornerRadius,
            topEnd = cornerRadius,
            bottomStart = 0.dp,
            bottomEnd = 0.dp,
        )

    val borderWidth: Dp = 2.dp

    val trailingActionSize: Dp = 48.dp

    /** Default offset for the hard-shadow modifier (ENC-1050: former light offset). */
    val hardShadowOffset: Dp = 2.dp

    /** Vertical gap between standalone settings rows in a section. */
    val rowSpacing: Dp = 4.dp

    /** Square album cover thumbnail in selection sheets and list rows. */
    val albumThumbnailSize: Dp = 72.dp

    val iconButtonSize: Dp = 44.dp

    val sectionHeaderLetterSpacing: TextUnit = 0.8.sp
}
