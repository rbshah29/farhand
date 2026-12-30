package dev.mediaremote.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val FILL_MS = 700
private const val MAX_SEGMENTS = 12

internal val Tag = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.6.sp,
)

internal class Blob(val color: Color, val x: Float, val y: Float, val reach: Float)

internal enum class Glow(val base: Color, val blobs: List<Blob>) {
    EMBER(
        Color(0xFFC9341C),
        listOf(
            Blob(Color(0xFFE0293F), 0f, 0.15f, 0.7f),
            Blob(Color(0xFFEE7A2E), 0.1f, 1.05f, 0.75f),
            Blob(Color(0xFF7E1518), 0.55f, 0.3f, 0.5f),
            Blob(Color(0xFF1C0406), 1f, 0f, 0.65f),
        ),
    ),
    DEEP(
        Color(0xFF2448C8),
        listOf(
            Blob(Color(0xFF6B45D9), 0f, 0.1f, 0.75f),
            Blob(Color(0xFF3C8BEA), 0.15f, 1.05f, 0.75f),
            Blob(Color(0xFF1B2F9A), 0.6f, 0.45f, 0.5f),
            Blob(Color(0xFF070B24), 1f, 1f, 0.6f),
        ),
    ),
}

private fun Modifier.glow(glow: Glow): Modifier = drawWithCache {
    val brushes = glow.blobs.map { blob ->
        Brush.radialGradient(
            0f to blob.color,
            0.45f to blob.color.copy(alpha = 0.7f),
            1f to blob.color.copy(alpha = 0f),
            center = Offset(size.width * blob.x, size.height * blob.y),
            radius = size.maxDimension * blob.reach,
        )
    }
    val shade = Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.28f))
    onDrawBehind {
        drawRect(glow.base)
        brushes.forEach { drawRect(it) }
        drawRect(shade)
    }
}

@Composable
internal fun GlowCard(
    glow: Glow,
    title: String,
    tag: String?,
    value: String,
    unit: String,
    note: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    meter: @Composable () -> Unit,
) = Column(
    modifier.clip(MaterialTheme.shapes.large).glow(glow).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 184.dp).padding(Space.two),
) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.padding(top = Space.one), horizontalArrangement = Arrangement.spacedBy(Space.half)) {
        Text(
            value,
            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-1.5).sp),
            color = Color.White,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            unit,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.alignByBaseline(),
        )
    }
    if (tag != null) {
        Text(
            tag.uppercase(),
            style = Tag,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.padding(top = Space.half).background(Color.White.copy(alpha = 0.16f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape).padding(horizontal = Space.one, vertical = 2.dp),
        )
    }
    Spacer(Modifier.weight(1f))
    Text(
        note,
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.9f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = Space.one, bottom = Space.one),
    )
    meter()
}

@Composable
internal fun GlowPanel(glow: Glow, title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(MaterialTheme.shapes.large).glow(glow).padding(bottom = Space.one)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            modifier = Modifier.padding(start = Space.two, top = Space.two, end = Space.two, bottom = Space.half)
                .semantics { heading() },
        )
        content()
    }

@Composable
internal fun Segments(filled: Int, total: Int) {
    if (total > MAX_SEGMENTS) return Meter(filled / total.toFloat(), Color.White, Color.White.copy(alpha = 0.3f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.half)) {
        repeat(total) { index ->
            Box(
                Modifier.weight(1f).height(Space.half)
                    .background(Color.White.copy(alpha = if (index < filled) 1f else 0.3f), CircleShape),
            )
        }
    }
}

@Composable
internal fun Meter(share: Float, color: Color, track: Color, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(share.coerceIn(0f, 1f), tween(FILL_MS), label = "meter")
    Box(modifier.fillMaxWidth().height(Space.half).clip(CircleShape).background(track), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(shown).background(color, CircleShape))
    }
}
