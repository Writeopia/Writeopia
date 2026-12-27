package io.writeopia.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.DefaultNavTransitions
import io.writeopia.common.utils.Destinations

// The default of Android shrinks the screen being left. These are the same transitions as the back
// arrow of the screens instead.

internal actual fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackEnter(
    swipeEdge: Int
): EnterTransition =
    targetState.slideSide()
        ?.let { side -> slideInHorizontally(initialOffsetX = { width -> side * width }) }
        ?: DefaultNavTransitions.enterTransition(this)

internal actual fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackExit(
    swipeEdge: Int
): ExitTransition =
    initialState.slideSide()
        ?.let { side -> slideOutHorizontally(targetOffsetX = { width -> side * width }) }
        ?: DefaultNavTransitions.exitTransition(this)

/**
 * The side a screen slides from and to: -1 for the left, 1 for the right, null when it fades. Keep it
 * in step with the transitions declared in accountMenuNavigation and editorNavigation, which can't
 * be read from here.
 */
private fun NavBackStackEntry.slideSide(): Int? {
    val route = destination.route ?: return null

    return when {
        route == Destinations.ACCOUNT.id -> -1
        route.startsWith("settings_") -> 1
        route.startsWith("${Destinations.EDITOR.id}/{noteId}") -> 1
        else -> null
    }
}
