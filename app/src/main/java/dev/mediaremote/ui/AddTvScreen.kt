package dev.mediaremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.tv.PAIRING_CODE_LENGTH
import dev.mediaremote.tv.PendingPairing
import dev.mediaremote.tv.TvException
import dev.mediaremote.tv.TvProblem
import dev.mediaremote.tv.TvRepository
import dev.mediaremote.tv.parseIpv4
import kotlinx.coroutines.launch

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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader("Add a TV", onBack)
        val current = pairing
        if (current == null) {
            ChooseTv(tvs, busy) { host, name -> attempt { pairing = tvs.startPairing(host, name) } }
        } else {
            EnterCode(current.tv.name, busy, onCancel = { pairing = null }) { code ->
                attempt { onPaired(current.finish(code).id) }
            }
        }
        problem?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun ChooseTv(tvs: TvRepository, busy: Boolean, onChoose: (host: String, name: String?) -> Unit) {
    val found by remember { tvs.network.discover() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var address by rememberSaveable { mutableStateOf("") }
    Text("Works with Android TV and Google TV. Turn the TV on and connect this phone to the same Wi-Fi.")
    if (found.isEmpty()) Text("Looking for TVs…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    found.forEach { tv ->
        Card(onClick = { onChoose(tv.host, tv.name) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tv.name, style = MaterialTheme.typography.titleMedium)
                Text(tv.host, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text("TV's IP address") },
        supportingText = { Text("If the TV isn't listed, find this in its network settings") },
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
    Text("Enter the code shown on $name.")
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
