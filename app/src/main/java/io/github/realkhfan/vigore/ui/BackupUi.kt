package io.github.realkhfan.vigore.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Backup
import io.github.realkhfan.vigore.data.Found
import io.github.realkhfan.vigore.data.Snapshot
import io.github.realkhfan.vigore.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private fun dateText(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

private fun Snapshot.summary() = "${entries.size} logged foods, ${weighIns.size} weigh-ins and ${foods.size} own foods" +
    if (coach.profile != null) ", with goal and targets" else ""

class BackupActions(val choose: () -> Unit, val restore: () -> Unit)

/**
 * Picking a folder and restoring from it. A folder that already holds a different backup (a reinstall, a new
 * phone) is only used after the user says which data to keep, so a backup is never overwritten without asking.
 */
@Composable
fun rememberBackupActions(store: Store, backup: Backup): BackupActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A backup waiting for an answer, and what the phone holds. tree null: restoring from the folder already in use.
    var offer by remember { mutableStateOf<Triple<Uri?, Found, Snapshot>?>(null) }
    fun start(tree: Uri, found: Found?) = scope.launch {
        if (!withContext(Dispatchers.IO) { backup.use(tree) }) {
            Toast.makeText(context, "Vigore can't save in that folder. Please choose another one.", Toast.LENGTH_LONG).show()
            return@launch
        }
        if (found != null) store.restore(found.data) else store.copyNow()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            val found = withContext(Dispatchers.IO) { backup.read(tree) }
            val phone = store.snapshot()
            if (found == null || found.data.isEmpty || found.data == phone) start(tree, null) else offer = Triple(tree, found, phone)
        }
    }
    offer?.let { (tree, found, phone) ->
        val picking = tree != null
        AlertDialog(
            onDismissRequest = { offer = null },
            title = { Text("Restore your data?") },
            text = {
                Text(
                    "“${found.folderName}” has a Vigore backup from ${dateText(found.savedAt)} with ${found.data.summary()}. " +
                        "This phone has ${phone.summary()}.\n\n" +
                        if (picking) "Restore puts the backup on this phone. Keep replaces the backup with this phone's data." else "Restoring replaces everything on this phone with the backup.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    offer = null
                    if (tree != null) start(tree, found) else scope.launch { store.restore(found.data) }
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = {
                    offer = null
                    if (tree != null) start(tree, null)
                }) { Text(if (picking) "Keep this phone's" else "Cancel") }
            },
        )
    }
    return BackupActions(
        choose = { picker.launch(backup.folder) },
        restore = {
            val tree = backup.folder
            if (tree != null) scope.launch {
                val found = withContext(Dispatchers.IO) { backup.read(tree) }
                if (found == null || found.data.isEmpty) Toast.makeText(context, "There is no backup in this folder yet.", Toast.LENGTH_LONG).show()
                else offer = Triple(null, found, store.snapshot())
            }
        },
    )
}

/** Asked once on first start, before the setup, so a reinstall can restore instead of starting over. */
@Composable
fun BackupQuestion(store: Store, backup: Backup) {
    val actions = rememberBackupActions(store, backup)
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Keep a backup?") },
        text = {
            Text(
                "Choose a folder, and Vigore saves all your data there after every change, as ${Backup.FILE_NAME}. " +
                    "Back that folder up the way you like, for example with Syncthing or by copying it to a computer.\n\n" +
                    "If the folder already has a backup, you can restore it.\n\n" +
                    "The file is plain text, and progress photos go in a \"photos\" folder beside it: anything that can read the folder can read your food log, weight and photos.",
            )
        },
        confirmButton = { TextButton(onClick = actions.choose) { Text("Choose folder") } },
        dismissButton = { TextButton(onClick = backup::notNow) { Text("Not now") } },
    )
}

@Composable
fun BackupSettings(store: Store, backup: Backup) {
    val actions = rememberBackupActions(store, backup)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (backup.folder == null) {
        Text("Save all your data to a folder you choose, after every change, so you can back it up yourself.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = actions.choose, modifier = Modifier.padding(top = 8.dp)) { Text("Choose folder") }
        return
    }
    Text("Saving to “${backup.folderName}” as ${Backup.FILE_NAME} after every change.", style = MaterialTheme.typography.bodyMedium)
    Text(
        when {
            backup.failing -> "The last backup failed. The folder may be gone or Vigore lost access to it. Choose it again."
            backup.savedAt > 0 -> "Last saved ${dateText(backup.savedAt)}."
            else -> "Saved after your next change."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = if (backup.failing) MaterialTheme.colorScheme.error else muted,
        modifier = Modifier.padding(top = 4.dp),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        OutlinedButton(onClick = actions.choose) { Text("Change folder") }
        OutlinedButton(onClick = actions.restore) { Text("Restore") }
        TextButton(onClick = backup::stop) { Text("Stop") }
    }
}
