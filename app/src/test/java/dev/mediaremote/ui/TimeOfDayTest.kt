package dev.mediaremote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import java.time.LocalTime
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeOfDayTest {
    private val everyMinute = (0 until 24 * 60).map { LocalTime.of(it / 60, it % 60) }

    @Test fun eachPartOfTheDayHasItsOwnColours() {
        mapOf(2 to Night, 12 to Day, 19 to Dusk, 23 to Night).forEach { (hour, sky) ->
            assertEquals(sky, skyAt(LocalTime.of(hour, 0)))
        }
        assertEquals(Dawn, skyAt(LocalTime.of(6, 45)))
    }

    @Test fun coloursNeverJump() {
        (everyMinute + everyMinute.first()).map(::skyAt).zipWithNext().forEach { (a, b) ->
            colours(a).zip(colours(b)).forEach { (from, to) ->
                assertTrue(listOf(from.red - to.red, from.green - to.green, from.blue - to.blue).all { abs(it) < 0.02f })
            }
        }
    }

    @Test fun textStaysReadableAllDay() {
        everyMinute.map(::skyAt).flatMap(::colours).forEach { colour ->
            val lit = Accent.copy(alpha = LIT_ALPHA)
            val glass = Color.White.copy(alpha = Glass.PANEL.fill * 1.8f)
            val open = colour.copy(alpha = LIGHT_ALPHA).compositeOver(Ink)
            val card = glass.compositeOver(lit.compositeOver(colour.copy(alpha = LIGHT_ALPHA * 0.7f).compositeOver(Ink)))
            listOf(open, card).forEach { assertTrue(1.05f / (it.luminance() + 0.05f) >= 4.5f) }
        }
    }

    private fun colours(sky: Sky) = listOf(sky.light, sky.hint)
}
