package dev.mainstein.biblowl.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.MainActivity
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Export
import dev.mainstein.biblowl.data.ShelfCollection
import dev.mainstein.biblowl.data.Store
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(host: MainActivity) {
    val app = App.get(host)
    val store = app.store
    val library by store.library.collectAsStateWithLifecycle()
    val settings by store.settings.collectAsStateWithLifecycle()
    val syncing by app.sync.running.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("all") }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sheetBook by remember { mutableStateOf<Book?>(null) }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val selecting = selected.isNotEmpty()
    var bulkMenu by remember { mutableStateOf<String?>(null) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    BackHandler(selecting) { selected = emptySet() }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }

    val books = remember(library) { library.books.filter { !it.deleted } }
    val collections = remember(library) { library.collections.filter { !it.deleted }.sortedBy { it.name.lowercase() } }
    val shown = remember(books, filter, query, settings.shelfSort) { books.filter { b ->
        when {
            filter == "all" -> true
            filter == "fav" -> b.favorite
            filter.startsWith("c:") -> filter.removePrefix("c:") in b.collections
            else -> b.status == filter
        }
    }.filter { b ->
        query.isBlank() || listOf(b.title, b.author, b.series).any { it.contains(query.trim(), ignoreCase = true) }
    }.let { list ->
        when (settings.shelfSort) {
            "title" -> list.sortedBy { it.title.lowercase() }
            "author" -> list.sortedWith(compareBy({ it.author.substringAfterLast(' ').lowercase() }, { it.series.lowercase() }, { it.seriesIndex ?: 0.0 }, { it.title.lowercase() }))
            "series" -> list.sortedWith(compareBy({ it.series.isBlank() }, { it.series.lowercase() }, { it.seriesIndex ?: 0.0 }, { it.title.lowercase() }))
            "added" -> list.sortedByDescending { it.addedAt }
            else -> list.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) }
        }
    } }
    val current = books.filter { it.status == Book.STATUS_READING }.maxByOrNull { it.lastReadAt }
    val grouped = settings.shelfSort == "author" || settings.shelfSort == "series"
    val grid = settings.shelfView == "grid"

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val localIds = remember(library) { store.localIds() }
    Box(Modifier.fillMaxSize()) {
      Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        LargeTopAppBar(
            title = { Text(if (selecting) S.selectedCount(selected.size) else S.library, maxLines = 1) },
            navigationIcon = { if (selecting) IconButton({ selected = emptySet() }) { Icon(Icons.Close, S.close) } },
            actions = {
              if (selecting) {
                val chosen = books.filter { it.id in selected }
                IconButton({ selected = if (selected.size == shown.size) emptySet() else shown.map { it.id }.toSet() }) { Icon(Icons.Check, S.selectAll) }
                IconButton({
                    val fav = !chosen.all { it.favorite }
                    chosen.forEach { b -> store.updateBook(b.id) { it.copy(favorite = fav) } }
                }) { Icon(if (chosen.all { it.favorite }) Icons.StarFilled else Icons.Star, S.favorites) }
                Box {
                    IconButton({ bulkMenu = "status" }) { Icon(Icons.Book, S.setStatus) }
                    DropdownMenu(bulkMenu == "status", { bulkMenu = null }) {
                        listOf(Book.STATUS_READING to S.reading, Book.STATUS_LATER to S.later, Book.STATUS_FINISHED to S.finished).forEach { (k, l) ->
                            DropdownMenuItem({ Text(l) }, {
                                chosen.forEach { b -> store.updateBook(b.id) { it.copy(status = k, finishedAt = if (k == Book.STATUS_FINISHED) Store.now() else it.finishedAt) } }
                                bulkMenu = null
                            })
                        }
                    }
                }
                if (collections.isNotEmpty()) Box {
                    IconButton({ bulkMenu = "collection" }) { Icon(Icons.Collection, S.addToCollection) }
                    DropdownMenu(bulkMenu == "collection", { bulkMenu = null }) {
                        collections.forEach { c ->
                            val all = chosen.all { c.id in it.collections }
                            DropdownMenuItem({ Text(c.name) }, {
                                chosen.forEach { b -> store.updateBook(b.id) { it.copy(collections = if (all) it.collections - c.id else it.collections + c.id) } }
                                bulkMenu = null
                            }, trailingIcon = { if (all) Icon(Icons.Check, null) })
                        }
                    }
                }
                IconButton({ confirmBulkDelete = true }) { Icon(Icons.Trash, S.remove) }
                if (selected.size == 1) IconButton({ sheetBook = chosen.firstOrNull(); selected = emptySet() }) { Icon(Icons.More, S.more) }
              } else {
                if (app.sync.enabled) {
                    Icon(if (syncing) Icons.Sync else Icons.Cloud, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                }
                IconButton({ searching = true }) { Icon(Icons.Search, S.search) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Sort, S.sortAndView) }
                    DropdownMenu(menu, { menu = false }) {
                        listOf("recent" to S.sortRecent, "title" to S.sortTitle, "author" to S.sortAuthor, "series" to S.sortSeries, "added" to S.sortAdded).forEach { (k, l) ->
                            DropdownMenuItem({ Text(l) }, { store.updateSettings { it.copy(shelfSort = k) }; menu = false },
                                trailingIcon = { if (settings.shelfSort == k) Icon(Icons.Check, null) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem({ Text(if (grid) S.viewList else S.viewGrid) }, {
                            store.updateSettings { it.copy(shelfView = if (grid) "list" else "grid") }; menu = false
                        }, leadingIcon = { Icon(if (grid) Icons.Rows else Icons.Grid, null) })
                    }
                }
              }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            scrollBehavior = scroll,
        )
        LazyVerticalGrid(
            columns = if (grid) GridCells.Adaptive(108.dp) else GridCells.Fixed(1),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp + LocalNavPad.current),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(if (grid) 18.dp else 4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    if (searching) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(S.searchLibrary) },
                                shape = RoundedCornerShape(14.dp))
                            IconButton({ searching = false; query = "" }) { Icon(Icons.Close, S.close) }
                        }
                    }
                    if (current != null && !searching && filter == "all") {
                        ContinueCard(current) { host.open(current.id) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                        val base = listOf("all" to S.all, Book.STATUS_READING to S.reading, Book.STATUS_LATER to S.later, Book.STATUS_FINISHED to S.finished, "fav" to S.favorites)
                        items(base + collections.map { "c:${it.id}" to it.name }) { (k, l) ->
                            FilterChip(filter == k, { filter = k }, label = { Text(l) })
                        }
                    }
                }
            }
            if (books.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyShelf(host) }
            } else if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(S.nothingHere, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                }
            }
            var lastGroup: String? = null
            for (b in shown) {
                if (grouped) {
                    val g = if (settings.shelfSort == "author") b.author.ifBlank { S.unknownAuthor } else b.series.ifBlank { S.noSeries }
                    if (g != lastGroup) {
                        lastGroup = g
                        item(key = "g:$g", span = { GridItemSpan(maxLineSpan) }) {
                            Text(g, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
                item(key = b.id) {
                    val local = b.id in localIds
                    val open = { if (selecting) toggle(b.id) else host.open(b.id) }
                    if (grid) BookTile(b, local, b.id in selected, open, { toggle(b.id) })
                    else BookRow(b, local, b.id in selected, open, { toggle(b.id) }, { sheetBook = b })
                }
            }
        }
      }
        if (!selecting) AddMenu(adding, { adding = it }, host)
        if (confirmBulkDelete) AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = { Text(S.removeBooksQ(selected.size)) },
            text = { Text(if (app.sync.enabled) S.removeBookSyncNote else S.removeBookNote) },
            confirmButton = { TextButton({ selected.forEach { store.deleteBook(it) }; selected = emptySet(); confirmBulkDelete = false }) { Text(S.remove) } },
            dismissButton = { TextButton({ confirmBulkDelete = false }) { Text(S.cancel) } },
        )
    }

    sheetBook?.let { b -> BookSheet(host, library.books.firstOrNull { it.id == b.id } ?: b, collections) { sheetBook = null } }
}

@Composable
private fun EmptyShelf(host: MainActivity) {
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(Modifier.size(84.dp))
        Spacer(Modifier.height(20.dp))
        Text(S.emptyTitle, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(S.emptySub, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        androidx.compose.material3.Button({ host.addFiles() }) { Icon(Icons.Plus, null); Spacer(Modifier.width(8.dp)); Text(S.addFiles) }
    }
}

@Composable
fun Cover(book: Book, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val file = App.get(ctx).store.coverFile(book.id)
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (file.exists()) {
            AsyncImage(
                remember(book.id, book.updatedAt) { ImageRequest.Builder(ctx).data(file).memoryCacheKey(book.id + file.lastModified()).size(480).build() },
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(book.title, Modifier.padding(8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(b: Book, local: Boolean, picked: Boolean, onOpen: () -> Unit, onLong: () -> Unit) {
    val scale by androidx.compose.animation.core.animateFloatAsState(if (picked) 0.92f else 1f, label = "pick")
    Column(Modifier.combinedClickable(onClick = onOpen, onLongClick = onLong)) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            Cover(b, Modifier.fillMaxWidth().aspectRatio(2f / 3f).border(if (picked) 3.dp else 1.dp,
                if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)))
            if (!local) Badge(if (b.driveFile != null) Icons.CloudDown else Icons.File, Modifier.align(Alignment.TopEnd).padding(6.dp))
            if (b.favorite) Badge(Icons.StarFilled, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (picked) Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                Icon(Icons.Check, null, Modifier.padding(4.dp).size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(b.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
        Spacer(Modifier.height(3.dp))
        ProgressLine(b)
    }
}

/** Under each book: a check when finished, a thin bar with the percentage while reading, otherwise the status. */
@Composable
private fun ProgressLine(b: Book, extra: String? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            b.status == Book.STATUS_FINISHED -> {
                Icon(Icons.Check, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                Text(S.finished, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            b.progress > 0 -> {
                LinearProgressIndicator({ b.progress.toFloat() }, Modifier.weight(1f, fill = extra == null).let { if (extra != null) it.width(64.dp) else it }
                    .height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {})
                Spacer(Modifier.width(6.dp))
                Text(progressLabel(b), fontSize = 11.sp, color = muted, maxLines = 1)
            }
            else -> Text(progressLabel(b), fontSize = 11.sp, color = muted, maxLines = 1)
        }
        if (extra != null) Text(" · $extra", fontSize = 11.sp, color = muted, maxLines = 1)
    }
}

@Composable
private fun Badge(icon: ImageVector, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), modifier = modifier) {
        Icon(icon, null, Modifier.padding(4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(b: Book, local: Boolean, picked: Boolean, onOpen: () -> Unit, onLong: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (picked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
        .combinedClickable(onClick = onOpen, onLongClick = onLong).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(b, Modifier.width(48.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(b.author, b.series.takeIf { it.isNotBlank() }?.let { s -> b.seriesIndex?.let { "$s #${fmt(it)}" } ?: s }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            ProgressLine(b, b.format.uppercase())
        }
        if (!local) Icon(if (b.driveFile != null) Icons.CloudDown else Icons.File, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
        IconButton(onMore) { Icon(Icons.More, S.more) }
    }
}

@Composable
private fun ContinueCard(b: Book, onOpen: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).clickable(onClick = onOpen)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(b, Modifier.width(56.dp).aspectRatio(2f / 3f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(S.continueReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(b.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = Display), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (b.author.isNotBlank()) Text(b.author, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator({ b.progress.toFloat() }, Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {})
            }
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Play, S.read, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

fun progressLabel(b: Book) = when {
    b.status == Book.STATUS_FINISHED -> S.finished
    b.progress > 0 -> S.percent((b.progress * 100).toInt().coerceAtLeast(1))
    b.status == Book.STATUS_LATER -> S.later
    else -> S.new
}

private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

@Composable
fun SheetAction(icon: ImageVector, title: String, sub: String? = null, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.primary else tint)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, color = tint, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookSheet(host: MainActivity, b: Book, collections: List<ShelfCollection>, onDismiss: () -> Unit) {
    val app = App.get(host)
    val store = app.store
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var newCollection by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val local = store.bookFile(b.id) != null
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(b, Modifier.width(64.dp).aspectRatio(2f / 3f))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (b.author.isNotBlank()) Text(b.author, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(listOf(b.format.uppercase(), sizeLabel(b.size), b.series.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · "),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ store.updateBook(b.id) { it.copy(favorite = !it.favorite) } }) {
                    Icon(if (b.favorite) Icons.StarFilled else Icons.Star, S.favorite, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(S.status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(listOf(Book.STATUS_NEW to S.new, Book.STATUS_READING to S.reading, Book.STATUS_LATER to S.later, Book.STATUS_FINISHED to S.finished)) { (k, l) ->
                    FilterChip(b.status == k, {
                        store.updateBook(b.id) { it.copy(status = k, finishedAt = if (k == Book.STATUS_FINISHED) Store.now() else it.finishedAt) }
                    }, label = { Text(l) })
                }
            }
            Text(S.collections, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(collections) { c ->
                    FilterChip(c.id in b.collections, {
                        store.updateBook(b.id) { it.copy(collections = if (c.id in it.collections) it.collections - c.id else it.collections + c.id) }
                    }, label = { Text(c.name) })
                }
                item { FilterChip(false, { newCollection = "" }, label = { Text(S.newCollection) }, leadingIcon = { Icon(Icons.Plus, null, Modifier.size(16.dp)) }) }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            if (local || b.driveFile != null) SheetAction(Icons.Book, if (local) S.read else S.downloadAndRead) { onDismiss(); host.open(b.id) }
            else SheetAction(Icons.File, S.addFileAgain, S.fileMissing) { onDismiss(); host.addFiles() }
            if (!local && b.driveFile != null) SheetAction(Icons.CloudDown, if (downloading) S.downloading else S.download) {
                if (!downloading) {
                    downloading = true
                    scope.launch {
                        runCatching { app.sync.download(b) }
                            .onSuccess { host.messages.tryEmit(S.downloaded) }
                            .onFailure { host.messages.tryEmit(S.downloadFailed + " " + dev.mainstein.biblowl.sync.Errors.explain(it)) }
                        downloading = false
                    }
                }
            }
            SheetAction(Icons.Note, S.exportNotes, S.exportNotesSub) {
                val state = store.state(b.id).value
                Export.shareFile(host, "${b.title} - notes.md", "text/markdown") { it.writeText(Export.markdown(b, state, S)) }
            }
            SheetAction(Icons.File, S.exportNotesText) {
                val state = store.state(b.id).value
                Export.shareFile(host, "${b.title} - notes.txt", "text/plain") { it.writeText(Export.plain(b, state, S)) }
            }
            SheetAction(Icons.Trash, S.removeBook, tint = MaterialTheme.colorScheme.error) { confirmDelete = true }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(S.removeBookQ) },
        text = { Text(if (app.sync.enabled) S.removeBookSyncNote else S.removeBookNote) },
        confirmButton = { TextButton({ store.deleteBook(b.id); confirmDelete = false; onDismiss() }) { Text(S.remove) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(S.cancel) } },
    )
    newCollection?.let { name ->
        AlertDialog(
            onDismissRequest = { newCollection = null },
            title = { Text(S.newCollection) },
            text = { OutlinedTextField(name, { newCollection = it }, singleLine = true, placeholder = { Text(S.collectionName) }) },
            confirmButton = {
                TextButton({
                    val n = name.trim()
                    if (n.isNotEmpty()) {
                        val c = ShelfCollection(UUID.randomUUID().toString().take(8), n, Store.now())
                        store.putCollection(c)
                        store.updateBook(b.id) { it.copy(collections = it.collections + c.id) }
                    }
                    newCollection = null
                }) { Text(S.create) }
            },
            dismissButton = { TextButton({ newCollection = null }) { Text(S.cancel) } },
        )
    }
}

private fun sizeLabel(bytes: Long) = when {
    bytes <= 0 -> null
    bytes < 1_000_000 -> "${bytes / 1000} KB"
    else -> "%.1f MB".format(bytes / 1_000_000.0)
}


/** The add button grows into a small card with the two ways to add books. */
@Composable
private fun BoxScope.AddMenu(open: Boolean, setOpen: (Boolean) -> Unit, host: MainActivity) {
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (open) 0.32f else 0f, label = "scrim")
    if (open || scrim > 0f) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim))
                .clickable(interactionSource = null, indication = null, onClickLabel = S.close) { setOpen(false) }
                .semantics { contentDescription = S.close },
        )
    }
    if (open) androidx.activity.compose.BackHandler { setOpen(false) }
    val corner by androidx.compose.animation.core.animateDpAsState(if (open) 28.dp else 18.dp, label = "corner")
    Surface(
        modifier = Modifier.align(Alignment.BottomEnd).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 20.dp + LocalNavPad.current),
        shape = RoundedCornerShape(corner),
        color = if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary,
        shadowElevation = 8.dp,
    ) {
        androidx.compose.animation.AnimatedContent(
            open,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, 90)) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)))
                    .using(androidx.compose.animation.SizeTransform(clip = true))
            },
            contentAlignment = Alignment.BottomEnd,
            label = "add",
        ) { expanded ->
            if (!expanded) {
                Box(Modifier.size(56.dp).clickable { setOpen(true) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Plus, S.addBooks, tint = MaterialTheme.colorScheme.onPrimary)
                }
            } else {
                Column(Modifier.width(300.dp).padding(horizontal = 16.dp, vertical = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(S.addBooks, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        IconButton({ setOpen(false) }) { Icon(Icons.Close, S.close) }
                    }
                    Text(S.addHint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    SheetAction(Icons.File, S.addFiles, S.addFilesSub) { setOpen(false); host.addFiles() }
                    SheetAction(Icons.Folder, S.addFolder, S.addFolderSub) { setOpen(false); host.addFolder() }
                }
            }
        }
    }
}
