package com.browntowndev.enclave.core.ui.component.markdown

import android.content.Context
import android.graphics.Canvas
import android.util.LruCache
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import org.scilab.forge.jlatexmath.JMathTeXException
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXFormula
import org.scilab.forge.jlatexmath.TeXIcon
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.awt.AndroidGraphics2D
import ru.noties.jlatexmath.awt.Color as AwtColor

/** A prepared formula icon plus its pixel metrics. */
internal data class PreparedMath(
    val icon: TeXIcon,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * Prepares TeX formulas with jlatexmath and caches them by source,
 * foreground color, display mode, and rounded pixel size. Callers paint
 * the cached icon into a Compose canvas on each draw. Parse failures
 * are negative-cached and return null so callers show the literal
 * source. [ensureInitialized] runs the one-time JLatexMathAndroid init.
 */
internal object LatexMathRenderer {
    private const val MAX_ENTRIES = 400

    private val initialized = AtomicBoolean(false)

    private val cache =
        object : LruCache<String, PreparedMath>(MAX_ENTRIES) {}

    private val failures =
        object : LruCache<String, Boolean>(MAX_ENTRIES) {}

    fun ensureInitialized(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            JLatexMathAndroid.init(context)
        }
    }

    fun prepare(tex: String, argb: Int, sizePx: Float, display: Boolean): PreparedMath? {
        if (tex.isBlank()) return null
        val roundedSizePx = sizePx.roundToInt()
        if (roundedSizePx <= 0) return null
        val key = "$tex|$argb|$roundedSizePx|$display"
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        if (isFailed(key)) return null
        val prepared = prepareUncached(tex, argb, roundedSizePx.toFloat(), display)
        if (prepared == null) {
            synchronized(failures) {
                failures.put(key, true)
            }
        } else {
            synchronized(cache) {
                cache.put(key, prepared)
            }
        }
        return prepared
    }

    private fun isFailed(key: String): Boolean =
        synchronized(failures) {
            failures.get(key) != null
        }

    fun paint(prepared: PreparedMath, canvas: Canvas) {
        // AndroidGraphics2D's AffineTransform forwards scale/translate to
        // the Canvas (verified in the AAR bytecode), so paintIcon draws
        // in scaled TeX coordinates. The save/restore mirrors
        // JLatexMathDrawable and keeps a throwing paint from leaking
        // the saved transform into later draws on this canvas.
        val saveCount = canvas.save()
        try {
            val graphics = AndroidGraphics2D()
            graphics.setCanvas(canvas)
            prepared.icon.paintIcon(null, graphics, 0, 0)
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun prepareUncached(tex: String, argb: Int, sizePx: Float, display: Boolean): PreparedMath? =
        try {
            val formula = TeXFormula(tex.trim())
            val style = if (display) TeXConstants.STYLE_DISPLAY else TeXConstants.STYLE_TEXT
            val icon = formula.createTeXIcon(style, sizePx)
            icon.setForeground(AwtColor(argb))
            PreparedMath(
                icon = icon,
                widthPx = icon.iconWidth.coerceAtLeast(1),
                heightPx = icon.iconHeight.coerceAtLeast(1),
            )
        } catch (failure: JMathTeXException) {
            DebugLog.w("LatexMathRenderer", "Formula prepare failed; showing literal source", failure)
            null
        }
}
