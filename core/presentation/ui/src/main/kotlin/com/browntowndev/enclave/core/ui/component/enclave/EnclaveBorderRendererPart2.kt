package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.ceil
import kotlin.math.min

internal fun strokeWidthPx(widthPx: Float, bounds: Rect): Float =
    min(ceil(widthPx.coerceAtLeast(0f)), ceil(bounds.minDimension / 2)).coerceAtLeast(0f)

internal fun fillArea(strokeWidth: Float, bounds: Rect): Boolean =
    (strokeWidth * 2) > bounds.minDimension

private fun borderTopLeft(strokeWidth: Float, bounds: Rect): Offset {
    val halfStroke = strokeWidth / 2
    return Offset(bounds.left + halfStroke, bounds.top + halfStroke)
}

private fun borderSize(strokeWidth: Float, bounds: Rect): Size =
    Size(bounds.width - strokeWidth, bounds.height - strokeWidth)

internal fun ContentDrawScope.drawRectangleBorder(widthPx: Float, color: Color, bounds: Rect) {
    val stroke = strokeWidthPx(widthPx, bounds)
    val fill = fillArea(stroke, bounds)
    drawRect(
        color = color,
        topLeft = if (fill) bounds.topLeft else borderTopLeft(stroke, bounds),
        size = if (fill) bounds.size else borderSize(stroke, bounds),
        style = if (fill) Fill else Stroke(stroke),
    )
}

internal fun ContentDrawScope.drawSimpleRoundedBorder(
    roundRect: RoundRect,
    widthPx: Float,
    color: Color,
    bounds: Rect,
) {
    val stroke = strokeWidthPx(widthPx, bounds)
    val cornerRadius = roundRect.topLeftCornerRadius
    val halfStroke = stroke / 2
    when {
        fillArea(stroke, bounds) -> {
            drawRoundRect(
                color = color,
                topLeft = bounds.topLeft,
                size = bounds.size,
                cornerRadius = cornerRadius,
            )
        }
        cornerRadius.x < halfStroke -> {
            clipRect(
                bounds.left + stroke,
                bounds.top + stroke,
                bounds.right - stroke,
                bounds.bottom - stroke,
                clipOp = ClipOp.Difference,
            ) {
                drawRoundRect(
                    color = color,
                    topLeft = bounds.topLeft,
                    size = bounds.size,
                    cornerRadius = cornerRadius,
                )
            }
        }
        else -> {
            drawRoundRect(
                color = color,
                topLeft = borderTopLeft(stroke, bounds),
                size = borderSize(stroke, bounds),
                cornerRadius = cornerRadius.shrunk(halfStroke),
                style = Stroke(stroke),
            )
        }
    }
}

internal fun CornerRadius.shrunk(value: Float): CornerRadius =
    CornerRadius(maxOf(0f, x - value), maxOf(0f, y - value))
