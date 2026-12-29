package com.browntowndev.enclave.core.infrastructure.data.sync

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream

/** Longest preview edge in pixels for image and video previews. */
internal const val PREVIEW_MAX_DIMENSION_PX: Int = 512

/**
 * Square-card preview edge cap in pixels (ENC-1280): the square shows at
 * full message width (~360dp), so PDF pages and HTML snapshots render to
 * the square's pixel size at device density, capped here for memory.
 */
internal const val SQUARE_PREVIEW_MAX_DIMENSION_PX: Int = 1024

/** Minimum square preview edge in pixels at low densities (ENC-1280). */
internal const val SQUARE_PREVIEW_MIN_DIMENSION_PX: Int = 512

/** Square card target width in dp, converted through display density (ENC-1280). */
internal const val SQUARE_PREVIEW_TARGET_DP: Int = 360

/** Page surface colour for PDF renders (ENC-1280): pages read as pages in both themes. */
internal val PDF_PAGE_BACKGROUND_ARGB: Int = Color.WHITE

/**
 * Scale fitting a [width] x [height] page inside a [maxDimensionPx] edge.
 * [allowUpscale] false never enlarges (viewer pages); true grows small
 * pages to the cap (square-card previews).
 */
internal fun fitScale(
    width: Int,
    height: Int,
    maxDimensionPx: Int,
    allowUpscale: Boolean,
): Float {
    val longest = maxOf(width, height, 1).toFloat()
    val scale = maxDimensionPx.toFloat() / longest
    return if (allowUpscale) scale else minOf(scale, 1f)
}

/** Encodes [bitmap] as PNG and recycles it; this function owns the bitmap. */
internal fun bitmapToPng(bitmap: Bitmap): ByteArray? {
    val output = ByteArrayOutputStream()
    return try {
        if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
    } finally {
        bitmap.recycle()
    }
}

/** Square preview edge in pixels for the device density (ENC-1280). */
internal fun squarePreviewEdgePx(density: Float): Int {
    val target = (SQUARE_PREVIEW_TARGET_DP * density).toInt()
    return target.coerceIn(SQUARE_PREVIEW_MIN_DIMENSION_PX, SQUARE_PREVIEW_MAX_DIMENSION_PX)
}
