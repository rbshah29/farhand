package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
    maxWidth: Dp = MAX_CONTENT_WIDTH,
    scroll: ScrollState = rememberScrollState(),
    subtitle: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    header: @Composable () -> Unit = {},
    hero: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TopBar(title, onBack, maxWidth, subtitle, actions)
        header()
        Column(
            Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            hero()
            Column(
                Modifier.widthIn(max = maxWidth).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(Space.two),
                verticalArrangement = Arrangement.spacedBy(Space.two),
                content = content,
            )
        }
    }
}

@Composable
private fun TopBar(
    title: String?,
    onBack: (() -> Unit)?,
    maxWidth: Dp,
    subtitle: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) = Row(
    Modifier.widthIn(max = maxWidth).fillMaxWidth()
        .padding(horizontal = Space.two, vertical = Space.one).heightIn(min = Space.six),
    horizontalArrangement = Arrangement.spacedBy(Space.two),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (onBack != null) RoundButton(R.drawable.ic_back, "Back", onClick = onBack)
    Column(Modifier.weight(1f)) {
        if (title != null) {
            val type = MaterialTheme.typography
            Text(
                title,
                style = if (onBack == null) type.headlineMedium else type.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
internal fun IconHero(@DrawableRes icon: Int, height: Dp) = Box(
    Modifier.fillMaxWidth().height(height),
    contentAlignment = Alignment.Center,
) { Disc(icon, 96.dp) }
