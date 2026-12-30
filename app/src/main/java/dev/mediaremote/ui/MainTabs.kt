package dev.mediaremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.mediaremote.R
import dev.mediaremote.data.DeviceRole

private val RAIL_FROM = 600.dp

internal enum class MainTab(val label: String, @param:DrawableRes val icon: Int) {
    THIS_DEVICE("This device", R.drawable.ic_home),
    DASHBOARD("Dashboard", R.drawable.ic_dashboard),
    DEVICES("Devices", R.drawable.ic_devices),
    SETTINGS("Settings", R.drawable.ic_settings);

    companion object {
        fun of(role: DeviceRole): List<MainTab> =
            if (role.controls) listOf(DASHBOARD, DEVICES, SETTINGS) else listOf(THIS_DEVICE, SETTINGS)
    }
}

@Composable
internal fun WithTabs(
    tabs: List<MainTab>,
    selected: MainTab?,
    onSelect: (MainTab) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val base = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
    val rail = windowWidth() >= RAIL_FROM
    val taken = when {
        selected == null -> WindowInsets()
        rail -> WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
        else -> WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
    }
    Row(base) {
        if (rail && selected != null) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEach { tab ->
                    NavigationRailItem(
                        selected = tab == selected,
                        onClick = { onSelect(tab) },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f).consumeWindowInsets(taken)) { content() }
            if (!rail && selected != null) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == selected,
                            onClick = { onSelect(tab) },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        }
    }
}
