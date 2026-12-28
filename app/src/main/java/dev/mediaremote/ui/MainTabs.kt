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

private val RAIL_FROM = 600.dp

internal enum class MainTab(val label: String, @param:DrawableRes val icon: Int) {
    DASHBOARD("Dashboard", R.drawable.ic_dashboard),
    DEVICES("Devices", R.drawable.ic_devices),
    SETTINGS("Settings", R.drawable.ic_settings),
}

@Composable
internal fun WithTabs(selected: MainTab?, onSelect: (MainTab) -> Unit, content: @Composable BoxScope.() -> Unit) {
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
                MainTab.entries.forEach { tab ->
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
                    MainTab.entries.forEach { tab ->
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
