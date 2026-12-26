package dev.mainstein.biblowl.reader

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Annotation
import dev.mainstein.biblowl.data.Export
import dev.mainstein.biblowl.data.ReaderSettings
import dev.mainstein.biblowl.ui.Display
import dev.mainstein.biblowl.ui.Icons
import kotlinx.coroutines.delay

@Composable
fun ReaderOverlay(a: ReaderActivity) {
    val ui = a.ui
    val settings by a.store.settings.collectAsState()
    val dark = settings.theme == "dark" || settings.theme == "oled"

    Box(Modifier.fillMaxSize()) {
        val ctl = a.paged
        if (ctl != null && !ui.loading) {
            PageView(ctl, settings.scroll, dark) { x, w -> a.tap(x, w) }
        }
        if (ui.loading || ui.status != null) {
            Box(Modifier.fillMaxSize().background(Color(a.themeBackground(settings.theme))), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (ui.loading && ui.status != S.openFailed && ui.status != S.downloadFailed) CircularProgressIndicator()
                    ui.status?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (ui.status == S.openFailed || ui.status == S.downloadFailed) TextButton({ a.finish() }) { Text(S.back) }
                }
            }
        }

        if (!ui.loading && !ui.chrome) BrightnessEdge(a, settings)

        if (!ui.loading && !ui.chrome && !ui.ttsActive && !ui.autoScroll && ui.locator != null) {
            val ink = if (dark) Color(0x99E6ECF3) else Color(0x9914202E)
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val left = a.chapterPagesLeft()
                Text(
                    when (left) { null -> ""; 0 -> S.lastPageOfChapter; else -> S.pagesLeftInChapter(left) },
                    Modifier.weight(1f), fontSize = 11.sp, color = ink, maxLines = 1,
                )
                Text(S.percent((a.progressOf(ui.locator) * 100).toInt()), fontSize = 11.sp, color = ink)
            }
        }

        ui.back?.let {
            Surface(
                Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 12.dp, bottom = if (ui.chrome) 168.dp else 28.dp),
                shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, shadowElevation = 6.dp,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ a.returnBack() }) {
                        Icon(Icons.Back, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(S.returnBack)
                    }
                    IconButton({ ui.back = null }) { Icon(Icons.Close, S.close, Modifier.size(16.dp)) }
                }
            }
        }

        ui.brightnessHint?.let { v ->
            Surface(Modifier.align(Alignment.Center), shape = RoundedCornerShape(20.dp), color = Color(0xCC14202E)) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Sun, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (v < 0) S.auto else "${(v * 100).toInt()}", color = Color.White)
                }
            }
        }

        AnimatedVisibility(ui.chrome, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            TopBar(a)
        }
        AnimatedVisibility(ui.chrome, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            BottomBar(a)
        }

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) {
            if (ui.ttsActive && !ui.chrome) TtsBar(a, settings)
            if (ui.autoScroll && !ui.chrome) AutoScrollBar(a, settings)
        }

        ui.remote?.let { p ->
            Surface(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp),
                shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, shadowElevation = 6.dp,
            ) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(S.remotePosition((p.progress * 100).toInt()), Modifier.weight(1f, false), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ a.jumpToRemote() }) { Text(S.jump) }
                    IconButton({ ui.remote = null }) { Icon(Icons.Close, S.close, Modifier.size(18.dp)) }
                }
            }
        }

        ui.message?.let { m ->
            LaunchedEffect(m) {
                delay(2200)
                ui.message = null
            }
            Surface(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
                shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.inverseSurface,
            ) { Text(m, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.inverseOnSurface) }
        }
    }

    when (ui.panel) {
        Panel.Contents -> ContentsSheet(a)
        Panel.Display -> DisplaySheet(a, settings)
        Panel.Search -> SearchSheet(a)
        Panel.None -> Unit
    }
    ui.editing?.let { if (settings.readOnly) ui.editing = null else AnnotationSheet(a, it) }
}

@Composable
private fun BrightnessEdge(a: ReaderActivity, settings: ReaderSettings) {
    val ui = a.ui
    var start by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxHeight().width(22.dp)
            .pointerTap { a.tap(0f, 1f) }
            .pointerDrag(
                onStart = {
                    start = if (settings.brightness < 0) 0.5f else settings.brightness
                    ui.brightnessHint = start
                },
                onDrag = { dy, h ->
                    start = (start - dy / h).coerceIn(0f, 1f)
                    ui.brightnessHint = start
                },
                onEnd = {
                    val v = start
                    a.updateSettings { it.copy(brightness = v) }
                    ui.brightnessHint = null
                },
            ),
    )
}

private fun Modifier.pointerTap(onTap: () -> Unit) = pointerInput("tap") { detectTapGestures { onTap() } }

private fun Modifier.pointerDrag(onStart: () -> Unit, onDrag: (Float, Float) -> Unit, onEnd: () -> Unit) =
    pointerInput("drag") {
        detectVerticalDragGestures(
            onDragStart = { onStart() },
            onDragEnd = onEnd,
            onDragCancel = onEnd,
        ) { change, dy ->
            change.consume()
            onDrag(dy, size.height.toFloat())
        }
    }

@Composable
private fun TopBar(a: ReaderActivity) {
    val ui = a.ui
    var menu by remember { mutableStateOf(false) }
    val marked = remember(ui.locator, a.store.state(a.book.id).collectAsState().value) { a.currentBookmark() != null }
    Surface(tonalElevation = 3.dp, shadowElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ a.finish() }) { Icon(Icons.Back, S.back) }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(a.book.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                val chapter = ui.locator?.title.orEmpty()
                if (chapter.isNotBlank()) {
                    Text(chapter, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!a.settings.readOnly) {
                IconButton({ a.toggleBookmark() }) {
                    Icon(if (marked) Icons.BookmarkFilled else Icons.Bookmark, S.bookmark, tint = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.More, S.more) }
                DropdownMenu(menu, { menu = false }) {
                    if (a.canListen) {
                        DropdownMenuItem({ Text(S.listen) }, { menu = false; a.startTts() }, leadingIcon = { Icon(Icons.Speaker, null) })
                    }
                    DropdownMenuItem({ Text(S.autoScroll) }, { menu = false; a.startAutoScroll() }, leadingIcon = { Icon(Icons.Scroll, null) })
                    DropdownMenuItem(
                        { Text(S.exportNotes) },
                        {
                            menu = false
                            val st = a.store.state(a.book.id).value
                            Export.shareFile(a, "${a.book.title} - notes.md", "text/markdown") { it.writeText(Export.markdown(a.book, st, S)) }
                        },
                        leadingIcon = { Icon(Icons.Note, null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBar(a: ReaderActivity) {
    val ui = a.ui
    var dragging by remember { mutableStateOf<Float?>(null) }
    Surface(tonalElevation = 3.dp, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    dragging?.let { S.percent((it * 100).toInt()) } ?: a.pageLabel(),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.hasChapters) IconButton({ a.chapter(-1) }) { Icon(Icons.SkipPrev, S.previousChapter, Modifier.size(22.dp)) }
                ThinSlider(
                    value = dragging ?: a.progressOf(ui.locator).toFloat(),
                    onValueChange = { dragging = it },
                    modifier = Modifier.weight(1f),
                    onValueChangeFinished = { dragging?.let { a.goToProgress(it.toDouble()) }; dragging = null },
                )
                if (a.hasChapters) IconButton({ a.chapter(1) }) { Icon(Icons.SkipNext, S.nextChapter, Modifier.size(22.dp)) }
            }
            Row(Modifier.fillMaxWidth()) {
                BarButton(Icons.Toc, S.contents, Modifier.weight(1f)) { ui.panel = Panel.Contents }
                BarButton(Icons.Search, S.search, Modifier.weight(1f)) { ui.panel = Panel.Search }
                BarButton(Icons.TextSize, S.display, Modifier.weight(1f)) { ui.panel = Panel.Display }
            }
        }
    }
}

/** Slider with a slim track and a round thumb. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = androidx.compose.material3.SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
    )
    val state = remember(valueRange) { androidx.compose.material3.SliderState(value = value, trackRange = valueRange) }
    androidx.compose.runtime.SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state,
        onValueChange = { state.value = it; onValueChange(it) },
        modifier = modifier, onValueChangeFinished = onValueChangeFinished, colors = colors,
        thumb = { _ -> androidx.compose.foundation.layout.Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary)) },
        track = { st ->
            androidx.compose.material3.SliderDefaults.Track(
                sliderState = st, modifier = Modifier.height(4.dp), colors = colors,
                drawStopIndicator = null, thumbTrackGapSize = 0.dp,
            )
        },
    )
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun FloatingBar(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

private val rates = listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
private val sleepSteps = listOf(0, 15, 30, 45, 60)

@Composable
private fun TtsBar(a: ReaderActivity, s: ReaderSettings) {
    val ui = a.ui
    var sleepIndex by remember { mutableIntStateOf(0) }
    FloatingBar {
        IconButton({ a.ttsPrevious() }) { Icon(Icons.SkipPrev, S.previous) }
        IconButton({ a.ttsToggle() }) { Icon(if (ui.ttsPlaying) Icons.Pause else Icons.Play, if (ui.ttsPlaying) S.pause else S.play) }
        IconButton({ a.ttsNext() }) { Icon(Icons.SkipNext, S.next) }
        TextButton({
            val next = rates[(rates.indexOfFirst { it >= s.ttsRate - 0.01 } + 1).mod(rates.size)]
            a.updateSettings { it.copy(ttsRate = next) }
        }) { Text("${s.ttsRate}×".replace(".0×", "×")) }
        TextButton({
            sleepIndex = (sleepIndex + 1) % sleepSteps.size
            a.setSleep(sleepSteps[sleepIndex])
        }) {
            Icon(Icons.Timer, S.sleepTimer, Modifier.size(18.dp))
            if (ui.sleepUntil > 0) Text(" " + S.minutes(sleepSteps[sleepIndex]))
        }
        Spacer(Modifier.weight(1f))
        IconButton({ a.stopTts() }) { Icon(Icons.Close, S.close) }
    }
}

@Composable
private fun AutoScrollBar(a: ReaderActivity, s: ReaderSettings) {
    val ui = a.ui
    FloatingBar {
        IconButton({ ui.autoPaused = !ui.autoPaused }) { Icon(if (ui.autoPaused) Icons.Play else Icons.Pause, if (ui.autoPaused) S.play else S.pause) }
        Text(S.speed, style = MaterialTheme.typography.labelLarge)
        TextButton({ a.updateSettings { it.copy(autoScrollSpeed = (it.autoScrollSpeed - 1).coerceAtLeast(1)) } }) { Text("−", fontSize = 20.sp) }
        Text("${s.autoScrollSpeed}", fontWeight = FontWeight.SemiBold)
        TextButton({ a.updateSettings { it.copy(autoScrollSpeed = (it.autoScrollSpeed + 1).coerceAtMost(10)) } }) { Text("+", fontSize = 20.sp) }
        Spacer(Modifier.weight(1f))
        IconButton({ a.stopAutoScroll() }) { Icon(Icons.Close, S.close) }
    }
}

// ---------------------------------------------------------------- sheets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(a: ReaderActivity, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { a.ui.panel = Panel.None },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) { content() }
}

@Composable
private fun ContentsSheet(a: ReaderActivity) {
    val ui = a.ui
    var tab by remember { mutableIntStateOf(0) }
    val state by a.store.state(a.book.id).collectAsState()
    val marks = state.annotations.filter { !it.deleted }.sortedBy { it.progress }
    Sheet(a) {
        Column(Modifier.heightIn(max = 640.dp)) {
            PrimaryTabRow(tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text(S.contents) })
                Tab(tab == 1, { tab = 1 }, text = { Text(S.bookmarks) })
                Tab(tab == 2, { tab = 2 }, text = { Text(S.notes) })
            }
            when (tab) {
                0 -> {
                    val current = ui.locator
                    val index = ui.toc.indexOfLast { e -> e.locator != null && current != null && e.locator.href == current.href }
                    val list = rememberLazyListState((index - 2).coerceAtLeast(0))
                    if (ui.toc.isEmpty()) Empty(S.noContents)
                    LazyColumn(state = list) {
                        items(ui.toc.size) { i ->
                            val e = ui.toc[i]
                            Text(
                                e.title.ifBlank { "—" },
                                Modifier.fillMaxWidth().clickable(enabled = e.locator != null) { e.locator?.let { a.jump(it); a.hideChrome() } }
                                    .padding(start = (20 + e.depth * 16).dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                                fontWeight = if (i == index) FontWeight.Bold else if (e.depth == 0) FontWeight.Medium else FontWeight.Normal,
                                color = if (i == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                1 -> {
                    val bm = marks.filter { it.kind == Annotation.BOOKMARK }
                    if (bm.isEmpty()) Empty(S.noBookmarks)
                    LazyColumn { items(bm, key = { it.id }) { MarkRow(a, it) } }
                }
                else -> {
                    val notes = marks.filter { it.kind != Annotation.BOOKMARK }
                    if (notes.isEmpty()) Empty(S.noNotes)
                    LazyColumn { items(notes, key = { it.id }) { MarkRow(a, it) } }
                }
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MarkRow(a: ReaderActivity, m: Annotation) {
    Row(
        Modifier.fillMaxWidth().clickable {
            Marks.locator(m.locator)?.let { a.jump(it) }
            a.hideChrome()
        }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (m.kind != Annotation.BOOKMARK) {
            Box(Modifier.size(width = 4.dp, height = 40.dp).clip(RoundedCornerShape(2.dp)).background(Color(m.color)))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                m.chapter.ifBlank { S.percent((m.progress * 100).toInt()) },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (m.text.isNotBlank()) Text(m.text, maxLines = 3, overflow = TextOverflow.Ellipsis, fontStyle = FontStyle.Italic)
            if (m.note.isNotBlank()) Text(m.note, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
        }
        if (a.settings.readOnly) {
            Unit
        } else if (m.kind != Annotation.BOOKMARK) {
            IconButton({ a.ui.editing = m }) { Icon(Icons.Note, S.edit, Modifier.size(20.dp)) }
        } else {
            IconButton({ a.deleteAnnotation(m) }) { Icon(Icons.Trash, S.remove, Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun SearchSheet(a: ReaderActivity) {
    val ui = a.ui
    var q by remember { mutableStateOf(ui.query) }
    Sheet(a) {
        Column(Modifier.heightIn(max = 640.dp).padding(horizontal = 16.dp)) {
            OutlinedTextField(
                q, { q = it }, Modifier.fillMaxWidth(),
                placeholder = { Text(S.searchInBook) }, singleLine = true,
                leadingIcon = { Icon(Icons.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { a.search(q) }),
            )
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ui.searching) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                if (ui.query.isNotBlank() && !ui.searching) {
                    Text(S.results(ui.results.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val accent = MaterialTheme.colorScheme.primary
            LazyColumn {
                items(ui.results.size) { i ->
                    val h = ui.results[i]
                    Column(Modifier.fillMaxWidth().clickable { a.openHit(h) }.padding(vertical = 10.dp)) {
                        h.locator.title?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        Text(
                            buildAnnotatedString {
                                append("…" + h.before.takeLast(50).replace('\n', ' '))
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(h.match) }
                                append(h.after.take(60).replace('\n', ' ') + "…")
                            },
                            maxLines = 3,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun DisplaySheet(a: ReaderActivity, s: ReaderSettings) {
    val epub = a.format == "epub"
    val pages = a.format != "cbz"
    Sheet(a) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Label(S.readingTheme)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf("light" to S.themeLight, "sepia" to S.themeSepia, "dark" to S.themeDark, "oled" to S.themeBlack).forEach { (k, label) ->
                    val sel = s.theme == k
                    // One choice for a screen reader: the theme's name, and whether it is the one in use.
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp)).selectable(sel, role = Role.RadioButton) { a.updateSettings { it.copy(theme = k) } },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(a.themeBackground(k)))
                                .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                .clearAndSetSemantics {},
                            contentAlignment = Alignment.Center,
                        ) { Text("Aa", color = if (k == "light" || k == "sepia") Color(0xFF1E1B16) else Color(0xFFE9E1D3), fontWeight = FontWeight.SemiBold) }
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (epub) {
                Label(S.font)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "default" to S.fontOriginal, "literata" to "Literata", "serif" to S.fontSerif,
                        "sans" to S.fontSans, "dyslexic" to "OpenDyslexic", "accessible" to "AccessibleDfA",
                    ).forEach { (k, label) ->
                        FilterChip(s.font == k, { a.updateSettings { it.copy(font = k) } }, { Text(label) })
                    }
                }
                Stepper(S.textSize, "${(s.fontSize * 100).toInt()}%", { a.updateSettings { it.copy(fontSize = (it.fontSize - 0.1).coerceAtLeast(0.5)) } }) {
                    a.updateSettings { it.copy(fontSize = (it.fontSize + 0.1).coerceAtMost(3.0)) }
                }
                Stepper(S.lineSpacing, "%.1f".format(s.lineHeight), { a.updateSettings { it.copy(lineHeight = (it.lineHeight - 0.1).coerceAtLeast(1.0)) } }) {
                    a.updateSettings { it.copy(lineHeight = (it.lineHeight + 0.1).coerceAtMost(2.5)) }
                }
                Stepper(S.margins, "%.2f".format(s.margins), { a.updateSettings { it.copy(margins = (it.margins - 0.25).coerceAtLeast(0.0)) } }) {
                    a.updateSettings { it.copy(margins = (it.margins + 0.25).coerceAtMost(4.0)) }
                }
                Label(S.alignment)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.align != "justify", { a.updateSettings { it.copy(align = "start") } }, { Text(S.alignStart) })
                    FilterChip(s.align == "justify", { a.updateSettings { it.copy(align = "justify") } }, { Text(S.alignJustify) })
                }
            }
            if (pages) {
                Label(S.layout)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!s.scroll, { a.updateSettings { it.copy(scroll = false) } }, { Text(S.paginated) })
                    FilterChip(s.scroll, { a.updateSettings { it.copy(scroll = true) } }, { Text(S.scrolling) })
                }
            }
            if (epub) {
                Label(S.twoPages)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to S.auto, "on" to S.on, "off" to S.off).forEach { (k, label) ->
                        FilterChip(s.twoPages == k, { a.updateSettings { it.copy(twoPages = k) } }, { Text(label) })
                    }
                }
                SwitchRow(S.publisherStyles, s.publisherStyles) { v -> a.updateSettings { it.copy(publisherStyles = v) } }
                SwitchRow(S.hyphenation, s.hyphens) { v -> a.updateSettings { it.copy(hyphens = v) } }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SwitchRow(S.readOnly, s.readOnly) { v -> a.updateSettings { it.copy(readOnly = v) } }
            SwitchRow(S.systemBrightness, s.brightness < 0) { v -> a.updateSettings { it.copy(brightness = if (v) -1f else 0.5f) } }
            if (s.brightness >= 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Sun, null, Modifier.size(18.dp))
                    ThinSlider(s.brightness, { v -> a.updateSettings { it.copy(brightness = v) } }, Modifier.padding(start = 12.dp), valueRange = 0.01f..1f)
                }
            }
            Text(S.warmth, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Moon, null, Modifier.size(18.dp))
                ThinSlider(s.warmth, { v -> a.updateSettings { it.copy(warmth = v) } }, Modifier.padding(start = 12.dp))
            }
            Text(S.brightnessHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun Label(text: String) {
    Text(
        text, Modifier.padding(top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton(minus) { Text("−", fontSize = 20.sp) }
        Text(value, Modifier.width(56.dp), fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton(plus) { Text("+", fontSize = 20.sp) }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnotationSheet(a: ReaderActivity, m: Annotation) {
    var kind by remember(m.id) { mutableStateOf(m.kind) }
    var color by remember(m.id) { mutableIntStateOf(m.color) }
    var note by remember(m.id) { mutableStateOf(m.note) }
    fun save() {
        a.rememberColor(color)
        a.saveAnnotation(m.copy(kind = kind, color = color, note = note.trim()))
        a.ui.editing = null
    }
    ModalBottomSheet(onDismissRequest = { save() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            if (m.text.isNotBlank()) {
                Row {
                    Box(Modifier.size(width = 4.dp, height = 48.dp).clip(RoundedCornerShape(2.dp)).background(Color(color)))
                    Spacer(Modifier.width(12.dp))
                    Text(m.text, maxLines = 6, overflow = TextOverflow.Ellipsis, fontStyle = FontStyle.Italic)
                }
            }
            FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Annotation.HIGHLIGHT to S.highlight, Annotation.UNDERLINE to S.underline, Annotation.STRIKE to S.strike).forEach { (k, label) ->
                    FilterChip(kind == k, { kind = k }, { Text(label) })
                }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                Marks.colors.forEachIndexed { i, c ->
                    // A finger-sized target around each swatch, named for a screen reader.
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .selectable(c == color, role = Role.RadioButton) { color = c }
                            .semantics { contentDescription = S.colorNames.getOrElse(i) { "" } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)).border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                    }
                }
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth().padding(top = 16.dp), placeholder = { Text(S.addNote) }, minLines = 2)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ Share.copy(a, m.text); a.ui.message = S.copied }) { Icon(Icons.Copy, S.copy) }
                IconButton({ Share.shareCard(a, m.text, a.book.title, a.book.author) }) { Icon(Icons.Quote, S.shareQuote) }
                IconButton({ a.deleteAnnotation(m); a.ui.editing = null }) { Icon(Icons.Trash, S.remove) }
                Spacer(Modifier.weight(1f))
                TextButton({ save() }) { Text(S.save) }
            }
        }
    }
}
