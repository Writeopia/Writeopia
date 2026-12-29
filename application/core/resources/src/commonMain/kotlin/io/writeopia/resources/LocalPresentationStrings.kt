package io.writeopia.resources

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import writeopia.application.core.resources.generated.resources.Res
import writeopia.application.core.resources.generated.resources.lp_add_slide
import writeopia.application.core.resources.generated.resources.lp_add_slide_after
import writeopia.application.core.resources.generated.resources.lp_add_text
import writeopia.application.core.resources.generated.resources.lp_author
import writeopia.application.core.resources.generated.resources.lp_badge_cloud
import writeopia.application.core.resources.generated.resources.lp_badge_local
import writeopia.application.core.resources.generated.resources.lp_card_name
import writeopia.application.core.resources.generated.resources.lp_card_ready
import writeopia.application.core.resources.generated.resources.lp_card_text
import writeopia.application.core.resources.generated.resources.lp_card_unfinished
import writeopia.application.core.resources.generated.resources.lp_card_writing
import writeopia.application.core.resources.generated.resources.lp_continue
import writeopia.application.core.resources.generated.resources.lp_creating
import writeopia.application.core.resources.generated.resources.lp_delete_slide
import writeopia.application.core.resources.generated.resources.lp_delete_text
import writeopia.application.core.resources.generated.resources.lp_delete_title
import writeopia.application.core.resources.generated.resources.lp_edit
import writeopia.application.core.resources.generated.resources.lp_edit_hint
import writeopia.application.core.resources.generated.resources.lp_edit_theme
import writeopia.application.core.resources.generated.resources.lp_edit_title
import writeopia.application.core.resources.generated.resources.lp_export
import writeopia.application.core.resources.generated.resources.lp_failed_title
import writeopia.application.core.resources.generated.resources.lp_image_add
import writeopia.application.core.resources.generated.resources.lp_image_background
import writeopia.application.core.resources.generated.resources.lp_image_describe
import writeopia.application.core.resources.generated.resources.lp_image_describe_hint
import writeopia.application.core.resources.generated.resources.lp_image_drop
import writeopia.application.core.resources.generated.resources.lp_image_none
import writeopia.application.core.resources.generated.resources.lp_image_paste
import writeopia.application.core.resources.generated.resources.lp_image_remove
import writeopia.application.core.resources.generated.resources.lp_image_replace
import writeopia.application.core.resources.generated.resources.lp_image_side
import writeopia.application.core.resources.generated.resources.lp_image_unreadable
import writeopia.application.core.resources.generated.resources.lp_move_down
import writeopia.application.core.resources.generated.resources.lp_move_up
import writeopia.application.core.resources.generated.resources.lp_not_answered
import writeopia.application.core.resources.generated.resources.lp_not_created
import writeopia.application.core.resources.generated.resources.lp_not_opened
import writeopia.application.core.resources.generated.resources.lp_not_planned
import writeopia.application.core.resources.generated.resources.lp_note
import writeopia.application.core.resources.generated.resources.lp_number
import writeopia.application.core.resources.generated.resources.lp_open_browser
import writeopia.application.core.resources.generated.resources.lp_opening
import writeopia.application.core.resources.generated.resources.lp_option_cloud
import writeopia.application.core.resources.generated.resources.lp_option_local
import writeopia.application.core.resources.generated.resources.lp_planning
import writeopia.application.core.resources.generated.resources.lp_point
import writeopia.application.core.resources.generated.resources.lp_presentation
import writeopia.application.core.resources.generated.resources.lp_quote
import writeopia.application.core.resources.generated.resources.lp_rewrite
import writeopia.application.core.resources.generated.resources.lp_rewrite_title
import writeopia.application.core.resources.generated.resources.lp_rewriting
import writeopia.application.core.resources.generated.resources.lp_setup
import writeopia.application.core.resources.generated.resources.lp_side_name
import writeopia.application.core.resources.generated.resources.lp_side_text
import writeopia.application.core.resources.generated.resources.lp_slide
import writeopia.application.core.resources.generated.resources.lp_slide_failed
import writeopia.application.core.resources.generated.resources.lp_slide_not_written
import writeopia.application.core.resources.generated.resources.lp_slide_options
import writeopia.application.core.resources.generated.resources.lp_slides_failed
import writeopia.application.core.resources.generated.resources.lp_step_name
import writeopia.application.core.resources.generated.resources.lp_step_text
import writeopia.application.core.resources.generated.resources.lp_stopped
import writeopia.application.core.resources.generated.resources.lp_subtitle
import writeopia.application.core.resources.generated.resources.lp_text
import writeopia.application.core.resources.generated.resources.lp_text_too_long
import writeopia.application.core.resources.generated.resources.lp_too_long
import writeopia.application.core.resources.generated.resources.lp_too_long_local
import writeopia.application.core.resources.generated.resources.lp_unreachable
import writeopia.application.core.resources.generated.resources.lp_wish
import writeopia.application.core.resources.generated.resources.lp_wish_hint
import writeopia.application.core.resources.generated.resources.lp_write
import writeopia.application.core.resources.generated.resources.lp_writing
import writeopia.application.core.resources.generated.resources.lp_writing_new

/** The texts of the presentations made on this computer, for the screens. */
object LocalPresentationStrings {
    @Composable
    fun waitingPlanning(): String = stringResource(Res.string.lp_planning)

    @Composable
    fun waitingOpening(): String = stringResource(Res.string.lp_opening)

    @Composable
    fun badgeCloud(): String = stringResource(Res.string.lp_badge_cloud)

    @Composable
    fun badgeLocal(): String = stringResource(Res.string.lp_badge_local)

    @Composable
    fun optionCloud(): String = stringResource(Res.string.lp_option_cloud)

    @Composable
    fun optionLocal(): String = stringResource(Res.string.lp_option_local)

    @Composable
    fun setup(): String = stringResource(Res.string.lp_setup)

    @Composable
    fun tooLongLocal(): String = stringResource(Res.string.lp_too_long_local)

    @Composable
    fun tooLong(): String = stringResource(Res.string.lp_too_long)

    @Composable
    fun note(): String = stringResource(Res.string.lp_note)

    @Composable
    fun notOpened(): String = stringResource(Res.string.lp_not_opened)

    @Composable
    fun cardReady(): String = stringResource(Res.string.lp_card_ready)

    @Composable
    fun cardWriting(): String = stringResource(Res.string.lp_card_writing)

    @Composable
    fun cardUnfinished(): String = stringResource(Res.string.lp_card_unfinished)

    @Composable
    fun edit(): String = stringResource(Res.string.lp_edit)

    @Composable
    fun openBrowser(): String = stringResource(Res.string.lp_open_browser)

    @Composable
    fun continueWriting(): String = stringResource(Res.string.lp_continue)

    @Composable
    fun export(): String = stringResource(Res.string.lp_export)

    @Composable
    fun deleteTitle(): String = stringResource(Res.string.lp_delete_title)

    @Composable
    fun deleteText(title: String): String = stringResource(Res.string.lp_delete_text, title)

    @Composable
    fun presentation(): String = stringResource(Res.string.lp_presentation)

    @Composable
    fun failedTitle(): String = stringResource(Res.string.lp_failed_title)

    @Composable
    fun editTitle(): String = stringResource(Res.string.lp_edit_title)

    @Composable
    fun editTheme(): String = stringResource(Res.string.lp_edit_theme)

    @Composable
    fun editHint(): String = stringResource(Res.string.lp_edit_hint)

    @Composable
    fun slide(number: Int): String = stringResource(Res.string.lp_slide, number)

    @Composable
    fun slideFailed(): String = stringResource(Res.string.lp_slide_failed)

    @Composable
    fun slideOptions(): String = stringResource(Res.string.lp_slide_options)

    @Composable
    fun moveUp(): String = stringResource(Res.string.lp_move_up)

    @Composable
    fun moveDown(): String = stringResource(Res.string.lp_move_down)

    @Composable
    fun addSlideAfter(): String = stringResource(Res.string.lp_add_slide_after)

    @Composable
    fun rewrite(): String = stringResource(Res.string.lp_rewrite)

    @Composable
    fun deleteSlide(): String = stringResource(Res.string.lp_delete_slide)

    @Composable
    fun addSlide(): String = stringResource(Res.string.lp_add_slide)

    @Composable
    fun rewriteTitle(): String = stringResource(Res.string.lp_rewrite_title)

    @Composable
    fun wish(): String = stringResource(Res.string.lp_wish)

    @Composable
    fun wishHint(): String = stringResource(Res.string.lp_wish_hint)

    @Composable
    fun write(): String = stringResource(Res.string.lp_write)

    @Composable
    fun textTooLong(length: Int, limit: Int): String = stringResource(Res.string.lp_text_too_long, length, limit)

    @Composable
    fun addText(): String = stringResource(Res.string.lp_add_text)

    @Composable
    fun subtitle(): String = stringResource(Res.string.lp_subtitle)

    @Composable
    fun text(): String = stringResource(Res.string.lp_text)

    @Composable
    fun number(): String = stringResource(Res.string.lp_number)

    @Composable
    fun quote(): String = stringResource(Res.string.lp_quote)

    @Composable
    fun author(): String = stringResource(Res.string.lp_author)

    @Composable
    fun point(number: Int): String = stringResource(Res.string.lp_point, number)

    @Composable
    fun stepName(number: Int): String = stringResource(Res.string.lp_step_name, number)

    @Composable
    fun stepText(number: Int): String = stringResource(Res.string.lp_step_text, number)

    @Composable
    fun cardName(number: Int): String = stringResource(Res.string.lp_card_name, number)

    @Composable
    fun cardText(number: Int): String = stringResource(Res.string.lp_card_text, number)

    @Composable
    fun sideName(number: Int): String = stringResource(Res.string.lp_side_name, number)

    @Composable
    fun sideText(number: Int): String = stringResource(Res.string.lp_side_text, number)

    @Composable
    fun imageDescribe(): String = stringResource(Res.string.lp_image_describe)

    @Composable
    fun imageDescribeHint(): String = stringResource(Res.string.lp_image_describe_hint)

    @Composable
    fun imageSide(): String = stringResource(Res.string.lp_image_side)

    @Composable
    fun imageBackground(): String = stringResource(Res.string.lp_image_background)

    @Composable
    fun imageReplace(): String = stringResource(Res.string.lp_image_replace)

    @Composable
    fun imageRemove(): String = stringResource(Res.string.lp_image_remove)

    @Composable
    fun imageAdd(): String = stringResource(Res.string.lp_image_add)

    @Composable
    fun imagePaste(): String = stringResource(Res.string.lp_image_paste)

    @Composable
    fun imageDrop(): String = stringResource(Res.string.lp_image_drop)

    @Composable
    fun imageNone(): String = stringResource(Res.string.lp_image_none)

    @Composable
    fun imageUnreadable(): String = stringResource(Res.string.lp_image_unreadable)

    @Composable
    fun stopped(): String = stringResource(Res.string.lp_stopped)
}

/** The ones needed outside a screen: the AI tasks and why they failed. */
object LocalPresentationTexts {
    suspend fun creating(): String = getString(Res.string.lp_creating)

    suspend fun planning(): String = getString(Res.string.lp_planning)

    suspend fun writing(number: Int, count: Int, title: String): String = getString(Res.string.lp_writing, number, count, title)

    suspend fun opening(): String = getString(Res.string.lp_opening)

    suspend fun rewriting(): String = getString(Res.string.lp_rewriting)

    suspend fun writingNew(): String = getString(Res.string.lp_writing_new)

    suspend fun unreachable(): String = getString(Res.string.lp_unreachable)

    suspend fun notAnswered(): String = getString(Res.string.lp_not_answered)

    suspend fun notPlanned(): String = getString(Res.string.lp_not_planned)

    suspend fun slideNotWritten(): String = getString(Res.string.lp_slide_not_written)

    suspend fun notCreated(): String = getString(Res.string.lp_not_created)

    suspend fun stopped(): String = getString(Res.string.lp_stopped)

    suspend fun slidesFailed(count: Int): String = getPluralString(Res.plurals.lp_slides_failed, count, count)
}
