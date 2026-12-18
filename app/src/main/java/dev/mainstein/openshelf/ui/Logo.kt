package dev.mainstein.openshelf.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate

/** The app mark: three book spines on a shelf, on a navy tile (96-unit design grid). */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val k = size.minDimension / 96f
        fun r(x: Float, y: Float, w: Float, h: Float, rad: Float, alpha: Float = 1f) =
            drawRoundRect(Color.White, Offset(x * k, y * k), Size(w * k, h * k), CornerRadius(rad * k), alpha = alpha)
        drawRoundRect(Paper.clay, size = Size(96 * k, 96 * k), cornerRadius = CornerRadius(24 * k))
        r(22f, 24f, 12f, 46f, 3f)
        drawRoundRect(Color(0xFF6FA3EC), Offset(38 * k, 30 * k), Size(12 * k, 40 * k), CornerRadius(3 * k))
        rotate(14f, pivot = Offset(61 * k, 49 * k)) { r(55f, 27f, 12f, 44f, 3f) }
        r(18f, 72f, 60f, 5f, 2.5f)
    }
}
