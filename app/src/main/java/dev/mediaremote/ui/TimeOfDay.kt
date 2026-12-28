package dev.mediaremote.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import java.time.LocalTime

private const val SKY_UPDATE_MS = 30_000L
private const val MINUTES_PER_HOUR = 60f

private val SKIES = listOf(
    0f to Night,
    5f to Night,
    6.75f to Dawn,
    9f to Day,
    16.5f to Day,
    19f to Dusk,
    21.5f to Night,
    24f to Night,
)

@Composable
internal fun rememberSky(): Sky {
    val now = rememberNow(SKY_UPDATE_MS)
    return remember(now) { skyAt(LocalTime.now()) }
}

internal fun skyAt(time: LocalTime): Sky {
    val hour = time.hour + time.minute / MINUTES_PER_HOUR
    val next = SKIES.indexOfFirst { it.first > hour }
    val (from, before) = SKIES[next - 1]
    val (to, after) = SKIES[next]
    return blend(before, after, (hour - from) / (to - from))
}

private fun blend(from: Sky, to: Sky, share: Float) =
    Sky(light = lerp(from.light, to.light, share), hint = lerp(from.hint, to.hint, share))
