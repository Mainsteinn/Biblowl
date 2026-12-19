package dev.mainstein.biblowl.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** The app mark: an owl with an open book, on a violet tile (512-unit design grid). */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val k = size.minDimension / 512f
        val violet = Color(0xFF4B3D8A)
        val gold = Color(0xFFFFC857)
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF2B2350), violet), Offset.Zero, Offset(512 * k, 512 * k)),
            size = Size(512 * k, 512 * k), cornerRadius = CornerRadius(112 * k),
        )
        val body = Path().apply {
            moveTo(150 * k, 150 * k); lineTo(200 * k, 190 * k); lineTo(312 * k, 190 * k); lineTo(362 * k, 150 * k)
            lineTo(362 * k, 330 * k)
            cubicTo(362 * k, 390 * k, 312 * k, 420 * k, 256 * k, 420 * k)
            cubicTo(200 * k, 420 * k, 150 * k, 390 * k, 150 * k, 330 * k)
            close()
        }
        drawPath(body, Color.White)
        for (x in listOf(210f, 302f)) {
            drawCircle(violet, 38 * k, Offset(x * k, 250 * k))
            drawCircle(gold, 14 * k, Offset(x * k, 250 * k))
        }
        drawPath(Path().apply { moveTo(240 * k, 300 * k); lineTo(256 * k, 322 * k); lineTo(272 * k, 300 * k); close() }, gold)
        val book = Path().apply {
            moveTo(180 * k, 360 * k)
            cubicTo(220 * k, 340 * k, 240 * k, 350 * k, 256 * k, 370 * k)
            cubicTo(272 * k, 350 * k, 292 * k, 340 * k, 332 * k, 360 * k)
        }
        drawPath(book, violet, style = Stroke(12 * k, cap = StrokeCap.Round))
    }
}
