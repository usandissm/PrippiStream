package com.prippi.stream

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val GRANT = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

private fun notify(context: Context, message: String) =
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()

@Composable
internal fun downloadFolderPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val current by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(tree, GRANT) }
                .onSuccess { current(tree) }
                .onFailure { notify(context, "Android non ha concesso accesso alla cartella. Scegli una sottocartella.") }
        }
    }
    return {
        runCatching { launcher.launch(DownloadExport.destination(context)) }
            .onFailure { notify(context, "Il selettore di cartelle non è disponibile su questo dispositivo.") }
    }
}

@Composable
internal fun DownloadExportSetting(focusFrame: @Composable (Modifier) -> Modifier = { it }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tree by remember { mutableStateOf(DownloadExport.destination(context)) }
    var busy by remember { mutableStateOf(false) }
    val choose = downloadFolderPicker { selected ->
        if (!busy) {
            busy = true
            scope.launch {
                val set = withContext(Dispatchers.IO) {
                    runCatching {
                        val existing = DownloadLibrary.read().mapTo(hashSetOf()) { it.key }
                        DownloadExport.configure(context, selected, existing)
                    }.isSuccess
                }
                if (set) tree = selected else notify(context, "Impossibile impostare la cartella esterna.")
                busy = false
            }
        }
    }
    val label = tree?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfterLast('/') }.getOrNull() }
    ListItem(
        headlineContent = { Text("Destinazione download") },
        supportingContent = {
            Column {
                Text(if (tree == null) "Solo nell’app. Puoi aggiungere una copia in una cartella condivisa o su USB."
                    else "Nell’app + copia dei nuovi download in ${label ?: "cartella selezionata"}.")
                DownloadExport.lastFailure(context)?.let { Text("Copia non riuscita: $it. Riprova dalla sezione Download.") }
            }
        },
        trailingContent = {
            Column {
                TextButton(onClick = choose, enabled = !busy, modifier = focusFrame(Modifier)) { Text("Scegli cartella") }
                if (tree != null) TextButton(
                    modifier = focusFrame(Modifier), enabled = !busy,
                    onClick = {
                        DownloadExport.configure(context, null, emptySet())
                        tree = null
                    },
                ) { Text("Solo nell’app") }
            }
        },
    )
}
