package dev.mainstein.biblowl.reader

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.repeatOnLifecycle
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Annotation
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Position
import dev.mainstein.biblowl.data.ReaderSettings
import dev.mainstein.biblowl.data.Store
import dev.mainstein.biblowl.ui.ShelfTheme
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.readium.navigator.media.tts.AndroidTtsNavigator
import org.readium.navigator.media.tts.AndroidTtsNavigatorFactory
import org.readium.navigator.media.tts.TtsNavigator
import org.readium.navigator.media.tts.android.AndroidTtsPreferences
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.VisualNavigator
import dev.mainstein.biblowl.sandbox.Sandbox
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.image.ImageNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as RColor
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url

data class TocEntry(val title: String, val depth: Int, val locator: Locator?)
data class SearchHit(val locator: Locator, val before: String, val match: String, val after: String)

enum class Panel { None, Contents, Display, Search }

/** Compose-observable reader state. */
class ReaderUi {
    var chrome by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var status by mutableStateOf<String?>(null)
    var locator by mutableStateOf<Locator?>(null)
    var toc by mutableStateOf<List<TocEntry>>(emptyList())
    var pages by mutableIntStateOf(0)
    var panel by mutableStateOf(Panel.None)
    var editing by mutableStateOf<Annotation?>(null)
    var ttsActive by mutableStateOf(false)
    var ttsPlaying by mutableStateOf(false)
    var autoScroll by mutableStateOf(false)
    var autoPaused by mutableStateOf(false)
    var sleepUntil by mutableLongStateOf(0L)
    var searching by mutableStateOf(false)
    var results by mutableStateOf<List<SearchHit>>(emptyList())
    var query by mutableStateOf("")
    var remote by mutableStateOf<Position?>(null)
    var brightnessHint by mutableStateOf<Float?>(null)
    var message by mutableStateOf<String?>(null)
    var back by mutableStateOf<Locator?>(null)
}

class ReaderModel(app: Application) : AndroidViewModel(app) {
    var publication: Publication? = null
    var paged: PageController? = null
    var bookId: String? = null

    override fun onCleared() {
        publication?.close()
        paged?.close()
    }
}

@OptIn(ExperimentalReadiumApi::class)
class ReaderActivity : AppCompatActivity() {

    private val model: ReaderModel by viewModels()
    val ui = ReaderUi()
    val store: Store get() = App.get(this).store
    lateinit var book: Book
        private set

    private var navigator: VisualNavigator? = null
    private val publication get() = model.publication
    val paged get() = model.paged
    val format get() = book.format.let { Store.readableExt(it) }
    private lateinit var warmth: View
    private lateinit var container: FragmentContainerView

    private var tts: AndroidTtsNavigator? = null
    private var ttsJob: Job? = null
    private var autoJob: Job? = null
    private var sleepJob: Job? = null
    private var positions: List<Locator> = emptyList()

    private var lastInteraction = System.currentTimeMillis()
    private var pendingSeconds = 0L
    private var pendingPages = 0L
    private val openedAt = System.currentTimeMillis()

    val settings get() = store.settings.value

    override fun onCreate(savedInstanceState: Bundle?) {
        // Fragments are rebuilt from scratch so the navigator factory is always in place.
        super.onCreate(null)
        enableEdgeToEdge()
        val id = intent.getStringExtra(EXTRA_BOOK)
        val b = id?.let { store.book(it) }
        if (b == null) {
            finish()
            return
        }
        book = b
        dev.mainstein.biblowl.widget.HomeScreen.reportOpened(this, b.id)

        container = FragmentContainerView(this).apply { this.id = View.generateViewId() }
        warmth = View(this).apply { isClickable = false; isFocusable = false }
        val overlay = ComposeView(this).apply {
            setContent {
                val live by store.settings.collectAsState()
                val dark = live.theme == "dark" || live.theme == "oled"
                ShelfTheme(if (dark) "dark" else "light", live.dynamicColor) { ReaderOverlay(this@ReaderActivity) }
            }
        }
        val root = FrameLayout(this)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(container, match, match)
        root.addView(warmth, match, match)
        root.addView(overlay, match, match)
        setContentView(root)
        supportFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) = harden(v)
        }, true)

        applyWindow(settings)
        showSystemBars(false)
        lifecycleScope.launch { store.settings.collect { applyWindow(it); applyPreferences(it) } }
        lifecycleScope.launch { open() }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { trackTime() } }
    }

    // ---------------------------------------------------------------- opening

    private suspend fun open() {
        var file = store.bookFile(book.id)
        if (file == null) {
            if (book.driveFile == null) {
                // Opened from the widget or a shortcut after a restore without book files.
                android.widget.Toast.makeText(this, S.fileMissing, android.widget.Toast.LENGTH_LONG).show()
                finish()
                return
            }
            ui.status = S.downloading
            runCatching { App.get(this).sync.download(book) }.onFailure {
                ui.status = S.downloadFailed
                return
            }
            file = store.bookFile(book.id) ?: return finish()
            ui.status = null
        }
        val initial = store.state(book.id).value.position?.let { Marks.locator(it.locator) }
        try {
            if (format == "djvu" || format == "pdf") {
                val ctl = model.paged ?: PageController(
                    Sandbox.open(this, file, format),
                    initial?.let { pageOf(it) }?.minus(1) ?: 0,
                    Url(format)!!,
                ).also { model.paged = it }
                ui.toc = ctl.toc()
                ui.pages = ctl.pageCount
                ui.loading = false
                observe(ctl.locator)
            } else {
                val pub = model.publication ?: App.get(this).publications.open(file).also { model.publication = it }
                attach(pub, initial)
            }
        } catch (e: Exception) {
            ui.loading = false
            ui.status = S.openFailed
            return
        }
        if (store.state(book.id).value.position == null) {
            store.updateBook(book.id) { it.copy(status = Book.STATUS_READING, lastReadAt = Store.now()) }
        }
        observeAnnotations()
        checkRemotePosition()
    }

    private suspend fun attach(pub: Publication, initial: Locator?) {
        val s = settings
        val listener = Listener()
        val fragmentClass = when (format) {
            "epub" -> {
                supportFragmentManager.fragmentFactory = EpubNavigatorFactory(pub).createFragmentFactory(
                    initialLocator = initial,
                    initialPreferences = epubPreferences(s),
                    listener = listener,
                    configuration = EpubNavigatorFragment.Configuration {
                        servedAssets = listOf("fonts/.*")
                        decorationTemplates = Marks.templates()
                        selectionActionModeCallback = selectionCallback
                        addFontFamilyDeclaration(LITERATA) {
                            addFontFace {
                                addSource("fonts/Literata.ttf")
                                setFontStyle(org.readium.r2.navigator.epub.css.FontStyle.NORMAL)
                                setFontWeight(200..900)
                            }
                            addFontFace {
                                addSource("fonts/Literata-Italic.ttf")
                                setFontStyle(org.readium.r2.navigator.epub.css.FontStyle.ITALIC)
                                setFontWeight(200..900)
                            }
                        }
                    },
                )
                EpubNavigatorFragment::class.java
            }
            else -> {
                supportFragmentManager.fragmentFactory = ImageNavigatorFragment.createFactory(pub, initial, listener)
                ImageNavigatorFragment::class.java
            }
        }
        supportFragmentManager.commitNow { replace(container.id, fragmentClass, Bundle(), NAV_TAG) }
        val nav = supportFragmentManager.findFragmentByTag(NAV_TAG) as VisualNavigator
        navigator = nav
        nav.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                tap(event.point.x, nav.publicationView.width.toFloat())
                return true
            }
        })
        (nav as? DecorableNavigator)?.addDecorationListener(GROUP_MARKS, object : DecorableNavigator.Listener {
            override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                if (settings.readOnly) return false
                val a = store.state(book.id).value.annotations.firstOrNull { it.id == event.decoration.id } ?: return false
                ui.editing = a
                return true
            }
        })
        ui.toc = flatten(pub, pub.tableOfContents, 0)
        positions = runCatching { pub.positions() }.getOrDefault(emptyList())
        ui.pages = positions.size
        ui.loading = false
        observe(nav.currentLocator)
    }

    /** Book pages may only reach the book itself: no content:// or file:// access, no pop-up windows. */
    private fun harden(v: View) {
        if (v is WebView) {
            v.settings.apply {
                allowContentAccess = false
                allowFileAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setGeolocationEnabled(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) harden(v.getChildAt(i))
    }

    private fun flatten(pub: Publication, links: List<Link>, depth: Int): List<TocEntry> = links.flatMap { l ->
        listOf(TocEntry(l.title ?: "", depth, pub.locatorFromLink(l))) + flatten(pub, l.children, depth + 1)
    }

    private inner class Listener : EpubNavigatorFragment.Listener, ImageNavigatorFragment.Listener {
        override fun onExternalLinkActivated(url: AbsoluteUrl) {
            // Links inside a book only open web pages or mail; never other apps' deep links or local files.
            val uri = url.toString().toUri()
            if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto")) return
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
        }
    }

    // ---------------------------------------------------------------- position & stats

    private fun observe(flow: kotlinx.coroutines.flow.StateFlow<Locator>) {
        lifecycleScope.launch {
            var last: Int? = null
            flow.collect { loc ->
                ui.locator = loc
                val pos = loc.locations.position
                if (pos != null && pos != last) {
                    if (last != null) {
                        pendingPages++
                        lastInteraction = System.currentTimeMillis()
                    }
                    last = pos
                }
            }
        }
        lifecycleScope.launch {
            flow.debounce(1200).collect { savePosition(it) }
        }
    }

    private var savedProgress = -1.0

    private fun savePosition(loc: Locator, force: Boolean = false) {
        val progress = progressOf(loc)
        val now = Store.now()
        store.updateState(book.id) {
            it.copy(position = Position(loc.toJSON().toString(), progress, loc.title ?: "", now, store.device))
        }
        // The shelf only needs coarse progress; rewriting the library on every page turn is wasteful.
        if (!force && kotlin.math.abs(progress - savedProgress) < 0.01 && progress < 0.995) return
        savedProgress = progress
        store.updateBook(book.id) { b ->
            val finished = progress >= 0.995
            b.copy(
                progress = progress,
                lastReadAt = now,
                status = when {
                    finished -> Book.STATUS_FINISHED
                    b.status == Book.STATUS_FINISHED -> b.status
                    else -> Book.STATUS_READING
                },
                finishedAt = if (finished && b.finishedAt == 0L) now else b.finishedAt,
            )
        }
    }

    fun progressOf(loc: Locator?): Double = loc?.locations?.totalProgression
        ?: loc?.locations?.position?.let { p -> if (ui.pages > 1) (p - 1).toDouble() / (ui.pages - 1) else 0.0 }
        ?: 0.0

    private suspend fun trackTime() {
        try {
            while (true) {
                delay(15_000)
                val active = ui.ttsPlaying || (ui.autoScroll && !ui.autoPaused) ||
                    System.currentTimeMillis() - lastInteraction < 3 * 60_000
                if (active) pendingSeconds += 15
                if (pendingSeconds >= 60) flushStats()
            }
        } finally {
            flushStats()
        }
    }

    private fun flushStats() {
        if (pendingSeconds == 0L && pendingPages == 0L) return
        val key = LocalDate.now().toString() + "|" + store.device
        val sec = pendingSeconds
        val pg = pendingPages
        pendingSeconds = 0
        pendingPages = 0
        store.updateStats { s ->
            s.copy(
                seconds = s.seconds + (key to (s.seconds[key] ?: 0L) + sec),
                pages = s.pages + (key to (s.pages[key] ?: 0L) + pg),
            )
        }
    }

    private fun checkRemotePosition() {
        lifecycleScope.launch {
            if (store.sync.value.account.isBlank()) return@launch
            App.get(this@ReaderActivity).sync.run()
            val p = store.state(book.id).value.position ?: return@launch
            val here = progressOf(ui.locator)
            if (p.device != store.device && p.updatedAt > openedAt - 1000 && kotlin.math.abs(p.progress - here) > 0.002) {
                ui.remote = p
            }
        }
    }

    override fun onPause() {
        super.onPause()
        ui.locator?.let { savePosition(it, force = true) }
        flushStats()
    }

    // ---------------------------------------------------------------- navigation

    fun go(locator: Locator) {
        lastInteraction = System.currentTimeMillis()
        paged?.go(locator) ?: navigator?.go(locator, animated = false)
    }

    /** A deliberate jump (contents, search, notes, slider): remembers where the reader was. */
    fun jump(locator: Locator) {
        ui.locator?.let { if (ui.back == null) ui.back = it }
        go(locator)
    }

    fun returnBack() {
        val b = ui.back ?: return
        ui.back = null
        go(b)
    }

    /** Page number of a locator: its position, or the "page=N" fragment PDF outlines use. */
    private fun pageOf(l: Locator): Int? = l.locations.position
        ?: l.locations.fragments.firstNotNullOfOrNull { f -> f.substringAfter("page=", "").toIntOrNull() }

    /** Chapter start pages for page-based books (PDF, DjVu), from their outline; null when there is none. */
    private fun chapterStarts(): List<Pair<Int, Locator>>? =
        if (format == "epub") null
        else ui.toc.mapNotNull { e -> e.locator?.let { l -> pageOf(l)?.let { it to l } } }
            .distinctBy { it.first }.sortedBy { it.first }.takeIf { it.isNotEmpty() }

    /** Whether previous/next chapter makes sense for this book. */
    val hasChapters: Boolean get() = when (format) {
        "epub" -> (publication?.readingOrder?.size ?: 0) > 1
        "cbz" -> false
        else -> chapterStarts() != null
    }

    /** Pages left in the current chapter, when the book has page positions. */
    fun chapterPagesLeft(): Int? {
        val loc = ui.locator ?: return null
        val pos = loc.locations.position ?: return null
        if (format == "epub") {
            if (positions.isEmpty()) return null
            return positions.count { it.href == loc.href && (it.locations.position ?: 0) > pos }
        }
        val starts = chapterStarts() ?: return null
        val next = starts.firstOrNull { it.first > pos }?.first ?: (ui.pages + 1)
        return (next - pos - 1).coerceAtLeast(0)
    }

    fun chapter(step: Int) {
        val loc = ui.locator ?: return
        if (format == "epub") {
            val pub = publication ?: return
            val order = pub.readingOrder
            val i = order.indexOfFirst { it.url() == loc.href }
            if (i < 0) return
            val link = order.getOrNull(i + step) ?: return
            pub.locatorFromLink(link)?.let { jump(it) }
            return
        }
        val starts = chapterStarts() ?: return
        val cur = loc.locations.position ?: return
        val target = if (step > 0) starts.firstOrNull { it.first > cur }
        else starts.lastOrNull { it.first < cur }
        target?.let { jump(it.second) }
    }

    fun goToProgress(p: Double) {
        val d = paged
        if (d != null) {
            jump(d.locatorFor((p * (d.pageCount - 1)).toInt()))
            return
        }
        if (positions.isEmpty()) return
        jump(positions[(p * (positions.size - 1)).toInt().coerceIn(0, positions.size - 1)])
    }

    fun forward() {
        lastInteraction = System.currentTimeMillis()
        paged?.forward() ?: (navigator as? org.readium.r2.navigator.OverflowableNavigator)?.goForward(animated = true)
    }

    fun backward() {
        lastInteraction = System.currentTimeMillis()
        paged?.backward() ?: (navigator as? org.readium.r2.navigator.OverflowableNavigator)?.goBackward(animated = true)
    }

    fun tap(x: Float, width: Float) {
        lastInteraction = System.currentTimeMillis()
        if (ui.chrome || ui.panel != Panel.None) {
            hideChrome()
            return
        }
        val f = if (width > 0) x / width else 0.5f
        val edge = when (settings.tapZones) {
            "all" -> 0.4f
            "off" -> 0f
            else -> 0.25f
        }
        when {
            f < edge -> backward()
            f > 1 - edge -> forward()
            else -> showChrome()
        }
    }

    fun showChrome() {
        ui.chrome = true
        showSystemBars(true)
    }

    fun hideChrome() {
        ui.chrome = false
        ui.panel = Panel.None
        showSystemBars(false)
    }

    private fun showSystemBars(show: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (show) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
        val light = settings.theme == "light" || settings.theme == "sepia"
        c.isAppearanceLightStatusBars = light
        c.isAppearanceLightNavigationBars = light
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (settings.volumeKeys && !ui.ttsActive &&
            (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_VOLUME_DOWN) forward() else backward()
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (code) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_SPACE -> { forward(); return true }
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT -> { backward(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------------------------------------------------------- settings

    fun updateSettings(f: (ReaderSettings) -> ReaderSettings) = store.updateSettings { f(it) }

    private fun applyWindow(s: ReaderSettings) {
        val lp = window.attributes
        lp.screenBrightness = if (s.brightness < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else s.brightness.coerceIn(0.01f, 1f)
        window.attributes = lp
        if (s.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val a = (s.warmth.coerceIn(0f, 1f) * 0.32f * 255).toInt()
        warmth.setBackgroundColor(android.graphics.Color.argb(a, 255, 136, 24))
        container.setBackgroundColor(themeBackground(s.theme))
    }

    private var appliedPrefs: Any? = null

    private fun applyPreferences(s: ReaderSettings) {
        when (val nav = navigator) {
            is EpubNavigatorFragment -> epubPreferences(s).let { if (it != appliedPrefs) { appliedPrefs = it; nav.submitPreferences(it) } }
        }
        tts?.submitPreferences(AndroidTtsPreferences(pitch = s.ttsPitch, speed = s.ttsRate))
    }

    private fun epubPreferences(s: ReaderSettings) = EpubPreferences(
        fontFamily = when (s.font) {
            "literata" -> LITERATA
            "serif" -> FontFamily.SERIF
            "sans" -> FontFamily.SANS_SERIF
            "dyslexic" -> FontFamily.OPEN_DYSLEXIC
            "accessible" -> FontFamily.ACCESSIBLE_DFA
            else -> null
        },
        fontSize = s.fontSize,
        lineHeight = s.lineHeight,
        pageMargins = s.margins,
        textAlign = if (s.align == "justify") TextAlign.JUSTIFY else TextAlign.START,
        hyphens = s.hyphens,
        publisherStyles = s.publisherStyles,
        scroll = s.scroll,
        columnCount = when (s.twoPages) {
            "on" -> ColumnCount.TWO
            "off" -> ColumnCount.ONE
            else -> ColumnCount.AUTO
        },
        theme = when (s.theme) {
            "sepia" -> Theme.SEPIA
            "dark", "oled" -> Theme.DARK
            else -> Theme.LIGHT
        },
        backgroundColor = when (s.theme) {
            "light" -> RColor(0xFFFFFFFF.toInt())
            "oled" -> RColor(0xFF000000.toInt())
            else -> null
        },
        textColor = when (s.theme) {
            "light" -> RColor(0xFF1E1B16.toInt())
            "oled" -> RColor(0xFFC9C2B6.toInt())
            else -> null
        },
    )

    fun themeBackground(theme: String): Int = when (theme) {
        "sepia" -> 0xFFFAF4E8.toInt()
        "dark" -> 0xFF121212.toInt()
        "oled" -> 0xFF000000.toInt()
        else -> 0xFFFFFFFF.toInt()
    }

    // ---------------------------------------------------------------- annotations

    private fun observeAnnotations() {
        val nav = navigator as? DecorableNavigator ?: return
        lifecycleScope.launch {
            store.state(book.id)
                .map { s -> s.annotations.filter { !it.deleted }.mapNotNull { Marks.decoration(it) } }
                .distinctUntilChanged()
                .collect { nav.applyDecorations(it, GROUP_MARKS) }
        }
    }

    fun annotations() = store.state(book.id).value.annotations.filter { !it.deleted }

    fun currentBookmark(): Annotation? {
        val loc = ui.locator ?: return null
        return annotations().firstOrNull { a ->
            a.kind == Annotation.BOOKMARK && Marks.locator(a.locator)?.let { samePage(it, loc) } == true
        }
    }

    private fun samePage(a: Locator, b: Locator): Boolean {
        val pa = a.locations.position
        val pb = b.locations.position
        if (pa != null && pb != null) return pa == pb
        return a.href == b.href && kotlin.math.abs((a.locations.progression ?: 0.0) - (b.locations.progression ?: 0.0)) < 0.01
    }

    fun toggleBookmark() {
        if (settings.readOnly) {
            ui.message = S.readOnlyOn
            return
        }
        val existing = currentBookmark()
        if (existing != null) {
            store.removeAnnotation(book.id, existing.id)
            ui.message = S.bookmarkRemoved
            return
        }
        val loc = ui.locator ?: return
        val now = Store.now()
        store.upsertAnnotation(
            book.id,
            Annotation(
                id = UUID.randomUUID().toString(), kind = Annotation.BOOKMARK, locator = loc.toJSON().toString(),
                text = loc.text.highlight ?: "", chapter = loc.title ?: "", progress = progressOf(loc),
                createdAt = now, updatedAt = now,
            ),
        )
        ui.message = S.bookmarkAdded
    }

    fun saveAnnotation(a: Annotation) = if (settings.readOnly) Unit else store.upsertAnnotation(book.id, a.copy(updatedAt = Store.now()))

    fun deleteAnnotation(a: Annotation) = if (settings.readOnly) Unit else store.removeAnnotation(book.id, a.id)

    private var lastColor = Marks.colors[0]

    private fun createMark(kind: String, edit: Boolean) {
        if (settings.readOnly) return
        val nav = navigator as? SelectableNavigator ?: return
        lifecycleScope.launch {
            val sel = nav.currentSelection() ?: return@launch
            nav.clearSelection()
            val now = Store.now()
            val a = Annotation(
                id = UUID.randomUUID().toString(), kind = kind, locator = sel.locator.toJSON().toString(),
                color = lastColor, text = sel.locator.text.highlight ?: "", chapter = sel.locator.title ?: "",
                progress = progressOf(sel.locator), createdAt = now, updatedAt = now,
            )
            store.upsertAnnotation(book.id, a)
            if (edit) ui.editing = a
        }
    }

    fun rememberColor(c: Int) {
        lastColor = c
    }

    private fun withSelection(f: (String) -> Unit) {
        val nav = navigator as? SelectableNavigator ?: return
        lifecycleScope.launch {
            val text = nav.currentSelection()?.locator?.text?.highlight ?: return@launch
            nav.clearSelection()
            f(text)
        }
    }

    private val selectionCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.clear()
            if (!settings.readOnly) {
                menu.add(0, ID_HIGHLIGHT, 0, S.highlight)
                menu.add(0, ID_UNDERLINE, 1, S.underline)
                menu.add(0, ID_STRIKE, 2, S.strike)
                menu.add(0, ID_NOTE, 3, S.note)
            }
            menu.add(0, ID_COPY, 4, S.copy)
            menu.add(0, ID_QUOTE, 5, S.shareQuote)
            menu.add(0, ID_DEFINE, 6, S.define)
            menu.add(0, ID_TRANSLATE, 7, S.translate)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val ctx = this@ReaderActivity
            when (item.itemId) {
                ID_HIGHLIGHT -> createMark(Annotation.HIGHLIGHT, false)
                ID_UNDERLINE -> createMark(Annotation.UNDERLINE, false)
                ID_STRIKE -> createMark(Annotation.STRIKE, false)
                ID_NOTE -> createMark(Annotation.HIGHLIGHT, true)
                ID_COPY -> withSelection { Share.copy(ctx, it); ui.message = S.copied }
                ID_QUOTE -> withSelection { Share.shareCard(ctx, it, book.title, book.author) }
                ID_DEFINE -> withSelection { Share.define(ctx, it) }
                ID_TRANSLATE -> withSelection { Share.translate(ctx, it) }
                else -> return false
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {}
    }

    // ---------------------------------------------------------------- search

    private var searchJob: Job? = null

    fun search(query: String) {
        searchJob?.cancel()
        ui.query = query
        ui.results = emptyList()
        if (query.isBlank()) return
        ui.searching = true
        searchJob = lifecycleScope.launch {
            try {
                val d = paged
                if (d != null) {
                    ui.results = d.search(query)
                    return@launch
                }
                val it = publication?.search(query)
                if (it == null) {
                    ui.message = S.searchUnavailable
                    return@launch
                }
                val out = ArrayList<SearchHit>()
                while (isActive && out.size < 500) {
                    val page = it.next().getOrNull() ?: break
                    page.locators.forEach { l ->
                        out += SearchHit(l, l.text.before ?: "", l.text.highlight ?: "", l.text.after ?: "")
                    }
                    ui.results = out.toList()
                }
                it.close()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.message = S.searchUnavailable
            } finally {
                ui.searching = false
            }
        }
    }

    fun openHit(hit: SearchHit) {
        jump(hit.locator)
        (navigator as? DecorableNavigator)?.let { nav ->
            lifecycleScope.launch {
                nav.applyDecorations(listOf(Decoration("search", hit.locator, Decoration.Style.Underline(0xFF4F86C6.toInt()))), GROUP_SEARCH)
            }
        }
        hideChrome()
    }

    // ---------------------------------------------------------------- listening

    val canListen get() = format == "epub"

    fun startTts() {
        val pub = publication ?: return
        if (tts != null) {
            tts?.play()
            return
        }
        lifecycleScope.launch {
            val factory = AndroidTtsNavigatorFactory(application, pub)
            if (factory == null) {
                ui.message = S.listenUnavailable
                return@launch
            }
            val start = navigator?.firstVisibleElementLocator()
            val prefs = AndroidTtsPreferences(pitch = settings.ttsPitch, speed = settings.ttsRate)
            val nav = factory.createNavigator(ttsListener, start, prefs).getOrNull()
            if (nav == null) {
                ui.message = S.listenUnavailable
                return@launch
            }
            tts = nav
            ui.ttsActive = true
            hideChrome()
            ttsJob = lifecycleScope.launch {
                launch {
                    nav.location.map { it.utteranceLocator }.distinctUntilChanged().collect { loc ->
                        navigator?.go(loc, animated = false)
                        (navigator as? DecorableNavigator)?.applyDecorations(
                            listOf(Decoration("tts", loc, Decoration.Style.Highlight(0x554F86C6))), GROUP_TTS,
                        )
                        lastInteraction = System.currentTimeMillis()
                    }
                }
                nav.playback.collect { p ->
                    ui.ttsPlaying = p.playWhenReady
                    if (p.state is TtsNavigator.State.Ended) stopTts()
                }
            }
            nav.play()
        }
    }

    private val ttsListener = object : TtsNavigator.Listener {
        override fun onStopRequested() = stopTts()
    }

    fun ttsToggle() {
        val t = tts ?: return
        if (t.playback.value.playWhenReady) t.pause() else t.play()
    }

    fun ttsNext() = tts?.skipToNextUtterance()
    fun ttsPrevious() = tts?.skipToPreviousUtterance()

    fun stopTts() {
        ttsJob?.cancel()
        ttsJob = null
        tts?.close()
        tts = null
        ui.ttsActive = false
        ui.ttsPlaying = false
        (navigator as? DecorableNavigator)?.let { n -> lifecycleScope.launch { n.applyDecorations(emptyList(), GROUP_TTS) } }
    }

    fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            ui.sleepUntil = 0
            return
        }
        ui.sleepUntil = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = lifecycleScope.launch {
            delay(minutes * 60_000L)
            ui.sleepUntil = 0
            tts?.pause()
            if (ui.autoScroll) ui.autoPaused = true
        }
    }

    // ---------------------------------------------------------------- auto scroll

    fun startAutoScroll() {
        autoJob?.cancel()
        ui.autoScroll = true
        ui.autoPaused = false
        hideChrome()
        autoJob = lifecycleScope.launch {
            val nav = navigator
            val smooth = nav is EpubNavigatorFragment && settings.scroll
            while (isActive) {
                if (ui.autoPaused) {
                    delay(200)
                    continue
                }
                val speed = settings.autoScrollSpeed.coerceIn(1, 10)
                if (smooth) {
                    delay(40)
                    val px = (speed * resources.displayMetrics.density / 2f).coerceAtLeast(1f)
                    val end = (nav as EpubNavigatorFragment).evaluateJavascript(
                        "(function(){var e=document.scrollingElement;var b=e.scrollTop;e.scrollTop+=$px;return e.scrollTop==b;})()",
                    )
                    if (end == "true") nav.goForward(animated = false)
                } else {
                    delay((40_000L - speed * 3_500L).coerceAtLeast(4_000L))
                    if (!ui.autoPaused) forward()
                }
                lastInteraction = System.currentTimeMillis()
            }
        }
    }

    fun stopAutoScroll() {
        autoJob?.cancel()
        autoJob = null
        ui.autoScroll = false
    }

    // ---------------------------------------------------------------- misc

    fun jumpToRemote() {
        val p = ui.remote ?: return
        ui.remote = null
        Marks.locator(p.locator)?.let { jump(it) }
    }

    fun pageLabel(): String {
        val loc = ui.locator ?: return ""
        val pos = loc.locations.position
        val pct = (progressOf(loc) * 100).toInt()
        val percent = S.percent(pct)
        return if (pos != null && ui.pages > 0) S.pageOf(pos, ui.pages) + " · " + percent else percent
    }

    override fun onDestroy() {
        tts?.close()
        tts = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BOOK = "book"
        private const val NAV_TAG = "navigator"
        const val GROUP_MARKS = "marks"
        const val GROUP_SEARCH = "search"
        const val GROUP_TTS = "tts"
        val LITERATA = FontFamily("Literata")
        private const val ID_HIGHLIGHT = 1
        private const val ID_UNDERLINE = 2
        private const val ID_STRIKE = 3
        private const val ID_NOTE = 4
        private const val ID_COPY = 5
        private const val ID_QUOTE = 6
        private const val ID_DEFINE = 7
        private const val ID_TRANSLATE = 8
    }
}
