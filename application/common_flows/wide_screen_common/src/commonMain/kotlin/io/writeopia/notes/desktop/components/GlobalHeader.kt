package io.writeopia.notes.desktop.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.PlatformIcons
import io.writeopia.notemenu.ui.screen.configuration.modifier.icon

/**
 * The top bar of the window: the back arrow and, on the desktop, the tabs. The folder path is
 * not here: each folder screen shows its own breadcrumb, like the native apps.
 */
@Composable
fun GlobalHeader(
    /** The active tab's controller, read when clicked: tabs change it. */
    navigationController: () -> NavHostController?,
    toggleMaxScreen: () -> Unit,
    /** The tab strip, in the rest of the bar; null where there are no tabs (the web). */
    tabs: (@Composable RowScope.() -> Unit)? = null,
) {
    val platform = LocalPlatform.current

    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 36.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onDoubleClick = toggleMaxScreen,
                onClick = {}
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Only show navigation arrows on desktop, not on web
        if (platform == PlatformType.DESKTOP) {
            Icon(
                modifier = Modifier.icon {
                    val controller = navigationController()
                    if (controller?.previousBackStackEntry != null) {
                        controller.navigateUp()
                    }
                },
                imageVector = PlatformIcons.backArrowMobile,
                contentDescription = "Navigate back",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        tabs?.invoke(this)
    }
}
