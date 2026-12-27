package io.writeopia.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavBackStackEntry

/**
 * How the screen below appears when the person goes back with the system (gesture or button). The
 * navigation library doesn't use the transitions of the screens for it, only the ones of the NavHost.
 */
internal expect fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackEnter(
    swipeEdge: Int
): EnterTransition

/**
 * How the screen being left goes away when the person goes back with the system.
 */
internal expect fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackExit(
    swipeEdge: Int
): ExitTransition
