package io.writeopia.designsystem.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import java.util.WeakHashMap

@Composable
actual fun WrSystemBars(darkBackground: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return

    DisposableEffect(darkBackground) {
        val window = view.context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val request = BarsRequest(darkBackground)
        SystemBarsRequests.push(window, view, request)

        onDispose { SystemBarsRequests.remove(window, view, request) }
    }
}

private class BarsRequest(val darkBackground: Boolean)

/**
 * The requests of every [WrSystemBars] on screen, per window. Navigation keeps the leaving and
 * the coming screen composed together during a transition, so the last request shown wins, and
 * the look from before the first one comes back only when the last one leaves.
 */
private object SystemBarsRequests {
    private class Stack(val lightStatus: Boolean, val lightNavigation: Boolean) {
        val requests = mutableListOf<BarsRequest>()
    }

    private val stacks = WeakHashMap<Window, Stack>()

    fun push(window: Window, view: View, request: BarsRequest) {
        val controller = WindowCompat.getInsetsController(window, view)
        val stack = stacks.getOrPut(window) {
            Stack(controller.isAppearanceLightStatusBars, controller.isAppearanceLightNavigationBars)
        }
        stack.requests.add(request)
        apply(window, view, stack)
    }

    fun remove(window: Window, view: View, request: BarsRequest) {
        val stack = stacks[window] ?: return
        stack.requests.remove(request)
        if (stack.requests.isEmpty()) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = stack.lightStatus
            controller.isAppearanceLightNavigationBars = stack.lightNavigation
            stacks.remove(window)
        } else {
            apply(window, view, stack)
        }
    }

    private fun apply(window: Window, view: View, stack: Stack) {
        val light = !stack.requests.last().darkBackground
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
