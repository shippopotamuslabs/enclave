package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/** ENC-138: the resolver is the only Haze style construction site. */
class GlassStyleResolverTest {
    @Test
    fun resolver_stylesMatchBundleValues_perRole() {
        val spec = TonalSpec.resolve(dark = true)

        assertEquals(expectedStyle(spec.glass.topBar), GlassStyleResolver.resolve(spec.glass.topBar))
        assertEquals(expectedStyle(spec.glass.bottomBar), GlassStyleResolver.resolve(spec.glass.bottomBar))
    }

    @Test
    fun resolver_rolesProduceDistinctStyles() {
        val spec = TonalSpec.resolve(dark = false)

        assertNotEquals(
            GlassStyleResolver.resolve(spec.glass.topBar),
            GlassStyleResolver.resolve(spec.glass.bottomBar),
        )
    }

    private fun expectedStyle(style: EnclaveGlassStyle): HazeBlurStyle =
        HazeBlurStyle {
            blurEnabled(true)
            blurRadius(style.blurRadius)
            noiseFactor(style.noiseFactor)
            backgroundColor(Color.Transparent)
            colorEffects(listOf(HazeColorEffect.tint(style.tint)))
            fallbackColorEffect(HazeColorEffect.tint(style.tint))
        }
}
