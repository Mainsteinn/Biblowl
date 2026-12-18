package dev.mainstein.openshelf.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mainstein.openshelf.App
import dev.mainstein.openshelf.BuildConfig
import dev.mainstein.openshelf.Folders
import dev.mainstein.openshelf.MainActivity
import dev.mainstein.openshelf.S
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(host: MainActivity) {
    val app = App.get(host)
    val store = app.store
    val settings by store.settings.collectAsStateWithLifecycle()
    val sync by store.sync.collectAsStateWithLifecycle()
    val syncing by app.sync.running.collectAsStateWithLifecycle()
    var folders by remember { mutableStateOf(Folders.list(host)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + LocalNavPad.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(S.settings, style = MaterialTheme.typography.headlineMedium)

        Section(S.syncTitle) {
            if (sync.account.isEmpty()) {
                Text(S.syncIntro, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button({ host.connectDrive() }) { Icon(Icons.Cloud, null); Spacer(Modifier.width(8.dp)); Text(S.connectGoogle) }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Cloud, null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sync.account, style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                syncing -> S.syncing
                                sync.lastError.isNotEmpty() -> S.syncFailed(sync.lastError)
                                sync.lastSync > 0 -> S.lastSynced(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, dev.mainstein.openshelf.Lang.locale).format(Date(sync.lastSync)))
                                else -> S.notSyncedYet
                            },
                            fontSize = 13.sp,
                            color = if (sync.lastError.isNotEmpty() && !syncing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ host.syncNow() }, enabled = !syncing) { Icon(Icons.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(S.syncNow) }
                    if (sync.lastError.isNotEmpty()) OutlinedButton({ host.connectDrive() }) { Text(S.signInAgain) }
                    OutlinedButton({ app.sync.disconnect() }) { Text(S.disconnect) }
                }
                Spacer(Modifier.height(8.dp))
                Text(S.syncWhat, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Section(S.appearance) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to S.themeSystem, "light" to S.themeLight, "dark" to S.themeDark).forEach { (k, l) ->
                    FilterChip(settings.appTheme == k, { store.updateSettings { it.copy(appTheme = k) } }, label = { Text(l) })
                }
            }
        }

        Section(S.language) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to S.languageSystem, "tr" to "Türkçe", "en" to "English").forEach { (k, l) ->
                    FilterChip(settings.language == k, { store.updateSettings { it.copy(language = k) } }, label = { Text(l) })
                }
            }
        }

        Section(S.readingSection) {
            Toggle(S.volumeKeys, settings.volumeKeys) { v -> store.updateSettings { it.copy(volumeKeys = v) } }
            Toggle(S.readOnly, settings.readOnly) { v -> store.updateSettings { it.copy(readOnly = v) } }
            Toggle(S.keepScreenOn, settings.keepScreenOn) { v -> store.updateSettings { it.copy(keepScreenOn = v) } }
            Text(S.tapZones, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf("edges" to S.tapEdges, "all" to S.tapAll, "off" to S.tapOff).forEach { (k, l) ->
                    FilterChip(settings.tapZones == k, { store.updateSettings { it.copy(tapZones = k) } }, label = { Text(l) })
                }
            }
        }

        Section(S.watchedFolders) {
            Text(S.watchedFoldersSub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (f in folders) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Folder, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(f.lastPathSegment?.substringAfter(':')?.ifEmpty { "/" } ?: f.toString(), Modifier.weight(1f), maxLines = 1)
                IconButton({ Folders.remove(host, f); folders = Folders.list(host) }) { Icon(Icons.Close, S.remove) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton({ host.addFolder() }) { Text(S.addFolder) }
                if (folders.isNotEmpty()) OutlinedButton({ host.scanFolders() }) { Text(S.scanNow) }
            }
        }

        Section(S.about) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Open Shelf", style = MaterialTheme.typography.titleLarge)
                    Text("${S.version} ${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(S.aboutText, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Switch(value, onChange)
    }
}
