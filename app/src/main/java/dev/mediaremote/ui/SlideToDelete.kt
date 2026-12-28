package dev.mediaremote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.mediaremote.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val DELETE_SHARE = 0.4f
private const val SLIDE_MS = 220
private val FLING = 900.dp

@Composable
internal fun SlideToDelete(
    visible: Boolean,
    enabled: Boolean,
    onDelete: () -> Unit,
    content: @Composable (slideAway: () -> Unit) -> Unit,
) = AnimatedVisibility(
    visible,
    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
    exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(),
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val fling = with(LocalDensity.current) { FLING.toPx() }
    val slide = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) { if (visible) slide.animateTo(0f) }

    fun passed(offset: Float) = width > 0 && -offset > width * DELETE_SHARE

    fun slideAway() {
        scope.launch {
            slide.animateTo(-width.toFloat(), tween(SLIDE_MS))
            onDelete()
        }
    }

    Box(
        Modifier.padding(bottom = Space.two).onSizeChanged { width = it.width }.draggable(
            state = rememberDraggableState { moved ->
                val next = (slide.value + moved).coerceIn(-width.toFloat(), 0f)
                if (passed(next) != passed(slide.value)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                scope.launch { slide.snapTo(next) }
            },
            orientation = Orientation.Horizontal,
            enabled = enabled && visible,
            onDragStopped = { velocity ->
                val away = velocity < fling && (passed(slide.value) || velocity < -fling && slide.value < 0f)
                if (away) slideAway() else slide.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), velocity)
            },
        ),
    ) {
        Box(Modifier.matchParentSize()) {
            Box(
                Modifier.align(AbsoluteAlignment.CenterRight).fillMaxHeight()
                    .layout { measurable, constraints ->
                        val shown = (-slide.value - Space.one.toPx()).roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = shown, maxWidth = shown))
                        layout(shown, placeable.height) { placeable.place(0, 0) }
                    }
                    .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.error),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.size(Space.three).graphicsLayer {
                        val progress = if (width > 0) (-slide.value / (width * DELETE_SHARE)).coerceIn(0f, 1f) else 0f
                        alpha = progress
                        scaleX = 0.6f + 0.6f * progress
                        scaleY = scaleX
                    },
                )
            }
        }
        Box(Modifier.absoluteOffset { IntOffset(slide.value.roundToInt(), 0) }) { content(::slideAway) }
    }
}
