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

        assertEquals(expectedStyle(spec.glass.topBar), GlassStyleResolver.topBar(spec))
        assertEquals(expectedStyle(spec.glass.bottomBar), GlassStyleResolver.bottomBar(spec))
        assertEquals(expectedStyle(spec.glass.sheet), GlassStyleResolver.sheet(spec))
        assertEquals(
            expectedStyle(spec.glass.topBar),
            GlassStyleResolver.resolve(spec.glass.topBar),
        )
    }

    @Test
    fun resolver_rolesProduceDistinctStyles() {
        val spec = TonalSpec.resolve(dark = false)

        assertNotEquals(GlassStyleResolver.topBar(spec), GlassStyleResolver.bottomBar(spec))
        assertNotEquals(GlassStyleResolver.bottomBar(spec), GlassStyleResolver.sheet(spec))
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
