package com.browntowndev.enclave.core.ui.component.markdown

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LatexMathRendererPaintTest {
    @Test
    fun paintIconLandsVisibleGlyphsInsideCanvas() {
        LatexMathRenderer.ensureInitialized(RuntimeEnvironment.getApplication())
        val prepared = LatexMathRenderer.prepare("x^2 + y^2", Color.BLACK, 48f, display = false)
        assertNotNull(prepared, "prepare returned null")
        val bitmap = Bitmap.createBitmap(prepared!!.widthPx, prepared.heightPx, Bitmap.Config.ARGB_8888)
        LatexMathRenderer.paint(prepared, Canvas(bitmap))
        var visible = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 0) visible++
            }
        }
        assertTrue(visible > 100, "glyphs did not paint visibly (visible=$visible)")
    }

    @Test
    fun unparseableFormulaReturnsNullRepeatedly() {
        LatexMathRenderer.ensureInitialized(RuntimeEnvironment.getApplication())
        assertNull(LatexMathRenderer.prepare("\\unknowncmd123", Color.BLACK, 48f, display = false))
        assertNull(LatexMathRenderer.prepare("\\unknowncmd123", Color.BLACK, 48f, display = false))
    }
}
