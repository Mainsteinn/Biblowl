package dev.mainstein.biblowl.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.BuildConfig
import dev.mainstein.biblowl.Lang
import dev.mainstein.biblowl.MainActivity
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Backup
import dev.mainstein.biblowl.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/**
 * Backup and restore as the person sees them. The work runs in the app's own scope, not the screen's, so turning
 * the phone does not stop it; its state lives here for the same reason.
 */
object Backups {
    data class Work(val restoring: Boolean, val done: Int = 0, val total: Int = 0)
    data class Pending(val uri: Uri, val created: Long, val books: Int, val notes: Int, val files: Int)

    val work = MutableStateFlow<Work?>(null)
    /** A picked backup, read and checked, waiting for the person to confirm. */
    val pending = MutableStateFlow<Pending?>(null)
    /** One line for the snackbar once a backup or restore ends. */
    val outcome = MutableStateFlow<String?>(null)
    val lastBackup = MutableStateFlow(-1L)

    private fun prefs(c: Context) = c.getSharedPreferences("device", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (lastBackup.value < 0) lastBackup.value = prefs(c).getLong("lastBackup", 0)
    }

    /** The choice is kept on disk: the file picker may outlive this screen and even the app's process. */
    fun choose(c: Context, files: Boolean) = prefs(c).edit { putBoolean("backupWithFiles", files) }

    fun suggestedName() = "Biblowl backup ${java.time.LocalDate.now()}.zip"

    fun save(context: Context, uri: Uri) {
        val app = App.get(context)
        if (work.value != null) return
        val files = prefs(app).getBoolean("backupWithFiles", false)
        work.value = Work(restoring = false)
        app.scope.launch(Dispatchers.IO) {
            val r = runCatching {
                val stream = runCatching { app.contentResolver.openOutputStream(uri, "wt") }.getOrNull() ?: app.contentResolver.openOutputStream(uri, "w")
                (stream ?: throw IOException("Cannot write")).use { out ->
                    Backup.write(app, app.store, out, files, BuildConfig.VERSION_NAME) { d, t -> work.value = Work(false, d, t) }
                }
            }
            if (r.isSuccess) {
                val now = Store.now()
                prefs(app).edit { putLong("lastBackup", now) }
                lastBackup.value = now
            } else {
                // A half-written backup would only mislead later.
                runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
            }
            outcome.value = if (r.isSuccess) S.backupDone else if (r.exceptionOrNull().isNoSpace()) S.noSpace else S.backupFailed
            work.value = null
        }
    }

    /** Reads a picked file and, when it is a backup, asks before anything changes. */
    fun inspect(context: Context, uri: Uri) {
        val app = App.get(context)
        app.scope.launch(Dispatchers.IO) {
            runCatching { (app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read")).use { Backup.read(it) } }
                .onSuccess { c -> pending.value = Pending(uri, c.manifest.created, c.books, c.notes, c.files) }
                .onFailure { outcome.value = if (it is Backup.NotABackup) S.notABackup else S.restoreFailed }
        }
    }

    fun restore(context: Context, p: Pending) {
        val app = App.get(context)
        pending.value = null
        if (work.value != null) return
        work.value = Work(restoring = true)
        app.scope.launch {
            val r = runCatching {
                Backup.restore(app, app.store, app.importer, { app.contentResolver.openInputStream(p.uri) ?: throw IOException("Cannot read") }) { d, t ->
                    work.value = Work(true, d, t)
                }
            }
            outcome.value = r.fold(
                { res -> S.restoreDone(res.books, res.files) + if (res.skipped > 0) ". " + S.restoreSkipped(res.skipped) else "" },
                { e -> if (e is Backup.NotABackup) S.notABackup else if (e.isNoSpace()) S.noSpace else S.restoreFailed },
            )
            work.value = null
        }
    }

    private fun Throwable?.isNoSpace(): Boolean =
        this is Backup.NoSpace || (this is IOException && message.orEmpty().contains("ENOSPC")) || (this?.cause?.isNoSpace() ?: false)

    fun date(t: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, Lang.locale).format(Date(t))
}

/** The Backup section of Settings. */
@Composable
fun BackupSection(host: MainActivity) {
    Backups.load(host)
    val last by Backups.lastBackup.collectAsState()
    var choosing by rememberSaveable { mutableStateOf(false) }
    Text(S.backupSub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (last > 0) Text(S.lastBackup(Backups.date(last)), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
        OutlinedButton({ choosing = true }) { Text(S.backUp) }
        OutlinedButton({ host.pickBackup() }) { Text(S.restore) }
    }
    if (choosing) BackupChoice(onDismiss = { choosing = false }) { files ->
        choosing = false
        host.createBackup(files)
    }
}

@Composable
private fun BackupChoice(onDismiss: () -> Unit, onSave: (Boolean) -> Unit) {
    val context = LocalContext.current
    var files by rememberSaveable { mutableStateOf(false) }
    val size by produceState<Long?>(null) { value = withContext(Dispatchers.IO) { Backup.fileBytes(App.get(context).store) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.backupWhat) },
        text = {
            Column(Modifier.selectableGroup()) {
                Choice(S.backupSmall, S.backupSmallSub, !files) { files = false }
                Choice(S.backupFull, size?.let { if (it == 0L) S.backupNoFiles else S.backupFullSub(megabytes(it)) }, files) { files = true }
            }
        },
        confirmButton = { TextButton({ onSave(files) }) { Text(S.backUp) } },
        dismissButton = { TextButton(onDismiss) { Text(S.cancel) } },
    )
}

@Composable
private fun Choice(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontSize = 15.sp)
            if (sub != null) Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun megabytes(bytes: Long): String = when {
    bytes < 1_000_000 -> "1 MB"
    bytes < 1_000_000_000 -> "${(bytes + 500_000) / 1_000_000} MB"
    else -> "%.1f GB".format(Lang.locale, bytes / 1_000_000_000.0)
}

/** Progress and the confirmation before a restore; shown over every tab. */
@Composable
fun BackupDialogs() {
    val context = LocalContext.current
    val work by Backups.work.collectAsState()
    val pending by Backups.pending.collectAsState()
    work?.let { w ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(if (w.restoring) S.restoring else S.backingUp) },
            text = {
                Column {
                    if (w.total > 0) {
                        val done = w.done.coerceIn(0, w.total)
                        LinearProgressIndicator(progress = { done.toFloat() / w.total }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text(S.progressOf(done, w.total), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
        )
    }
    pending?.takeIf { work == null }?.let { p ->
        AlertDialog(
            onDismissRequest = { Backups.pending.value = null },
            title = { Text(S.restoreQ) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(S.restoreSummary(Backups.date(p.created), p.books, p.notes, p.files))
                    Text(S.restoreNote, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton({ Backups.restore(context, p) }) { Text(S.restore) } },
            dismissButton = { TextButton({ Backups.pending.value = null }) { Text(S.cancel) } },
        )
    }
}
