package dev.mediaremote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.data.Toast
import dev.mediaremote.data.ToastKind
import dev.mediaremote.data.Toasts
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SHOW_MS = 4_000L
private const val SHOW_PROBLEM_MS = 7_000L
private const val VISIBLE_IN_STACK = 3
private const val SHRINK = 0.05f
private const val SWIPE_SHARE = 0.3f
private val PEEK = 10.dp

@Composable
internal fun ToastStack(toasts: Toasts, modifier: Modifier = Modifier) {
    val all by toasts.all.collectAsStateWithLifecycle()
    val staying = all.filterNot { it.leaving }
    val heights = remember { mutableStateMapOf<String, Int>() }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(staying.size) { if (staying.size < 2) open = false }
    val gap = with(LocalDensity.current) { Space.one.toPx() }
    val peek = with(LocalDensity.current) { PEEK.toPx() }

    Box(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(Space.two)
            .widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        all.forEach { toast ->
            key(toast.key) {
                val depth = if (toast.leaving) 0 else staying.size - 1 - staying.indexOf(toast)
                val inFront = staying.takeLast(depth)
                val lift by animateFloatAsState(
                    if (open) inFront.sumOf { heights[it.key] ?: 0 } + depth * gap else depth * peek, label = "lift",
                )
                val scale by animateFloatAsState(if (open) 1f else 1f - depth * SHRINK, label = "scale")
                val alpha by animateFloatAsState(if (open || depth < VISIBLE_IN_STACK) 1f else 0f, label = "alpha")
                ToastItem(
                    toast = toast,
                    paused = open,
                    onDismiss = { toasts.dismiss(toast.key) },
                    onGone = { toasts.remove(toast.id) },
                    onClick = if (staying.size > 1) ({ open = !open }) else null,
                    modifier = Modifier.onSizeChanged { heights[toast.key] = it.height }.graphicsLayer {
                        translationY = -lift
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    },
                )
            }
        }
    }
}

@Composable
private fun ToastItem(
    toast: Toast,
    paused: Boolean,
    onDismiss: () -> Unit,
    onGone: () -> Unit,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = !toast.leaving
    LaunchedEffect(toast.leaving, shown.isIdle, shown.currentState) {
        if (toast.leaving && shown.isIdle && !shown.currentState) onGone()
    }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(toast.id, paused, toast.leaving) {
        if (paused || toast.stays || toast.leaving) return@LaunchedEffect
        val time = if (toast.kind == ToastKind.PROBLEM) SHOW_PROBLEM_MS else SHOW_MS
        delay(accessibility?.calculateRecommendedTimeoutMillis(time, containsIcons = true, containsText = true) ?: time)
        onDismiss()
    }

    val scope = rememberCoroutineScope()
    val slide = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    LaunchedEffect(toast.id) { slide.snapTo(0f) }

    AnimatedVisibility(
        shown,
        modifier,
        enter = slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
    ) {
        Row(
            Modifier.fillMaxWidth().onSizeChanged { width = it.width }
                .graphicsLayer {
                    translationX = slide.value
                    alpha = if (width > 0) 1f - abs(slide.value) / width else 1f
                }
                .draggable(
                    state = rememberDraggableState { moved -> scope.launch { slide.snapTo(slide.value + moved) } },
                    orientation = Orientation.Horizontal,
                    enabled = !toast.stays,
                    onDragStopped = { velocity ->
                        if (width > 0 && abs(slide.value) > width * SWIPE_SHARE) {
                            slide.animateTo(if (slide.value > 0) width.toFloat() else -width.toFloat())
                            onDismiss()
                        } else {
                            slide.animateTo(0f, initialVelocity = velocity)
                        }
                    },
                )
                .shadow(8.dp, MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                .clickable(enabled = onClick != null, onClickLabel = "Show or hide older messages") { onClick?.invoke() }
                .heightIn(min = 64.dp).padding(horizontal = Space.two)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(Space.two),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(toast.icon),
                contentDescription = null,
                tint = when (toast.kind) {
                    ToastKind.PROBLEM -> MaterialTheme.colorScheme.error
                    ToastKind.RECORDING -> Recording
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(Space.three),
            )
            Text(
                toast.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = Space.one),
            )
            toast.action?.let { action -> TextButton(onClick = action.run) { Text(action.label) } }
        }
    }
}
