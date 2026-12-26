package dev.mainstein.biblowl

import dev.mainstein.biblowl.ui.tabMotion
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.Identity
import dev.mainstein.biblowl.reader.ReaderActivity
import dev.mainstein.biblowl.sync.Errors
import dev.mainstein.biblowl.sync.DriveAuth
import dev.mainstein.biblowl.sync.Sync
import dev.mainstein.biblowl.ui.CatalogScreen
import dev.mainstein.biblowl.ui.Icons
import dev.mainstein.biblowl.ui.LibraryScreen
import dev.mainstein.biblowl.ui.SettingsScreen
import dev.mainstein.biblowl.ui.ShelfTheme
import dev.mainstein.biblowl.ui.WelcomeDialog
import dev.mainstein.biblowl.ui.WhatsNewDialog
import dev.mainstein.biblowl.data.WhatsNew
import dev.mainstein.biblowl.ui.StatsScreen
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
            }.onFailure { messages.tryEmit(S.signInFailed + ". " + Errors.explain(it)) }
        }
    }

    private val createBackupFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) dev.mainstein.biblowl.ui.Backups.save(this, uri)
    }
    private val openBackupFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) dev.mainstein.biblowl.ui.Backups.inspect(this, uri)
    }

    fun createBackup(withFiles: Boolean) {
        dev.mainstein.biblowl.ui.Backups.choose(this, withFiles)
        createBackupFile.launch(dev.mainstein.biblowl.ui.Backups.suggestedName())
    }

    fun pickBackup() = openBackupFile.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(settings.language) { if (Lang.apply(settings.language)) recreate() }
            ShelfTheme(settings.appTheme, settings.dynamicColor) { Home() }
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

    fun addFiles() = pickFiles.launch(dev.mainstein.biblowl.data.Importer.MIME_TYPES)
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
                    .onFailure { messages.tryEmit(S.importFailed(Errors.explainImport(it))) }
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

    fun open(bookId: String) {
        val b = app.store.book(bookId)
        // Restored from a backup without its file, and not on Drive either: there is nothing to open or download.
        if (b != null && b.driveFile == null && app.store.bookFile(bookId) == null) {
            messages.tryEmit(S.fileMissing)
            return
        }
        startActivity(Intent(this, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK, bookId))
    }

    fun connectDrive() {
        lifecycleScope.launch {
            runCatching { DriveAuth.authorize(this@MainActivity) }
                .onSuccess { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) signIn.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    else connected()
                }
                .onFailure { messages.tryEmit(S.signInFailed + ". " + Errors.explain(it)) }
        }
    }

    private suspend fun connected() {
        runCatching { app.sync.connect() }
            .onSuccess {
                Sync.schedulePeriodic(this)
                messages.tryEmit(S.syncing)
                app.sync.run().onFailure { e -> messages.tryEmit(S.syncFailed(Errors.explain(e))) }
            }
            .onFailure { messages.tryEmit(S.syncFailed(Errors.explain(it))) }
    }

    fun syncNow() = lifecycleScope.launch {
        app.sync.run().onSuccess { messages.tryEmit(S.synced) }.onFailure { messages.tryEmit(S.syncFailed(Errors.explain(it))) }
    }

    @Composable
    private fun Home() {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val snack = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { messages.collect { m -> scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } } }
        LaunchedEffect(Unit) {
            dev.mainstein.biblowl.ui.Backups.outcome.collect { m -> if (m != null) { dev.mainstein.biblowl.ui.Backups.outcome.value = null; messages.tryEmit(m) } }
        }
        dev.mainstein.biblowl.ui.BackupDialogs()
        val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
        val tabs = listOf(S.library to Icons.Shelf, S.catalog to Icons.Globe, S.stats to Icons.Chart, S.settings to Icons.Gear)
        val code = BuildConfig.VERSION_CODE
        var welcome by rememberSaveable { mutableStateOf(WhatsNew.firstStart(this@MainActivity) && app.store.books.isEmpty()) }
        var news by rememberSaveable { mutableStateOf(!welcome && WhatsNew.pending(this@MainActivity, code, app.store.books.isNotEmpty()) != null) }
        if (welcome) WelcomeDialog(onAdd = { addFiles() }) { welcome = false; WhatsNew.markSeen(this@MainActivity, code) }
        else if (news) WhatsNew.pending(this@MainActivity, code, true)?.let { r -> WhatsNewDialog(r) { news = false; WhatsNew.markSeen(this@MainActivity, code) } }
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
                        androidx.compose.runtime.CompositionLocalProvider(dev.mainstein.biblowl.ui.LocalNavPad provides navPad) {
                            androidx.compose.animation.AnimatedContent(tab, transitionSpec = { tabMotion() }, label = "tab") { shown ->
                                when (shown) {
                                    0 -> LibraryScreen(this@MainActivity)
                                    1 -> CatalogScreen(this@MainActivity)
                                    2 -> StatsScreen()
                                    else -> SettingsScreen(this@MainActivity)
                                }
                            }
                        }
                        if (!wide) dev.mainstein.biblowl.ui.FloatingNav(tabs, tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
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
