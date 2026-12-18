package dev.mainstein.openshelf.reader

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import dev.mainstein.openshelf.sandbox.Sandbox
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType

/** Page-based state for PDF and DjVu documents, exposing the same locator model as the Readium readers. */
class PageController(val doc: Sandbox.PageDoc, initial: Int, private val href: Url) {
    val pageCount = doc.pageCount
    private val outline = doc.outline
    private val _locator = MutableStateFlow(locatorFor(initial.coerceIn(0, (pageCount - 1).coerceAtLeast(0))))
    val locator: StateFlow<Locator> = _locator
    val requests = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private val cache = object : LruCache<Int, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    val page get() = _locator.value.locations.position?.minus(1) ?: 0

    fun locatorFor(page: Int): Locator = Locator(
        href = href,
        mediaType = MediaType.BINARY,
        title = outline.lastOrNull { it.page <= page }?.title,
        locations = Locator.Locations(
            position = page + 1,
            progression = 0.0,
            totalProgression = if (pageCount <= 1) 1.0 else page.toDouble() / (pageCount - 1),
        ),
    )

    fun toc() = outline.map { TocEntry(it.title, it.depth, locatorFor(it.page)) }

    fun onPage(page: Int) {
        if (page != this.page) _locator.value = locatorFor(page)
    }

    fun go(locator: Locator) {
        val p = locator.locations.position?.minus(1)
            ?: locator.locations.fragments.firstNotNullOfOrNull { it.substringAfter("page=", "").toIntOrNull() }?.minus(1)
            ?: ((locator.locations.totalProgression ?: 0.0) * (pageCount - 1)).toInt()
        requests.tryEmit(p.coerceIn(0, pageCount - 1))
    }

    fun forward() = requests.tryEmit((page + 1).coerceAtMost(pageCount - 1))
    fun backward() = requests.tryEmit((page - 1).coerceAtLeast(0))

    suspend fun render(page: Int, width: Int): Bitmap? {
        val key = page * 10000 + width
        cache.get(key)?.let { return it }
        return doc.render(page, width)?.also { cache.put(key, it) }
    }

    suspend fun search(query: String): List<SearchHit> {
        val out = ArrayList<SearchHit>()
        for (p in 0 until pageCount) {
            if (out.size >= 500) break
            val text = doc.text(p)
            var i = text.indexOf(query, ignoreCase = true)
            while (i >= 0 && out.size < 500) {
                val before = text.substring((i - 40).coerceAtLeast(0), i)
                val after = text.substring(i + query.length, (i + query.length + 40).coerceAtMost(text.length))
                out += SearchHit(locatorFor(p), before, text.substring(i, i + query.length), after)
                i = text.indexOf(query, i + query.length, ignoreCase = true)
            }
        }
        return out
    }

    fun close() {
        cache.evictAll()
        doc.close()
    }
}

@Composable
fun PageView(ctl: PageController, scroll: Boolean, dark: Boolean, onTap: (x: Float, width: Float) -> Unit) {
    val bg = if (dark) Color(0xFF111111) else Color(0xFFF4F6FA)
    BoxWithConstraints(Modifier.fillMaxSize().background(bg)) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        if (scroll) {
            val list = rememberLazyListState(ctl.page)
            LaunchedEffect(ctl) { ctl.requests.collect { list.scrollToItem(it) } }
            LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect { ctl.onPage(it) } }
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap(it.x, size.width.toFloat()) } },
            ) {
                items(ctl.pageCount) { p -> PageImage(ctl, p, widthPx, dark) }
            }
        } else {
            val pager = rememberPagerState(ctl.page) { ctl.pageCount }
            LaunchedEffect(ctl) { ctl.requests.collect { pager.animateScrollToPage(it) } }
            LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { ctl.onPage(it) } }
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { p ->
                var scale by remember { mutableFloatStateOf(1f) }
                var ox by remember { mutableFloatStateOf(0f) }
                var oy by remember { mutableFloatStateOf(0f) }
                val zoom = rememberTransformableState { z, pan, _ ->
                    scale = (scale * z).coerceIn(1f, 5f)
                    if (scale == 1f) { ox = 0f; oy = 0f } else { ox += pan.x; oy += pan.y }
                }
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; ox = 0f; oy = 0f },
                                onTap = { onTap(it.x, size.width.toFloat()) },
                            )
                        }
                        .transformable(zoom, canPan = { scale > 1f })
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = ox; translationY = oy },
                ) { PageImage(ctl, p, widthPx, dark, fit = true) }
            }
        }
    }
}

@Composable
private fun PageImage(ctl: PageController, page: Int, width: Int, dark: Boolean, fit: Boolean = false) {
    val size = remember(page) { ctl.doc.pageSize(page) }
    val bitmap by produceState<Bitmap?>(null, page, width) { value = ctl.render(page, width) }
    val ratio = if (size.second > 0) size.first.toFloat() / size.second else 0.7f
    Box(Modifier.fillMaxWidth().let { if (fit) it.fillMaxSize() else it.aspectRatio(ratio) }) {
        bitmap?.let {
            Image(
                it.asImageBitmap(), null,
                Modifier.fillMaxSize().let { m -> if (dark) m.graphicsLayer { alpha = 0.92f } else m },
                contentScale = ContentScale.Fit,
            )
        }
    }
}
