package dev.mediaremote.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.mediaremote.data.MAX_NAME_LENGTH

@Composable
internal fun RenameButton(name: String, onRename: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    TextButton(onClick = { draft = name }) { Text("Rename") }
    val text = draft ?: return
    AlertDialog(
        onDismissRequest = { draft = null },
        title = { Text("Rename device") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { draft = it.take(MAX_NAME_LENGTH) },
                singleLine = true,
                supportingText = { Text("Leave empty to use the model name") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    draft = null
                    onRename(text)
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { draft = null }) { Text("Cancel") } },
    )
}
