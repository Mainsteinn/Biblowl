package dev.mainstein.openshelf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.Identity
import dev.mainstein.openshelf.reader.ReaderActivity
import dev.mainstein.openshelf.sync.DriveAuth
import dev.mainstein.openshelf.sync.Sync
import dev.mainstein.openshelf.ui.CatalogScreen
import dev.mainstein.openshelf.ui.Icons
import dev.mainstein.openshelf.ui.LibraryScreen
import dev.mainstein.openshelf.ui.SettingsScreen
import dev.mainstein.openshelf.ui.ShelfTheme
import dev.mainstein.openshelf.ui.StatsScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** One-line messages for the snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val app get() = App.get(this)

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> importAll(uris) }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            Folders.add(this, uri)
            scanFolders()
        }
    }
    private val signIn = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        lifecycleScope.launch {
            runCatching {
                val r = Identity.getAuthorizationClient(this@MainActivity).getAuthorizationResultFromIntent(res.data)
                if (r.accessToken != null) connected()
            }.onFailure { messages.tryEmit(S.signInFailed) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(settings.language) { if (Lang.apply(settings.language)) recreate() }
            ShelfTheme(settings.appTheme) { Home() }
        }
        if (app.sync.enabled) Sync.schedule(this, 2)
        scanFolders(quiet = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(intent.parcelable(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.parcelables(Intent.EXTRA_STREAM)
            else -> emptyList()
        }.filter { u ->
            // Only documents handed over by other apps; never our own private files.
            u.scheme == "content" && !u.authority.equals("$packageName.files", ignoreCase = true)
        }
        if (uris.isNotEmpty()) importAll(uris, openSingle = uris.size == 1)
    }

    fun addFiles() = pickFiles.launch(dev.mainstein.openshelf.data.Importer.MIME_TYPES)
    fun addFolder() = pickFolder.launch(null)

    fun importAll(uris: List<Uri>, openSingle: Boolean = false) {
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            var ok = 0
            var last: String? = null
            for (u in uris) {
                messages.tryEmit(S.importing(ok + 1, uris.size))
                runCatching { app.importer.import(u) }
                    .onSuccess { ok++; last = it.id }
                    .onFailure { messages.tryEmit(S.importFailed(it.message ?: "")) }
            }
            if (ok > 0) messages.tryEmit(S.imported(ok))
            if (openSingle && ok == 1) last?.let { open(it) }
        }
    }

    fun scanFolders(quiet: Boolean = false) {
        lifecycleScope.launch {
            val n = Folders.scan(this@MainActivity) { if (!quiet) messages.tryEmit(it) }
            if (n > 0 || !quiet) messages.tryEmit(S.imported(n))
        }
    }

    fun open(bookId: String) = startActivity(Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK, bookId))

    fun connectDrive() {
        lifecycleScope.launch {
            runCatching { DriveAuth.authorize(this@MainActivity) }
                .onSuccess { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) signIn.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    else connected()
                }
                .onFailure { messages.tryEmit(S.signInFailed + " " + (it.message ?: "")) }
        }
    }

    private suspend fun connected() {
        runCatching { app.sync.connect() }
            .onSuccess {
                Sync.schedulePeriodic(this)
                messages.tryEmit(S.syncing)
                app.sync.run().onFailure { e -> messages.tryEmit(S.syncFailed(e.message ?: "")) }
            }
            .onFailure { messages.tryEmit(S.syncFailed(it.message ?: "")) }
    }

    fun syncNow() = lifecycleScope.launch {
        app.sync.run().onSuccess { messages.tryEmit(S.synced) }.onFailure { messages.tryEmit(S.syncFailed(it.message ?: "")) }
    }

    @Composable
    private fun Home() {
        var tab by rememberSaveable { mutableStateOf(0) }
        val snack = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { messages.collect { m -> scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } } }
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        val tabs = listOf(S.library to Icons.Shelf, S.catalog to Icons.Globe, S.stats to Icons.Chart, S.settings to Icons.Gear)
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                if (wide) NavigationRail(Modifier.safeDrawingPadding(), containerColor = MaterialTheme.colorScheme.background) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationRailItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, null) }, label = { Text(label) })
                    }
                }
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(snack) },
                ) { pad ->
                    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
                    val navPad = pad.calculateBottomPadding() + if (wide) 0.dp else 82.dp
                    Box(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding(), start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir))) {
                        androidx.compose.runtime.CompositionLocalProvider(dev.mainstein.openshelf.ui.LocalNavPad provides navPad) {
                            when (tab) {
                                0 -> LibraryScreen(this@MainActivity)
                                1 -> CatalogScreen(this@MainActivity)
                                2 -> StatsScreen()
                                else -> SettingsScreen(this@MainActivity)
                            }
                        }
                        if (!wide) dev.mainstein.openshelf.ui.FloatingNav(tabs, tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun Intent.parcelable(key: String): Uri? = getParcelableExtra(key)

@Suppress("DEPRECATION")
private fun Intent.parcelables(key: String): List<Uri> = getParcelableArrayListExtra<Uri>(key).orEmpty()
