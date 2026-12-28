package dev.mediaremote

import dev.mediaremote.ui.InkSplat
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class InkSplatTest {
    @Test fun theFinishedSplatCoversTheWholeScreen() {
        repeat(50) { seed ->
            val splat = InkSplat(Random(seed))
            repeat(360) { degree -> assertTrue(splat.edge(Math.toRadians(degree.toDouble()).toFloat()) >= 0.999f) }
        }
    }
}
