package dev.mediaremote.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.R
import dev.mediaremote.tv.PAIRING_CODE_LENGTH
import dev.mediaremote.tv.PendingPairing
import dev.mediaremote.tv.TvException
import dev.mediaremote.tv.TvProblem
import dev.mediaremote.tv.TvRepository
import dev.mediaremote.tv.parseIpv4
import kotlinx.coroutines.launch

private const val HERO_SHARE = 0.32f

@Composable
fun AddTvScreen(tvs: TvRepository, onPaired: (String) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pairing by remember { mutableStateOf<PendingPairing?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<TvProblem?>(null) }

    DisposableEffect(pairing) {
        val current = pairing
        onDispose { current?.close() }
    }

    fun attempt(action: suspend () -> Unit) {
        busy = true
        problem = null
        scope.launch {
            try {
                action()
            } catch (e: TvException) {
                problem = e.problem
                if (e.problem != TvProblem.WRONG_CODE) pairing = null
            } finally {
                busy = false
            }
        }
    }

    Screen("Add a TV", onBack, hero = { IconHero(R.drawable.ic_tv, heroHeight(HERO_SHARE)) }) {
        val current = pairing
        if (current == null) {
            ChooseTv(tvs, busy) { host, name -> attempt { pairing = tvs.startPairing(host, name) } }
        } else {
            EnterCode(current.tv.name, busy, onCancel = { pairing = null }) { code ->
                attempt { onPaired(current.finish(code).id) }
            }
        }
        problem?.let { Problem(it.message) }
    }
}

@Composable
private fun ChooseTv(tvs: TvRepository, busy: Boolean, onChoose: (host: String, name: String?) -> Unit) {
    val found by remember { tvs.network.discover() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var address by rememberSaveable { mutableStateOf("") }
    Text(if (found.isEmpty()) "Looking for TVs…" else "Choose your TV", style = MaterialTheme.typography.headlineSmall)
    Note("Android TV and Google TV. Turn it on and use the same Wi-Fi.")
    found.forEach { tv ->
        GlassRow(R.drawable.ic_tv, tv.name, tv.host, enabled = !busy) { onChoose(tv.host, tv.name) }
    }
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text("TV's IP address") },
        supportingText = { Text("Not listed? It's in the TV's network settings") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onChoose(address.trim(), null) }, enabled = !busy && parseIpv4(address) != null) {
        Text(if (busy) "Connecting…" else "Connect")
    }
}

@Composable
private fun EnterCode(name: String, busy: Boolean, onCancel: () -> Unit, onSubmit: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Text("Enter the code on $name", style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(
        value = code,
        onValueChange = { text ->
            code = text.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(PAIRING_CODE_LENGTH)
        },
        label = { Text("Pairing code") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onSubmit(code) }, enabled = !busy && code.length == PAIRING_CODE_LENGTH) {
        Text(if (busy) "Pairing…" else "Pair")
    }
    OutlinedButton(onClick = onCancel, enabled = !busy) { Text("Cancel") }
}
