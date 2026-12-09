package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes

/**
 * Non-composable dispatch from a resolved [EnclaveThemeSpec] to its Material 3
 * [Shapes] (ENC-39, UI_DESIGN_SPEC §1.4.5). The spec bundle carries the full
 * shape scale as Dp corners, so this resolver holds no family `when` —
 * Tonal corners are the Gospel `ShippopotamusShapeScale` values and Neo
 * corners are uniformly [EnclaveNeoTokens.cornerRadius]. The `full` role
 * keeps the Material default (`CircleShape`); the Tonal pill button default
 * is ENC-137 and is not wired here.
 */
object ShapeResolver {
    fun resolve(spec: EnclaveThemeSpec): Shapes =
        Shapes(
            extraSmall = RoundedCornerShape(spec.shapes.extraSmallCorner),
            small = RoundedCornerShape(spec.shapes.smallCorner),
            medium = RoundedCornerShape(spec.shapes.mediumCorner),
            large = RoundedCornerShape(spec.shapes.largeCorner),
            extraLarge = RoundedCornerShape(spec.shapes.extraLargeCorner),
        )
}
