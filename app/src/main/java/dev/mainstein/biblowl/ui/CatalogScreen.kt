package dev.mainstein.biblowl.ui

import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.MainActivity
import dev.mainstein.biblowl.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.opds.OPDS1Parser
import org.readium.r2.opds.OPDS2Parser
import org.readium.r2.shared.opds.Feed
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.opds.images
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.getOrElse
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Free OPDS catalogs: browse, search and download books straight into the library. */
object Catalogs {
    class Entry(val name: String, val url: String, val search: String? = null)

    private const val GUTENBERG_SEARCH = "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}"

    val defaults = listOf(
        Entry("Project Gutenberg", "https://www.gutenberg.org/ebooks.opds/", GUTENBERG_SEARCH),
    )

    private fun hidden(c: android.content.Context) = c.getSharedPreferences("catalogs", 0).getStringSet("hidden", emptySet()).orEmpty()

    /** Built-in catalogs the person removed. */
    fun hiddenUrls(c: android.content.Context): Set<String> = hidden(c)

    /** Removes built-in catalogs, as a restored backup asks. */
    fun hide(c: android.content.Context, urls: Collection<String>) {
        val add = urls.filter { u -> defaults.any { it.url == u } }
        if (add.isEmpty()) return
        c.getSharedPreferences("catalogs", 0).edit { putStringSet("hidden", hidden(c) + add) }
    }

    /** Built-in catalogs the user has not removed, then their own. */
    fun visible(c: android.content.Context): List<Entry> = defaults.filterNot { it.url in hidden(c) } + custom(c)

    fun remove(c: android.content.Context, e: Entry) {
        if (defaults.any { it.url == e.url }) {
            val p = c.getSharedPreferences("catalogs", 0)
            p.edit().putStringSet("hidden", hidden(c) + e.url).apply()
        } else removeCustom(c, e.url)
    }

    fun custom(c: android.content.Context): List<Entry> = c.getSharedPreferences("catalogs", 0).getStringSet("urls", emptySet()).orEmpty()
        .map { s -> s.split('\u0001').let { p -> Entry(p[0], p.getOrElse(1) { p[0] }) } }.sortedBy { it.name }

    fun addCustom(c: android.content.Context, name: String, url: String) {
        val p = c.getSharedPreferences("catalogs", 0)
        if (defaults.any { it.url == url }) { p.edit().putStringSet("hidden", hidden(c) - url).apply(); return }
        p.edit().putStringSet("urls", p.getStringSet("urls", emptySet()).orEmpty() + "$name\u0001$url").apply()
    }

    fun removeCustom(c: android.content.Context, url: String) {
        val p = c.getSharedPreferences("catalogs", 0)
        p.edit().putStringSet("urls", p.getStringSet("urls", emptySet()).orEmpty().filterNot { it.endsWith("\u0001$url") }.toSet()).apply()
    }

    suspend fun load(url: String): Feed = withContext(Dispatchers.IO) {
        val bytes = fetch(url)
        val abs = AbsoluteUrl(url) ?: error("Bad address")
        val text = String(bytes, 0, minOf(bytes.size, 200)).trimStart()
        if (text.startsWith("{")) OPDS2Parser.parse(bytes, abs).feed ?: error(S.notACatalog)
        else OPDS1Parser.parse(bytes, abs).feed ?: error(S.notACatalog)
    }

    suspend fun searchTemplate(feed: Feed): String? = OPDS1Parser.retrieveOpenSearchTemplate(feed).getOrElse { null }

    fun fetch(url: String): ByteArray = java.io.ByteArrayOutputStream().also { fetchTo(url, it, 16L * 1024 * 1024) }.toByteArray()

    /** Downloads over HTTPS only, following up to five redirects, and stops past [max] bytes. */
    fun fetchTo(url: String, out: java.io.OutputStream, max: Long) {
        var u = url
        repeat(5) {
            if (!u.startsWith("https://")) error("Only secure (https) addresses are supported")
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 20_000; readTimeout = 60_000
                setRequestProperty("User-Agent", "Biblowl/1.0 (Android e-book reader)")
                setRequestProperty("Accept", "application/atom+xml, application/opds+json, application/json, */*")
            }
            when (c.responseCode) {
                in 300..399 -> { u = URL(URL(u), c.getHeaderField("Location")).toString(); c.disconnect() }
                in 200..299 -> {
                    c.inputStream.use { inp ->
                        val buf = ByteArray(64 * 1024)
                        var n = 0L
                        while (true) {
                            val r = inp.read(buf)
                            if (r < 0) break
                            n += r
                            if (n > max) error("File is too large")
                            out.write(buf, 0, r)
                        }
                    }
                    return
                }
                401, 402, 403 -> error(S.catalogLocked)
                404, 410 -> error(S.catalogMissing)
                in 500..599 -> error(S.catalogServer)
                else -> error("${S.loadFailed} (HTTP ${c.responseCode})")
            }
        }
        error("Too many redirects")
    }

    fun acquisition(p: Publication): Link? {
        val links = p.links.filter { l -> l.rels.any { it.startsWith("http://opds-spec.org/acquisition") } }
        val order = listOf("application/epub+zip", "application/x-mobipocket-ebook", "application/x-fictionbook+xml", "application/pdf", "text/plain")
        return order.firstNotNullOfOrNull { t -> links.firstOrNull { it.mediaType?.toString()?.startsWith(t) == true && it.href.toString().contains("noimages").not() } }
            ?: links.firstOrNull { it.mediaType?.toString()?.startsWith("application/epub+zip") == true } ?: links.firstOrNull()
    }

    fun extFor(link: Link) = when {
        link.mediaType?.toString()?.startsWith("application/epub") == true -> "epub"
        link.mediaType?.toString()?.contains("mobipocket") == true -> "mobi"
        link.mediaType?.toString()?.contains("fictionbook") == true -> "fb2"
        link.mediaType?.toString()?.startsWith("application/pdf") == true -> "pdf"
        link.mediaType?.toString()?.startsWith("text/plain") == true -> "txt"
        else -> link.href.toString().substringBefore('?').substringAfterLast('.', "epub").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "epub" }
    }
}

@Composable
fun CatalogScreen(host: MainActivity) {
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<String>() }
    var feed by remember { mutableStateOf<Feed?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var template by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(Catalogs.visible(host)) }
    var removing by remember { mutableStateOf<Catalogs.Entry?>(null) }
    val downloading = remember { mutableStateListOf<String>() }

    fun go(url: String, push: Boolean = true) {
        if (push) stack += url
        loading = true; error = null
        scope.launch {
            runCatching { Catalogs.load(url) }
                .onSuccess { f ->
                    feed = f
                    val known = (Catalogs.defaults.firstOrNull { url.startsWith(it.url) }?.search)
                    template = known ?: runCatching { Catalogs.searchTemplate(f) }.getOrNull() ?: template
                }
                // Only the catalog's own explanations are shown; parser messages are not for readers.
                .onFailure { error = it.message?.takeIf { m -> m == S.catalogLocked || m == S.catalogMissing || m == S.catalogServer } ?: S.loadFailed }
            loading = false
        }
    }
    BackHandler(stack.isNotEmpty()) {
        stack.removeAt(stack.lastIndex)
        if (stack.isEmpty()) { feed = null; template = null } else go(stack.last(), push = false)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (stack.isNotEmpty()) IconButton({
                stack.removeAt(stack.lastIndex)
                if (stack.isEmpty()) { feed = null; template = null } else go(stack.last(), push = false)
            }) { Icon(Icons.Back, S.back) } else Spacer(Modifier.width(12.dp))
            Text(feed?.title?.takeIf { stack.isNotEmpty() } ?: S.catalog, style = MaterialTheme.typography.headlineMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (stack.isEmpty()) IconButton({ adding = true }) { Icon(Icons.Plus, S.addCatalog) }
        }
        if (stack.isNotEmpty() && template != null) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
                placeholder = { Text(S.searchCatalog) }, shape = RoundedCornerShape(14.dp),
                trailingIcon = {
                    IconButton({ if (query.isNotBlank()) go(template!!.replace("{searchTerms}", URLEncoder.encode(query.trim(), "UTF-8"))) }) { Icon(Icons.Search, S.search) }
                })
        }
        Box(Modifier.fillMaxSize()) {
            if (stack.isEmpty()) {
                LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalNavPad.current)) {
                    item { Text(S.catalogIntro, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp)) }
                    items(custom, key = { it.url }) { e ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { go(e.url) }.padding(vertical = 14.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Globe, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium)
                                Text(e.url.removePrefix("https://"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ removing = e }) { Icon(Icons.Trash, S.remove) }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            } else feed?.let { f ->
                val base = AbsoluteUrl(stack.last())
                LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + LocalNavPad.current)) {
                    val nav = f.navigation + f.groups.flatMap { it.navigation }
                    items(nav) { l ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { go(l.url(base).toString()) }.padding(vertical = 14.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(l.title ?: l.href.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val pubs = f.publications + f.groups.flatMap { it.publications }
                    items(pubs) { p ->
                        val acq = Catalogs.acquisition(p)
                        val key = acq?.url(base)?.toString().orEmpty()
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val thumb = p.images.lastOrNull()?.url(base)?.toString()
                            Box(Modifier.width(52.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                                if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.metadata.title ?: "", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(p.metadata.authors.joinToString(", ") { it.name }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            if (acq != null) {
                                if (key in downloading) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
                                else IconButton({
                                    downloading += key
                                    scope.launch {
                                        runCatching {
                                            val title = p.metadata.title ?: "book"
                                            val file = File(host.cacheDir, "opds-" + System.nanoTime())
                                            withContext(Dispatchers.IO) { file.outputStream().use { Catalogs.fetchTo(key, it, 1024L * 1024 * 1024) } }
                                            try { App.get(host).importer.importFile(file, "$title.${Catalogs.extFor(acq)}", source = f.title) } finally { file.delete() }
                                        }.onSuccess { host.messages.tryEmit(S.addedToLibrary(it.title)) }
                                            .onFailure { host.messages.tryEmit(S.importFailed(dev.mainstein.biblowl.sync.Errors.explainImport(it))) }
                                        downloading -= key
                                    }
                                }) { Icon(Icons.Download, S.download, tint = MaterialTheme.colorScheme.primary) }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    f.links.firstOrNull { "next" in it.rels }?.let { next ->
                        item { TextButton({ go(next.url(base).toString(), push = false); stack[stack.lastIndex] = next.url(base).toString() }) { Text(S.nextPage) } }
                    }
                    if (nav.isEmpty() && pubs.isEmpty()) item { Text(S.nothingHere, Modifier.padding(16.dp)) }
                }
            }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp)) }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(S.addCatalog) },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text(S.catalogName) }, singleLine = true)
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(url, { url = it }, label = { Text(S.catalogUrl) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    if (url.startsWith("http")) { Catalogs.addCustom(host, name.ifBlank { url }, url.trim()); custom = Catalogs.visible(host) }
                    adding = false
                }) { Text(S.add) }
            },
            dismissButton = { TextButton({ adding = false }) { Text(S.cancel) } },
        )
    }
    removing?.let { e ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(S.removeCatalogQ) },
            text = { Text(S.removeCatalogNote(e.name)) },
            confirmButton = { TextButton({ Catalogs.remove(host, e); custom = Catalogs.visible(host); removing = null }) { Text(S.remove) } },
            dismissButton = { TextButton({ removing = null }) { Text(S.cancel) } },
        )
    }
}
