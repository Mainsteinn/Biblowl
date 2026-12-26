package dev.mainstein.biblowl.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Bottom inset that screens add to their scrolling content so it can pass under the floating tab bar. */
val LocalNavPad = androidx.compose.runtime.staticCompositionLocalOf { 0.dp }

/** One floating capsule holding the tab buttons; content keeps flowing around and under it. The active tab grows into a pill with its label. */
@Composable
fun FloatingNav(tabs: List<Pair<String, ImageVector>>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Surface(
        modifier.navigationBarsPadding().padding(bottom = 14.dp),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(6.dp).animateContentSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { i, (label, icon) ->
                val active = i == selected
                val bg by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else Color.Transparent, label = "tab")
                val fg by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, label = "tabText",
                )
                Row(
                    // The open tab takes what room is left, so a long name in a small phone shrinks instead of being cut.
                    (if (active) Modifier.weight(1f, fill = false) else Modifier)
                        .clip(RoundedCornerShape(50)).background(bg)
                        .selectable(active, role = Role.Tab) { onSelect(i) }
                        .semantics { contentDescription = label }
                        .height(48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(22.dp), tint = fg)
                    AnimatedVisibility(active, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                        Row {
                            Spacer(Modifier.width(8.dp))
                            // Already the tab's name; read once.
                            Text(
                                label, Modifier.clearAndSetSemantics {}, color = fg, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, softWrap = false,
                                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}
