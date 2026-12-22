package io.writeopia.notemenu.ui.screen.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.date.formatRelativeTime
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.theme.WriteopiaTheme

/** The icons of a row, with the space around them that can be pressed. */
internal val ROW_ICON_BUTTON_SIZE = 32.dp

/** Room for the drag handle, drawn over the start of the row where there is a mouse. */
private val DRAG_HANDLE_WIDTH = 18.dp

/**
 * A folder, a document or a presentation as a row of the list, like the rows of the native apps:
 * the icon, the title over one line of [subtitle], and when it was last changed.
 */
@Composable
internal fun ItemRow(
    title: String,
    subtitle: String,
    lastUpdatedAt: Long,
    isFavorite: Boolean,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    isSynced: Boolean = true,
    action: @Composable () -> Unit = {},
) {
    val dragHandleWidth = if (LocalPlatform.current.isMobile()) 0.dp else DRAG_HANDLE_WIDTH

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 8.dp + dragHandleWidth, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        icon()

        Column(modifier = Modifier.weight(1F)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    modifier = Modifier.weight(1F, fill = false).then(titleModifier),
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isFavorite) {
                    Icon(
                        modifier = Modifier.size(14.dp),
                        imageVector = WrIcons.favorites,
                        contentDescription = "Favorite",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (!isSynced) {
                    Icon(
                        modifier = Modifier.size(14.dp),
                        imageVector = WrIcons.cloudSync,
                        contentDescription = "Cloud upload",
                        tint = WriteopiaTheme.colorScheme.textLighter
                    )
                }
            }

            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = WriteopiaTheme.colorScheme.textLighter,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (lastUpdatedAt > 0) {
            Text(
                text = formatRelativeTime(lastUpdatedAt),
                style = MaterialTheme.typography.bodySmall,
                color = WriteopiaTheme.colorScheme.textLighter,
                maxLines = 1
            )
        }

        action()
    }
}

/** The first line of text of the document after its title; empty when there is none. */
internal fun MenuItemUi.DocumentUi.previewSnippet(): String =
    preview.firstOrNull { step ->
        step.type.number != StoryTypes.TITLE.type.number && !step.text.isNullOrBlank()
    }?.text?.lineSequence()?.firstOrNull { line -> line.isNotBlank() }?.trim().orEmpty()
