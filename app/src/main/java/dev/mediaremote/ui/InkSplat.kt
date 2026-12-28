package dev.mediaremote.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val TURN = 2 * PI.toFloat()
private const val EDGE_POINTS = 144
private const val DRIPS = 27
private const val DROPLETS = 9
private const val WOBBLE = 0.07f
private const val CALMING = 0.55f

internal class InkSplat(random: Random) {
    private class Drip(val angle: Float, val length: Float, val base: Float, val neck: Float, val tip: Float, val lean: Float)

    private class Droplet(val angle: Float, val away: Float, val size: Float)

    private val waves = listOf(3, 5, 8).map { it to random.nextFloat() * TURN }

    private val drips = List(DRIPS) { index ->
        val long = random.nextFloat().let { it * it }
        val tip = random.between(0.022f, 0.055f)
        Drip(
            angle = (index + random.between(-0.4f, 0.4f)) / DRIPS * TURN,
            length = 0.08f + 0.32f * long,
            base = random.between(0.07f, 0.13f),
            neck = tip * random.between(0.3f, 0.75f),
            tip = tip,
            lean = random.between(-0.05f, 0.05f),
        )
    }

    private val droplets = List(DROPLETS) {
        Droplet(random.nextFloat() * TURN, random.between(0.28f, 0.6f), random.between(0.012f, 0.04f))
    }

    fun edge(angle: Float): Float =
        1f + WOBBLE + waves.sumOf { (count, shift) -> sin(angle * count + shift).toDouble() }.toFloat() * WOBBLE / waves.size

    fun draw(path: Path, center: Offset, reach: Float, progress: Float) {
        path.rewind()
        val body = reach * progress
        if (body <= 0f) return
        val ink = body * (1f - CALMING * progress)
        repeat(EDGE_POINTS) { index ->
            val angle = index * TURN / EDGE_POINTS
            val point = center + at(angle, body * edge(angle), 0f)
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        path.close()
        drips.forEach { path.add(it, center, body * edge(it.angle), ink) }
        droplets.forEach { path.addDrop(center + at(it.angle, body + ink * it.away, 0f), ink * it.size) }
    }

    private fun Path.add(drip: Drip, center: Offset, from: Float, ink: Float) {
        val root = from - ink * 0.06f
        val end = from + ink * drip.length
        val base = ink * drip.base
        val neck = ink * drip.neck
        val lean = ink * drip.lean
        fun point(out: Float, side: Float) = center + at(drip.angle, out, side)
        val start = point(root, -base)
        val bendOut = point(from + ink * 0.02f, -neck)
        val nearTip = point(from + ink * drip.length * 0.5f, -neck)
        val tipLeft = point(end, lean - neck)
        val tipRight = point(end, lean + neck)
        val nearTipBack = point(from + ink * drip.length * 0.5f, neck)
        val bendIn = point(from + ink * 0.02f, neck)
        val finish = point(root, base)
        moveTo(start.x, start.y)
        cubicTo(bendOut.x, bendOut.y, nearTip.x, nearTip.y, tipLeft.x, tipLeft.y)
        lineTo(tipRight.x, tipRight.y)
        cubicTo(nearTipBack.x, nearTipBack.y, bendIn.x, bendIn.y, finish.x, finish.y)
        close()
        addDrop(point(end, lean), ink * drip.tip)
    }

    private fun Path.addDrop(center: Offset, radius: Float) = addOval(Rect(center, radius), Path.Direction.Clockwise)

    private fun at(angle: Float, out: Float, side: Float): Offset {
        val x = cos(angle)
        val y = sin(angle)
        return Offset(x * out - y * side, y * out + x * side)
    }

    private fun Random.between(from: Float, to: Float): Float = from + nextFloat() * (to - from)
}
