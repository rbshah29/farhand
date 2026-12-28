package dev.mediaremote.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal const val LIGHT_ALPHA = 0.5f
private const val HINT_ALPHA = 0.22f
internal const val LIT_ALPHA = 0.18f
private const val FLARE = 2.2f
private const val FLARE_MS = 350
private const val SETTLE_MS = 900
private const val FALLOFF = 4.5f
private const val STOPS = 14
private const val GRAIN_PX = 128
private const val GRAIN_ALPHA = 7
private const val SILK_SCALE = 6

internal enum class Look(val label: String) {
    SOFT("Soft light"),
    HORIZON("Horizon"),
    SILK("Silk"),
    PLAIN("Plain dark"),
}

@Composable
internal fun SoftLight(sky: Sky, look: Look) {
    val grain = remember { ShaderBrush(ImageShader(grainTile(), TileMode.Repeated, TileMode.Repeated)) }
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val most = size.maxDimension
            val lights = when (look) {
                Look.SOFT -> listOf(
                    light(sky.light, LIGHT_ALPHA, Offset(size.width * 0.85f, -most * 0.05f), most * 0.85f),
                    light(sky.hint, HINT_ALPHA, Offset(-size.width * 0.05f, most * 0.05f), most * 0.45f),
                )
                Look.HORIZON -> listOf(
                    light(sky.light, LIGHT_ALPHA, Offset(size.width * 0.5f, size.height * 1.12f), most * 0.75f),
                    light(sky.hint, HINT_ALPHA, Offset(size.width, size.height), most * 0.4f),
                )
                else -> emptyList()
            }
            val silk = if (look == Look.SILK) silk(size, sky) else null
            onDrawBehind {
                drawRect(Ink)
                silk?.let {
                    drawImage(
                        it,
                        dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1),
                        filterQuality = FilterQuality.Medium,
                    )
                }
                lights.forEach { drawRect(it) }
                if (look != Look.PLAIN) drawRect(grain)
            }
        },
    )
}

@Composable
internal fun Modifier.lit(on: Boolean): Modifier {
    val glow = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) {
        val rest = if (on) 1f else 0f
        if (glow.value == rest) return@LaunchedEffect
        if (on) glow.animateTo(FLARE, tween(FLARE_MS))
        glow.animateTo(rest, tween(SETTLE_MS))
    }
    return clip(MaterialTheme.shapes.large).drawBehind {
        val colors = listOf(Accent.copy(alpha = LIT_ALPHA * glow.value), Color.Transparent)
        val center = Offset(40.dp.toPx(), 40.dp.toPx())
        drawRect(Brush.radialGradient(colors, center, size.width * 0.75f))
    }
}

private fun light(color: Color, strength: Float, center: Offset, radius: Float): Brush {
    val stops = Array(STOPS + 1) { step ->
        val away = step / STOPS.toFloat()
        val fade = (exp(-FALLOFF * away * away) - exp(-FALLOFF)) / (1 - exp(-FALLOFF))
        away to color.copy(alpha = strength * fade)
    }
    return Brush.radialGradient(*stops, center = center, radius = radius)
}

internal fun fold(x: Float, y: Float): Float {
    val along = 1.5 * x + 1.1 * y + 0.22 * sin(3.4 * y - 2.2 * x + 0.8) + 0.07 * sin(6.5 * x + 3.1 * y)
    val place = (along * 2.1).mod(1.0)
    val rise = (place / 0.78).coerceAtMost(1.0)
    val drop = ((1 - place) / 0.22).coerceAtMost(1.0)
    return (rise * rise * drop * drop * (3 - 2 * drop)).toFloat()
}

private fun silk(size: Size, sky: Sky): ImageBitmap {
    val width = (size.width / SILK_SCALE).toInt().coerceAtLeast(1)
    val height = (size.height / SILK_SCALE).toInt().coerceAtLeast(1)
    val most = maxOf(width, height).toFloat()
    val pixels = IntArray(width * height) { index ->
        val x = index % width / most
        val y = index / width / most
        val fade = 1f - 0.5f * y * most / height
        lerp(Ink, sky.light, LIGHT_ALPHA * fade * (0.12f + 0.88f * fold(x, y))).toArgb()
    }
    return createBitmap(width, height).apply { setPixels(pixels, 0, width, 0, 0, width, height) }.asImageBitmap()
}

private fun grainTile(): ImageBitmap {
    val random = Random(GRAIN_PX)
    val pixels = IntArray(GRAIN_PX * GRAIN_PX) {
        val shade = if (random.nextBoolean()) Color.White else Color.Black
        shade.copy(alpha = random.nextInt(GRAIN_ALPHA + 1) / 255f).toArgb()
    }
    return Bitmap.createBitmap(pixels, GRAIN_PX, GRAIN_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
}
