package dev.mainstein.biblowl.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

// Every duration here follows the system animation scale, so "Remove animations" in the
// accessibility settings turns these into plain cuts.

/** Quick at first and then a long settle, for what comes in or moves. */
val Settle = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

private const val TAB = 260

/**
 * Between tabs: a small step towards the one chosen. The old screen is nearly gone before the new one shows,
 * so two screens are never read through each other.
 */
fun AnimatedContentTransitionScope<Int>.tabMotion(): ContentTransform {
    val d = if (targetState > initialState) 6 else -6
    val shift: (Int) -> Int = { it * d / 100 }
    return (slideInHorizontally(tween(TAB, easing = Settle), shift) + fadeIn(tween(TAB * 65 / 100, TAB * 3 / 10, LinearOutSlowInEasing))) togetherWith
        (slideOutHorizontally(tween(TAB, easing = Settle)) { -shift(it) } + fadeOut(tween(TAB * 35 / 100, easing = LinearEasing)))
}
