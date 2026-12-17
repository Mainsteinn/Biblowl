package dev.mainstein.openshelf.reader

import android.graphics.Color
import androidx.annotation.ColorInt
import dev.mainstein.openshelf.data.Annotation
import kotlinx.parcelize.Parcelize
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.html.HtmlDecorationTemplate
import org.readium.r2.navigator.html.HtmlDecorationTemplates
import org.readium.r2.shared.publication.Locator

/** Highlight colours offered in the reader. */
object Marks {
    val colors = listOf(
        0xFFF2CD5C.toInt(), // yellow
        0xFF9CCB8F.toInt(), // green
        0xFF8DB7DD.toInt(), // blue
        0xFFEFA2A8.toInt(), // pink
        0xFFE59A6B.toInt(), // terracotta
    )

    @Parcelize
    data class Strike(@param:ColorInt override val tint: Int, override val isActive: Boolean = false) :
        Decoration.Style, Decoration.Style.Tinted, Decoration.Style.Activable

    fun templates(): HtmlDecorationTemplates = HtmlDecorationTemplates.defaultTemplates(alpha = 0.35).apply {
        set(
            Strike::class,
            HtmlDecorationTemplate(
                layout = HtmlDecorationTemplate.Layout.BOXES,
                element = { d ->
                    val tint = (d.style as? Strike)?.tint ?: Color.RED
                    val css = String.format("#%06X", 0xFFFFFF and tint)
                    """<div class="os-strike" style="--os-strike: $css"/>"""
                },
                stylesheet = """
                    .os-strike { background: linear-gradient(to bottom, transparent calc(50% - 1px), var(--os-strike) calc(50% - 1px), var(--os-strike) calc(50% + 1px), transparent calc(50% + 1px)); }
                """.trimIndent(),
            ),
        )
    }

    fun locator(json: String): Locator? = runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()

    fun decoration(a: Annotation): Decoration? {
        val loc = locator(a.locator) ?: return null
        val style: Decoration.Style = when (a.kind) {
            Annotation.HIGHLIGHT -> Decoration.Style.Highlight(a.color, isActive = a.note.isNotBlank())
            Annotation.UNDERLINE -> Decoration.Style.Underline(a.color, isActive = a.note.isNotBlank())
            Annotation.STRIKE -> Strike(a.color)
            else -> return null
        }
        return Decoration(a.id, loc, style)
    }
}
