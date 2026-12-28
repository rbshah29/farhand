package dev.mediaremote.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import dev.mediaremote.App
import dev.mediaremote.data.Settings
import dev.mediaremote.data.ThemeMode
import kotlin.math.hypot
import kotlin.math.max
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val REVEAL_MS = 950

internal class RevealOrigin {
    var center: Offset? = null
}

internal val LocalRevealOrigin = staticCompositionLocalOf { RevealOrigin() }

@Composable
internal fun rememberThemeSwitch(app: App): ThemeSwitch {
    val scope = rememberCoroutineScope()
    val origin = LocalRevealOrigin.current
    return remember(app, scope, origin) { ThemeSwitch(app, scope, origin) }
}

internal class ThemeSwitch(private val app: App, private val scope: CoroutineScope, private val origin: RevealOrigin) {
    private var center = Offset.Zero

    val place: Modifier = Modifier.onGloballyPositioned { center = it.boundsInRoot().center }

    fun set(mode: ThemeMode) {
        origin.center = center
        scope.launch { app.settings.setTheme(mode) }
    }
}

@Composable
internal fun RevealingTheme(settings: Settings, content: @Composable () -> Unit) {
    val wanted = wantsDark(settings) ?: return
    var dark by remember { mutableStateOf(wanted) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    var capturing by remember { mutableStateOf(false) }
    val layer = rememberGraphicsLayer()
    val progress = remember { Animatable(0f) }
    val origin = remember { RevealOrigin() }
    val ink = remember { Path() }
    var splat by remember { mutableStateOf(InkSplat(Random)) }

    LaunchedEffect(wanted) {
        if (dark == wanted) return@LaunchedEffect
        try {
            capturing = true
            repeat(2) { withFrameNanos { } }
            val picture = layer.toImageBitmap()
            progress.snapTo(0f)
            splat = InkSplat(Random)
            before = picture
            dark = wanted
            capturing = false
            progress.animateTo(1f, tween(REVEAL_MS, easing = FastOutSlowInEasing))
        } finally {
            dark = wanted
            before = null
            origin.center = null
            capturing = false
        }
    }

    Box(
        Modifier.fillMaxSize().drawWithContent {
            if (capturing) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else {
                drawContent()
            }
            before?.let { old ->
                val center = origin.center ?: size.center
                val reach = hypot(max(center.x, size.width - center.x), max(center.y, size.height - center.y))
                splat.draw(ink, center, reach, progress.value)
                clipPath(ink, ClipOp.Difference) { drawImage(old) }
            }
        },
    ) { CompositionLocalProvider(LocalRevealOrigin provides origin) { FarhandTheme(dark, content) } }
}
