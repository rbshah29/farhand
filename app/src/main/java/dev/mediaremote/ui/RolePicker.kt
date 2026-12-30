package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.mediaremote.R
import dev.mediaremote.data.DeviceRole

internal val BUTTON_HEIGHT = 56.dp

internal val DeviceRole.title: String
    get() = when (this) {
        DeviceRole.CONTROLS -> "Control other devices"
        DeviceRole.CONTROLLED -> "Be controlled"
        DeviceRole.BOTH -> "Both"
    }

private val DeviceRole.explanation: String
    get() = when (this) {
        DeviceRole.CONTROLS -> "A remote for your other devices. Nothing here can be controlled, and its camera stays off."
        DeviceRole.CONTROLLED -> "Plays media or works as a camera. It can't control anything itself."
        DeviceRole.BOTH -> "Controls your other devices, and they can control this one."
    }

@get:DrawableRes
private val DeviceRole.icon: Int
    get() = when (this) {
        DeviceRole.CONTROLS -> R.drawable.ic_phone
        DeviceRole.CONTROLLED -> R.drawable.ic_camera
        DeviceRole.BOTH -> R.drawable.ic_devices
    }

@Composable
internal fun RoleChoices(chosen: DeviceRole?, onChoose: (DeviceRole) -> Unit) = Column(
    Modifier.selectableGroup(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    DeviceRole.entries.forEach { role ->
        val selected = role == chosen
        val edge = if (selected) {
            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large)
        } else {
            Modifier
        }
        Row(
            Modifier.fillMaxWidth().panel().then(edge)
                .selectable(selected, role = Role.RadioButton) { onChoose(role) }.padding(Space.two),
            horizontalArrangement = Arrangement.spacedBy(Space.two),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Disc(role.icon)
            Column(Modifier.weight(1f)) {
                Text(role.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    role.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RadioButton(selected, onClick = null)
        }
    }
}

@Composable
internal fun RoleScreen(current: DeviceRole, onBack: () -> Unit, onSave: (DeviceRole) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(current) }
    Screen("What this device does", onBack) {
        RoleChoices(chosen) { chosen = it }
        Button(
            onClick = { onSave(chosen) },
            enabled = chosen != current,
            modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT),
        ) { Text("Save") }
    }
}
