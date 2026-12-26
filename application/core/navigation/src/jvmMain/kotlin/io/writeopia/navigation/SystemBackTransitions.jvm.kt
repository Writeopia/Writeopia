package io.writeopia.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.DefaultNavTransitions

internal actual fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackEnter(
    swipeEdge: Int
): EnterTransition = DefaultNavTransitions.predictivePopEnterTransition(this, swipeEdge)

internal actual fun AnimatedContentTransitionScope<NavBackStackEntry>.systemBackExit(
    swipeEdge: Int
): ExitTransition = DefaultNavTransitions.predictivePopExitTransition(this, swipeEdge)
