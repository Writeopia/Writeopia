package io.writeopia.auth.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import io.writeopia.auth.register.RegisterViewModel
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.buttons.WrButtonSize
import io.writeopia.designsystem.cards.wrElevation
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/** "New workspace": the name of a team workspace to create, 3 to 30 characters. */
@Composable
fun CreateWorkspaceDialog(
    createWorkspaceState: StateFlow<ResultData<Unit>>,
    onCreateWorkspace: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var workspaceName by remember { mutableStateOf("") }
    var tooShort by remember { mutableStateOf(false) }
    val createState by createWorkspaceState.collectAsState()
    val isLoading = createState is ResultData.Loading

    LaunchedEffect(createState) {
        if (createState is ResultData.Complete) onDismiss()
    }

    fun create() {
        val name = workspaceName.trim()
        if (!RegisterViewModel.isValidWorkspaceName(name)) {
            tooShort = true
            return
        }
        onCreateWorkspace(name)
    }

    Dialog(onDismissRequest = { if (!isLoading) onDismiss() }) {
        val shape = RoundedCornerShape(WrRadii.xl)

        Column(
            modifier = modifier
                .widthIn(max = WrSizes.dialogSm)
                .fillMaxWidth()
                .wrElevation(shape, raised = false)
                .background(WriteopiaTheme.palette.bgRaised, shape)
                .padding(WrSpacing.s300),
            verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)
        ) {
            WrTitleBlock(
                title = WrStrings.obNewWorkspace(),
                subtitle = WrStrings.obNewWorkspaceMessage(),
                titleStyle = WrTypography.headingMedium
            )

            WrField(label = WrStrings.name()) {
                WrTextField(
                    value = workspaceName,
                    onValueChange = {
                        workspaceName = it
                        tooShort = false
                    },
                    placeholder = WrStrings.name(),
                    leadingIcon = WrIcons.group,
                    enabled = !isLoading,
                    imeAction = ImeAction.Done,
                    onImeAction = ::create,
                    modifier = Modifier.testTag("Workspace.newName")
                )
            }

            WrErrorText(
                when {
                    tooShort -> WrStrings.obWorkspaceNameLength()
                    createState is ResultData.Error -> WrStrings.obCouldNotCreateWorkspace()
                    else -> null
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = WrSpacing.s100),
                horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100, androidx.compose.ui.Alignment.End)
            ) {
                WrButton(
                    text = WrStrings.cancel(),
                    onClick = onDismiss,
                    kind = WrButtonKind.GHOST,
                    size = WrButtonSize.MEDIUM,
                    enabled = !isLoading
                )
                WrButton(
                    text = WrStrings.create(),
                    onClick = ::create,
                    kind = WrButtonKind.PRIMARY,
                    size = WrButtonSize.MEDIUM,
                    enabled = workspaceName.isNotBlank() || isLoading,
                    isLoading = isLoading,
                    modifier = Modifier.testTag("Workspace.create")
                )
            }
        }
    }
}
