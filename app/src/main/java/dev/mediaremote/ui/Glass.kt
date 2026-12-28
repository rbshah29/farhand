package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val DISABLED_ALPHA = 0.4f

internal enum class Glass(val fill: Float, val edge: Float) {
    PANEL(0.06f, 0.2f),
    CONTROL(0.1f, 0.28f),
}

@Composable
internal fun Modifier.glass(shape: Shape = MaterialTheme.shapes.large, layer: Glass = Glass.PANEL): Modifier =
    clip(shape)
        .background(Brush.verticalGradient(listOf(Color.White.copy(layer.fill * 1.8f), Color.White.copy(layer.fill))))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(layer.edge), Color.White.copy(layer.edge / 5))), shape)

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(Space.two),
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().glass().padding(padding),
    verticalArrangement = Arrangement.spacedBy(Space.two),
    content = content,
)

@Composable
internal fun GlassRow(
    @DrawableRes icon: Int,
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dot: Color? = null,
    lit: Boolean = false,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) = Row(
    modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA).lit(lit).glass()
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(Space.two),
    horizontalArrangement = Arrangement.spacedBy(Space.two),
    verticalAlignment = Alignment.CenterVertically,
) {
    Disc(icon)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (body != null) StatusLine(body, dot)
    }
    trailing()
}

@Composable
internal fun StatusLine(text: String, dot: Color?) = Row(
    horizontalArrangement = Arrangement.spacedBy(Space.one),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (dot != null) Box(Modifier.size(Space.one).background(dot, CircleShape))
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun Disc(@DrawableRes icon: Int, size: Dp = Space.six) = Box(
    Modifier.size(size).glass(CircleShape, Glass.CONTROL),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(size / 2)) }

@Composable
internal fun GlassButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = Space.six,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = Box(
    modifier.size(size).alpha(if (enabled) 1f else DISABLED_ALPHA).glass(CircleShape, Glass.CONTROL)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(size / 2)) }

@Composable
internal fun PlainButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = Space.three,
    enabled: Boolean = true,
    on: Boolean = false,
    onClick: () -> Unit,
) = Box(
    modifier.size(Space.six).clip(CircleShape).alpha(if (enabled) 1f else DISABLED_ALPHA)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) {
    Icon(
        painterResource(icon),
        contentDescription = label,
        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(iconSize),
    )
}

@Composable
internal fun Action(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    on: Boolean? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val press = if (on == null) {
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(value = on, enabled = enabled, role = Role.Switch) { onClick() }
    }
    val lit = if (on == true) Modifier.clip(CircleShape).background(accent) else Modifier.glass(CircleShape, Glass.CONTROL)
    Column(
        modifier.clip(MaterialTheme.shapes.medium).then(press).alpha(if (enabled) 1f else DISABLED_ALPHA)
            .padding(vertical = Space.one),
        verticalArrangement = Arrangement.spacedBy(Space.one),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(Space.six).then(lit), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = if (on == true) Ink else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(Space.three),
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SectionLabel(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleLarge,
    modifier = Modifier.padding(top = Space.two, start = Space.half),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onClose,
    sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
) {
    Column(
        Modifier.widthIn(max = MAX_CONTENT_WIDTH).verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = Space.three, end = Space.three, bottom = Space.three),
        verticalArrangement = Arrangement.spacedBy(Space.two),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        content()
    }
}
