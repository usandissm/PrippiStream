package com.prippi.stream

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class YoutubeDownloadOptions(val id: String, val title: String, val heights: List<Int>)

@Composable
internal fun YoutubeDownloadDialog(
    inspect: suspend (String) -> YoutubeDownloadOptions,
    enqueue: (YoutubeDownloadOptions, Int) -> Unit,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<YoutubeDownloadOptions?>(null) }
    var height by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (options == null) "Aggiungi da YouTube" else "Scegli qualità") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                val found = options
                if (found == null) {
                    Text("Incolla il link di un video che hai il diritto di scaricare.")
                    OutlinedTextField(
                        value = link, onValueChange = { link = it.take(2048); error = "" },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrect = false),
                        enabled = !busy, label = { Text("Link YouTube") },
                    )
                    if (busy) {
                        CircularProgressIndicator()
                        Text("Verifico le qualità disponibili…")
                    }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                } else {
                    Text(found.title, maxLines = 2)
                    found.heights.forEach { choice ->
                        ListItem(
                            headlineContent = { Text("${choice}p") },
                            leadingContent = { RadioButton(selected = height == choice, onClick = null) },
                            modifier = Modifier.selectable(height == choice, role = Role.RadioButton) { height = choice },
                        )
                    }
                }
            }
        },
        confirmButton = {
            val found = options
            TextButton(
                enabled = !busy && (if (found == null) link.isNotBlank() else height > 0),
                onClick = {
                    if (found != null) {
                        enqueue(found, height)
                        dismiss()
                    } else {
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                options = inspect(link).also { height = it.heights.firstOrNull() ?: 0 }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message?.substringAfter("ValueError: ")
                                    ?.takeIf { failure.message?.contains("ValueError: ") == true && it.length < 150 }
                                    ?: "Non riesco a leggere il video. Controlla il link e riprova."
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            ) { Text(if (found == null) "Verifica" else "Scarica") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Annulla") } },
    )
}
