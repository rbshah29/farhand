package dev.mediaremote.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val LIGHT_CHANGE_MS = 900
private const val SAMPLE_PX = 8
private const val SOFT_PX = 96
private const val MIN_SATURATION = 0.2f

internal data class Lights(val key: Color, val fill: Color, val rim: Color) {
    companion object {
        val Default = Lights(key = Color(0xFF7C8294), fill = Color(0xFF3A5CBE), rim = Color(0xFF5A6078))
    }
}

internal class Cover(val image: ImageBitmap, val soft: ImageBitmap, val lights: Lights)

internal fun coverOf(bitmap: Bitmap): Cover {
    val sample = bitmap.scale(SAMPLE_PX, SAMPLE_PX)
    val pixels = IntArray(SAMPLE_PX * SAMPLE_PX).also { sample.getPixels(it, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX) }
    return Cover(bitmap.asImageBitmap(), sample.scale(SOFT_PX, SOFT_PX).asImageBitmap(), lightsFrom(pixels))
}

private fun lightsFrom(pixels: IntArray): Lights {
    val colors = pixels.map { pixel -> FloatArray(3).also { AndroidColor.colorToHSV(pixel, it) } }
    val key = colors.maxBy { it[1] * it[2] }
    if (key[1] < MIN_SATURATION) return Lights.Default
    val fill = colors.maxBy { it[1] * it[2] * hueDistance(it[0], key[0]) }
    return Lights(key.asLight(), fill.asLight(), Lights.Default.rim)
}

private fun hueDistance(a: Float, b: Float): Float = abs(a - b).let { min(it, 360 - it) }

private fun FloatArray.asLight() = Color.hsv(this[0], this[1].coerceIn(0.45f, 0.8f), 0.75f)

@Composable
internal fun Ambient(lights: Lights, soft: ImageBitmap?) {
    val key by animateColorAsState(lights.key, tween(LIGHT_CHANGE_MS), label = "key")
    val fill by animateColorAsState(lights.fill, tween(LIGHT_CHANGE_MS), label = "fill")
    val rim by animateColorAsState(lights.rim, tween(LIGHT_CHANGE_MS), label = "rim")
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(Ink)
            soft?.let {
                drawImage(
                    image = it,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    alpha = 0.28f,
                    filterQuality = FilterQuality.High,
                )
            }
            light(key, Offset(size.width * 0.1f, size.height * 0.08f), size.maxDimension * 0.6f, 0.5f)
            light(fill, Offset(size.width * 1.05f, size.height * 0.5f), size.maxDimension * 0.5f, 0.4f)
            light(rim, Offset(size.width * 0.15f, size.height * 1.02f), size.maxDimension * 0.4f, 0.24f)
        },
    )
}

private fun DrawScope.light(color: Color, center: Offset, radius: Float, strength: Float) = drawRect(
    Brush.radialGradient(
        0f to color.copy(alpha = strength),
        0.5f to color.copy(alpha = strength * 0.35f),
        1f to Color.Transparent,
        center = center,
        radius = radius,
    ),
)
