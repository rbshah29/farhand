package dev.mediaremote.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mediaremote.R

private val WIDE = 600.dp
private const val HERO_SHARE = 0.46f

internal fun Modifier.fadeOut(from: Float = 0.45f): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }

@Composable
internal fun BoxScope.PlayingHero(cover: Cover?, title: String, artist: String) {
    val wide = windowWidth() >= WIDE
    val height = heroHeight(HERO_SHARE)
    if (cover == null) {
        IconHero(R.drawable.ic_music, height)
    } else {
        Image(
            if (wide) cover.soft else cover.image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = Modifier.fillMaxWidth().height(height).fadeOut(),
        )
        Shade()
    }
    Row(
        Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth()
            .padding(horizontal = Space.three),
        horizontalArrangement = Arrangement.spacedBy(Space.three),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (wide && cover != null) {
            Image(
                cover.image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(160.dp).clip(MaterialTheme.shapes.large),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist.isNotEmpty()) {
                Text(
                    artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.Shade() = Box(
    Modifier.matchParentSize().background(
        Brush.verticalGradient(
            0f to Ink.copy(alpha = 0.7f),
            0.25f to Ink.copy(alpha = 0.45f),
            0.45f to Color.Transparent,
            0.8f to Ink.copy(alpha = 0.65f),
            1f to Color.Transparent,
        ),
    ),
)

@Composable
internal fun BoxScope.TopShade() = Box(
    Modifier.matchParentSize().background(Brush.verticalGradient(0f to Ink.copy(alpha = 0.7f), 0.45f to Color.Transparent)),
)
