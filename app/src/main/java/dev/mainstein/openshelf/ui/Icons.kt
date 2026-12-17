package dev.mainstein.openshelf.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Line icons drawn on a 24-unit grid (stroke 1.8), so the app needs no icon library. */
object Icons {
    private fun icon(name: String, vararg paths: String, filled: Boolean = false): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (d in paths) {
            val nodes = PathParser().parsePathString(d).toNodes()
            if (filled) b.addPath(nodes, fill = SolidColor(Color.Black))
            else b.addPath(nodes, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return b.build()
    }

    val Shelf = icon("shelf", "M5 4h3v14H5z", "M10 6h3v12h-3z", "M15.5 5.2l2.9-.8 3.2 12.6-2.9.8z", "M3 21h18")
    val Globe = icon("globe", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M3 12h18", "M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4-3.8 9c-2.5-2.6-3.8-5.6-3.8-9S9.5 5.6 12 3z")
    val Chart = icon("chart", "M4 20V10", "M10 20V4", "M16 20v-7", "M21 20H3")
    val Gear = icon("gear", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z")
    val Plus = icon("plus", "M12 5v14", "M5 12h14")
    val Search = icon("search", "M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14z", "M20 20l-4-4")
    val Back = icon("back", "M15 18l-6-6 6-6")
    val Forward = icon("forward", "M9 18l6-6-6-6")
    val Close = icon("close", "M18 6L6 18", "M6 6l12 12")
    val More = icon("more", "M12 6.5a.5.5 0 1 0 0-1 .5.5 0 0 0 0 1z", "M12 12.5a.5.5 0 1 0 0-1 .5.5 0 0 0 0 1z", "M12 18.5a.5.5 0 1 0 0-1 .5.5 0 0 0 0 1z")
    val Bookmark = icon("bookmark", "M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z")
    val BookmarkFilled = icon("bookmark-filled", "M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z", filled = true)
    val Toc = icon("toc", "M8 6h13", "M8 12h13", "M8 18h13", "M3 6h.01", "M3 12h.01", "M3 18h.01")
    val TextSize = icon("text-size", "M4 18l5-12 5 12", "M5.7 14h6.6", "M15 18l3-7 3 7", "M16 16h4")
    val Play = icon("play", "M7 4l13 8-13 8z")
    val Pause = icon("pause", "M7 4h3v16H7z", "M14 4h3v16h-3z")
    val Stop = icon("stop", "M6 6h12v12H6z")
    val SkipNext = icon("skip-next", "M5 4l10 8-10 8z", "M19 5v14")
    val SkipPrev = icon("skip-prev", "M19 20L9 12l10-8z", "M5 19V5")
    val Sun = icon("sun", "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z", "M12 2v2", "M12 20v2", "M4.9 4.9l1.4 1.4", "M17.7 17.7l1.4 1.4", "M2 12h2", "M20 12h2", "M4.9 19.1l1.4-1.4", "M17.7 6.3l1.4-1.4")
    val Cloud = icon("cloud", "M17.5 19H8a6 6 0 1 1 1.6-11.8A6.5 6.5 0 0 1 21.9 13 4.5 4.5 0 0 1 17.5 19z")
    val CloudDown = icon("cloud-down", "M17.5 19H17", "M7 19a6 6 0 1 1 2.6-11.8A6.5 6.5 0 0 1 21.9 13 4.5 4.5 0 0 1 18 18.9", "M12 12v9", "M8.5 17.5L12 21l3.5-3.5")
    val Check = icon("check", "M20 6L9 17l-5-5")
    val Star = icon("star", "M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.2l1.1-6.2L3 9.6l6.2-.9z")
    val StarFilled = icon("star-filled", "M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.2l1.1-6.2L3 9.6l6.2-.9z", filled = true)
    val Trash = icon("trash", "M3 6h18", "M8 6V4h8v2", "M19 6l-1 14H6L5 6", "M10 11v6", "M14 11v6")
    val Share = icon("share", "M18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M8.6 13.5l6.8 4", "M15.4 6.5l-6.8 4")
    val Folder = icon("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val File = icon("file", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5")
    val Note = icon("note", "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4")
    val Highlight = icon("highlight", "M9 11l-5 5v4h4l5-5", "M15 5l4 4-6 6-4-4z", "M15 21h6")
    val Sort = icon("sort", "M3 6h18", "M6 12h12", "M10 18h4")
    val Grid = icon("grid", "M4 4h7v7H4z", "M13 4h7v7h-7z", "M4 13h7v7H4z", "M13 13h7v7h-7z")
    val Rows = icon("rows", "M4 5h16", "M4 12h16", "M4 19h16")
    val Timer = icon("timer", "M12 22a8 8 0 1 0 0-16 8 8 0 0 0 0 16z", "M12 10v4l2 2", "M9 2h6")
    val Speaker = icon("speaker", "M11 5L6 9H3v6h3l5 4z", "M15.5 8.5a5 5 0 0 1 0 7", "M18.5 5.5a9 9 0 0 1 0 13")
    val Moon = icon("moon", "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z")
    val Download = icon("download", "M12 4v12", "M7 11l5 5 5-5", "M4 20h16")
    val Copy = icon("copy", "M9 9h11v11H9z", "M5 15H4V4h11v1")
    val Translate = icon("translate", "M4 5h8", "M8 3v2", "M10 5c-1 4-3.5 7-6 8.5", "M6 9c1 2 3 4 5 5", "M13 21l4-9 4 9", "M14.5 18h5")
    val Book = icon("book", "M4 19.5A2.5 2.5 0 0 1 6.5 17H20V3H6.5A2.5 2.5 0 0 0 4 5.5z", "M4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5")
    val Scroll = icon("scroll", "M12 4v16", "M8 16l4 4 4-4", "M8 8l4-4 4 4")
    val Sync = icon("sync", "M21 12a9 9 0 0 1-15.5 6.3L3 16", "M3 21v-5h5", "M3 12a9 9 0 0 1 15.5-6.3L21 8", "M21 3v5h-5")
    val Quote = icon("quote", "M7 7h4v4c0 3-1.5 5-4 6", "M15 7h4v4c0 3-1.5 5-4 6")
    val Underline = icon("underline", "M7 4v6a5 5 0 0 0 10 0V4", "M5 20h14")
    val Strike = icon("strike", "M16 5.5C15 4.5 13.6 4 12 4c-2.8 0-4.5 1.5-4.5 3.5 0 4.5 9 2.5 9 8 0 2-2 3.5-4.5 3.5-1.8 0-3.4-.6-4.5-1.8", "M4 12h16")
    val Collection = icon("collection", "M4 6h16", "M4 10h16", "M6 14h12v6H6z")
    val Eye = icon("eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z")
}
