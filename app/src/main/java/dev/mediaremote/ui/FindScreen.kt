package dev.mediaremote.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.R
import kotlinx.coroutines.flow.StateFlow

private const val HERO_SHARE = 0.5f

@Composable
internal fun FindScreen(ringing: StateFlow<String?>, onStop: () -> Unit) {
    val message by ringing.collectAsStateWithLifecycle()
    Screen(
        title = null,
        onBack = null,
        hero = { IconHero(R.drawable.ic_find, heroHeight(HERO_SHARE), MaterialTheme.colorScheme.tertiary) },
    ) {
        Text(
            message.orEmpty().ifEmpty { "Someone is looking for this device" },
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.two),
        )
        Button(onClick = onStop, modifier = Modifier.fillMaxWidth().height(72.dp)) {
            Text("Stop ringing", style = MaterialTheme.typography.titleLarge)
        }
    }
}
