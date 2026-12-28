package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.mediaremote.R

internal val MAX_CONTENT_WIDTH = 640.dp

@Composable
internal fun Screen(
    title: String?,
    onBack: (() -> Unit)?,
    lights: Lights = Lights.Default,
    soft: ImageBitmap? = null,
    background: @Composable () -> Unit = { Ambient(lights, soft) },
    scroll: ScrollState = rememberScrollState(),
    subtitle: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    hero: (@Composable BoxScope.() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(Modifier.fillMaxSize()) {
        background()
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                hero?.invoke(this)
                TopBar(title, onBack, subtitle, actions)
            }
            Column(
                Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(Space.two),
                verticalArrangement = Arrangement.spacedBy(Space.two),
                content = content,
            )
        }
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier.fillMaxWidth().height(statusBar + Space.two)
                .graphicsLayer { alpha = (scroll.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to Ink, 0.6f to Ink.copy(alpha = 0.85f), 1f to Color.Transparent)),
        )
        overlay()
    }
}

@Composable
private fun TopBar(
    title: String?,
    onBack: (() -> Unit)?,
    subtitle: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) = Row(
    Modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
        .padding(horizontal = Space.two, vertical = Space.one).heightIn(min = Space.six),
    horizontalArrangement = Arrangement.spacedBy(Space.two),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (onBack != null) GlassButton(R.drawable.ic_back, "Back", onClick = onBack)
    Column(Modifier.weight(1f)) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        subtitle()
    }
    actions()
}

@Composable
internal fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

@Composable
internal fun heroHeight(share: Float): Dp =
    with(LocalDensity.current) { min(windowWidth(), LocalWindowInfo.current.containerSize.height.toDp() * share) }

@Composable
internal fun Glow(color: Color, modifier: Modifier = Modifier, centerX: Float = 0.5f, centerY: Float = 0.5f) =
    Canvas(modifier) {
        val center = Offset(size.width * centerX, size.height * centerY)
        val reach = size.maxDimension * 0.8f
        drawRect(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), center, reach * 0.6f))
    }

@Composable
internal fun IconHero(@DrawableRes icon: Int, height: Dp, color: Color = MaterialTheme.colorScheme.primary) = Box(
    Modifier.fillMaxWidth().height(height),
    contentAlignment = Alignment.Center,
) {
    Glow(color, Modifier.fillMaxSize().fadeOut())
    Disc(icon, 96.dp)
}
