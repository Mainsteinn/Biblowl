package dev.mainstein.biblowl

import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl
import android.view.View
import android.view.ViewGroup

/**
 * Taps, types, scrolls, turns and leaves at random on a shelf of books: nothing may crash, land in the log as a
 * failure or read like code. Skipped unless -Pmonkey=SEED is passed, because it runs for as long as it is given.
 */
abstract class Monkey(private val nth: Int) {
    @get:Rule val compose = createEmptyComposeRule()
    private val main = shadowOf(android.os.Looper.getMainLooper())
    private val seed = System.getProperty("monkey.seed")?.toIntOrNull() ?: 0
    private val trail = ArrayDeque<String>()
    private lateinit var screen: ActivityScenario<MainActivity>
    private var logged = 0
    private var typed = false

    @Test fun one() = run(seed * 10 + nth)
    @Test fun two() = run(seed * 10 + nth + 1)

    private fun did(what: String) { trail += what; if (trail.size > 60) trail.removeFirst() }

    private fun run(seed: Int) {
        assumeTrue("Pass -Pmonkey=SEED to let it loose", this.seed > 0)
        val r = Random(seed)
        // FileProvider keeps the first test's folders for good; each test here has folders of its own.
        androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as HashMap<*, *>).clear() }
        if (r.nextInt(3) != 0) ScreenshotTest.seed()
        val end = System.nanoTime() + SECONDS * 1_000_000_000L
        var steps = 0
        screen = ActivityScenario.launch(MainActivity::class.java)
        // Spinners and blinking cursors animate for ever: move the clock by hand instead of waiting for stillness.
        compose.mainClock.autoAdvance = false
        try {
            while (System.nanoTime() < end) {
                steps++
                step(r)
                compose.mainClock.advanceTimeBy(FRAME_MS)
                settle()
                if (steps % 5 == 0) look()
            }
            println("Monkey $seed: $steps steps")
        } catch (e: Throwable) {
            throw AssertionError("Monkey $seed, step $steps: ${e.message}\n  " + trail.joinToString("\n  "), e)
        } finally {
            screen.close()
        }
    }

    private fun step(r: Random) {
        when (r.nextInt(100)) {
            in 0..6 -> {
                did("back")
                screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                if (screen.state == Lifecycle.State.DESTROYED) again("closed")
            }
            7 -> { did("turned"); screen.recreate() }
            8 -> { did("left"); screen.moveToState(Lifecycle.State.CREATED); pass(r.nextLong(5_000)); screen.moveToState(Lifecycle.State.RESUMED) }
            in 9..11 -> pass(r.nextLong(3_000))
            else -> touch(r)
        }
    }

    private fun pass(ms: Long) { did("waited $ms ms"); main.idleFor(Duration.ofMillis(ms)); compose.mainClock.advanceTimeBy(ms) }
    private fun again(why: String) { did("$why, opened again"); screen.close(); screen = ActivityScenario.launch(MainActivity::class.java); compose.mainClock.autoAdvance = false }

    private fun touch(r: Random) {
        val usable = SemanticsMatcher("can be used") { n -> SemanticsProperties.Disabled !in n.config && ACTIONS.any { it in n.config } }
        val n = compose.onAllNodes(usable).fetchSemanticsNodes(atLeastOneRootRequired = false).ifEmpty { return pass(300) }.random(r)
        val c = n.config
        fun act(what: String, f: () -> Unit) { did("$what: ${label(n)}"); compose.runOnUiThread(f) }
        when {
            SemanticsActions.SetText in c -> {
                val text = TEXTS.random(r)
                typed = true
                act("typed ${text.take(20)}") { c[SemanticsActions.SetText].action?.invoke(AnnotatedString(text)) }
                if (r.nextBoolean()) c.getOrNull(SemanticsActions.OnImeAction)?.let { done -> act("done") { done.action?.invoke() } }
            }
            SemanticsActions.SetProgress in c -> {
                val range = c[SemanticsProperties.ProgressBarRangeInfo].range
                val to = range.start + (range.endInclusive - range.start) * r.nextFloat()
                act("moved to $to") { c[SemanticsActions.SetProgress].action?.invoke(to) }
            }
            SemanticsActions.ScrollBy in c && (SemanticsActions.OnClick !in c || r.nextBoolean()) -> act("scrolled") { c[SemanticsActions.ScrollBy].action?.invoke(0f, (r.nextFloat() - 0.4f) * 2_000) }
            SemanticsActions.OnClick !in c || SemanticsActions.OnLongClick in c && r.nextInt(3) == 0 -> act("held") { c.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke() }
            else -> act("tapped") { c[SemanticsActions.OnClick].action?.invoke() }
        }
    }

    private fun label(n: SemanticsNode) = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" | ").take(50)

    /** Without a phone's own drawing loop, a text field may lay itself out for ever once the app was left. Nothing else may. */
    private fun settle() {
        RestlessRoot.left = 5_000
        try { compose.waitForIdle() } catch (e: RestlessRoot.Restless) {
            if ("text.selection" !in e.message!!) throw e
            again("restless text field")
            compose.waitForIdle()
        } finally { RestlessRoot.left = Int.MAX_VALUE }
    }

    /** What is on screen and in the log now. */
    private fun look() {
        // What was typed comes back in names and search results, and is nobody's mistake.
        if (!typed) for (n in compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes(atLeastOneRootRequired = false))
            for (t in n.config[SemanticsProperties.Text]) assertFalse("reads like code: ${t.text}", CODE.containsMatchIn(t.text))
        val log = ShadowLog.getLogs()
        log.drop(logged).firstOrNull { it.throwable != null && it.type >= Log.WARN && it.tag != "ViewRootImpl" }?.let { throw AssertionError("${it.tag}: ${it.msg}", it.throwable) }
        logged = log.size
    }

    private companion object {
        const val SECONDS = 25
        const val FRAME_MS = 400L
        val ACTIONS = listOf(SemanticsActions.OnClick, SemanticsActions.OnLongClick, SemanticsActions.SetProgress, SemanticsActions.SetText, SemanticsActions.ScrollBy)
        val CODE = Regex("""\bnull\b|\bNaN\b|Infinity|%\d?\$?[sd]\b|kotlin\.|java\.|@[0-9a-f]{6,}""")
        val TEXTS = listOf("", " ", "0", "-1", "moby", "Ş", "9".repeat(400), "📚", "%s %1\$d", "https://", "http://example.invalid/opds", "\n\n", "null", "<b>x</b>")
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", shadows = [RestlessRoot::class])
class MonkeyTest : Monkey(1)

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "tr-w360dp-h700dp-night-mdpi", shadows = [RestlessRoot::class])
class NightMonkeyTest : Monkey(3)

/** Ends a layout that never settles after so many rounds and names what keeps asking, instead of waiting a minute. */
@Implements(className = "android.view.ViewRootImpl")
class RestlessRoot : ShadowViewRootImpl() {
    @RealObject lateinit var real: Any

    @Implementation fun scheduleTraversals() {
        if (--left == 0) throw Restless(runCatching { asking(get(real, "mView") as View) }.getOrElse { "$it" })
        Shadow.directlyOn<Any?>(real, "android.view.ViewRootImpl", "scheduleTraversals")
    }

    /** The layout nodes below [v] that wait to be measured or placed. */
    private fun asking(v: View): String = if (v is ViewGroup) (0 until v.childCount).joinToString("") { asking(v.getChildAt(it)) } + nodes(v) else ""
    private fun nodes(v: View): String {
        if (v.javaClass.simpleName != "AndroidComposeView") return ""
        val sets = get(get(v, "measureAndLayoutDelegate"), "relayoutNodes")
        return listOf("lookaheadAndAncestorMeasureSet", "lookaheadAndAncestorPlaceSet", "approachSet").map { get(sets, it) }
            .flatMap { set -> set.javaClass.declaredFields.map { it.isAccessible = true; it.get(set) } }.filterIsInstance<Iterable<*>>().flatten()
            .joinToString("\n") { node -> "${node!!.javaClass.methods.first { it.name.startsWith("getMeasurePolicy") }.invoke(node)}" }
    }
    private fun get(o: Any, field: String): Any = generateSequence<Class<*>>(o.javaClass) { it.superclass }.firstNotNullOf { c -> c.declaredFields.firstOrNull { it.name == field } }.apply { isAccessible = true }.get(o)!!

    class Restless(nodes: String) : RuntimeException("The layout never settles: $nodes")
    companion object { var left = Int.MAX_VALUE }
}
