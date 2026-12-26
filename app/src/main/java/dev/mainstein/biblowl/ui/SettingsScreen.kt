package dev.mainstein.biblowl.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.BuildConfig
import dev.mainstein.biblowl.Folders
import dev.mainstein.biblowl.MainActivity
import dev.mainstein.biblowl.Links
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.WhatsNew
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(host: MainActivity) {
    val app = App.get(host)
    val store = app.store
    val settings by store.settings.collectAsStateWithLifecycle()
    var showNews by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showLicenses by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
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
                                sync.lastSync > 0 -> S.lastSynced(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, dev.mainstein.biblowl.Lang.locale).format(Date(sync.lastSync)))
                                else -> S.notSyncedYet
                            },
                            fontSize = 13.sp,
                            color = if (sync.lastError.isNotEmpty() && !syncing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ host.syncNow() }, enabled = !syncing) { Icon(Icons.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(S.syncNow) }
                    if (sync.lastError.isNotEmpty()) OutlinedButton({ host.connectDrive() }) { Text(S.signInAgain) }
                    OutlinedButton({ app.sync.disconnect() }) { Text(S.disconnect) }
                }
                Spacer(Modifier.height(8.dp))
                Text(S.syncWhat, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Section(S.backupSection) { BackupSection(host) }

        Section(S.appearance) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to S.themeSystem, "light" to S.themeLight, "dark" to S.themeDark).forEach { (k, l) ->
                    FilterChip(settings.appTheme == k, { store.updateSettings { it.copy(appTheme = k) } }, label = { Text(l) })
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                Spacer(Modifier.height(4.dp))
                Toggle(S.materialYou, settings.dynamicColor) { v -> store.updateSettings { it.copy(dynamicColor = v) } }
                Text(S.materialYouSub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            var shortcuts by remember { mutableStateOf(dev.mainstein.biblowl.widget.HomeScreen.shortcutsOn(host)) }
            Spacer(Modifier.height(4.dp))
            Toggle(S.recentShortcuts, shortcuts) { v -> shortcuts = v; dev.mainstein.biblowl.widget.HomeScreen.setShortcutsOn(host, v) }
            Text(S.recentShortcutsSub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section(S.language) {
            // Each language is written in its own language, so it can be found from any of them.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to S.languageSystem, "tr" to "Türkçe", "en" to "English", "de" to "Deutsch", "fr" to "Français").forEach { (k, l) ->
                    FilterChip(settings.language == k, { store.updateSettings { it.copy(language = k) } }, label = { Text(l) })
                }
            }
        }

        Section(S.readingSection) {
            Toggle(S.volumeKeys, settings.volumeKeys) { v -> store.updateSettings { it.copy(volumeKeys = v) } }
            Toggle(S.readOnly, settings.readOnly) { v -> store.updateSettings { it.copy(readOnly = v) } }
            Toggle(S.keepScreenOn, settings.keepScreenOn) { v -> store.updateSettings { it.copy(keepScreenOn = v) } }
            Text(S.tapZones, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton({ host.addFolder() }) { Text(S.addFolder) }
                if (folders.isNotEmpty()) OutlinedButton({ host.scanFolders() }) { Text(S.scanNow) }
            }
        }

        Section(S.about) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Biblowl", style = MaterialTheme.typography.titleLarge)
                    Text("${S.version} ${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(S.aboutText, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val links = androidx.compose.ui.platform.LocalUriHandler.current
            AboutRow(S.whatsNew) { showNews = true }
            AboutRow(S.checkUpdates, S.checkUpdatesSub) { links.openUri(Links.RELEASES) }
            AboutRow(S.reportProblem) { links.openUri(Links.ISSUES) }
            AboutRow(S.sourceCode) { links.openUri(Links.REPO) }
            AboutRow(S.licenses, S.licensesSub) { showLicenses = true }
        }
        WhatsNew.releases.firstOrNull()?.let { r -> if (showNews) WhatsNewDialog(r) { showNews = false } }
        if (showLicenses) LicensesDialog { showLicenses = false }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AboutRow(title: String, sub: String? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp)) {
        Text(title, fontSize = 15.sp)
        if (sub != null) Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    // One switch for a screen reader, named by its label, and the whole row answers a touch.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(value, role = Role.Switch, onValueChange = onChange).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Switch(value, null)
    }
}
