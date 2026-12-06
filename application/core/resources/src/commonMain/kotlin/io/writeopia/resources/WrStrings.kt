package io.writeopia.resources

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import writeopia.application.core.resources.generated.resources.claude_code_writing
import writeopia.application.core.resources.generated.resources.claude_code_working
import writeopia.application.core.resources.generated.resources.claude_code_stop
import writeopia.application.core.resources.generated.resources.claude_code_title
import writeopia.application.core.resources.generated.resources.claude_code_description
import writeopia.application.core.resources.generated.resources.claude_code_privacy
import writeopia.application.core.resources.generated.resources.claude_code_enable
import writeopia.application.core.resources.generated.resources.claude_code_command_hint
import writeopia.application.core.resources.generated.resources.claude_code_copy
import writeopia.application.core.resources.generated.resources.claude_code_copied
import writeopia.application.core.resources.generated.resources.Res
import writeopia.application.core.resources.generated.resources.onboarding_requirement_met
import writeopia.application.core.resources.generated.resources.onboarding_requirement_not_met
import writeopia.application.core.resources.generated.resources.onboarding_show_password
import writeopia.application.core.resources.generated.resources.onboarding_hide_password
import writeopia.application.core.resources.generated.resources.onboarding_choose_space_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_private_space
import writeopia.application.core.resources.generated.resources.onboarding_open_space
import writeopia.application.core.resources.generated.resources.onboarding_private_space_description
import writeopia.application.core.resources.generated.resources.onboarding_open_space_description
import writeopia.application.core.resources.generated.resources.onboarding_status_offline
import writeopia.application.core.resources.generated.resources.onboarding_status_connected
import writeopia.application.core.resources.generated.resources.onboarding_enter_private_space
import writeopia.application.core.resources.generated.resources.onboarding_enter_open_space
import writeopia.application.core.resources.generated.resources.onboarding_no_account_needed
import writeopia.application.core.resources.generated.resources.onboarding_sign_in_or_create
import writeopia.application.core.resources.generated.resources.onboarding_welcome_back
import writeopia.application.core.resources.generated.resources.onboarding_welcome_back_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_register_email_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_send_code
import writeopia.application.core.resources.generated.resources.onboarding_register_code_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_code
import writeopia.application.core.resources.generated.resources.onboarding_verify_code
import writeopia.application.core.resources.generated.resources.onboarding_resend_code_in
import writeopia.application.core.resources.generated.resources.onboarding_register_details_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_team_workspace_name
import writeopia.application.core.resources.generated.resources.onboarding_confirm_email_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_confirmation_code
import writeopia.application.core.resources.generated.resources.onboarding_forgot_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_check_inbox
import writeopia.application.core.resources.generated.resources.onboarding_forgot_code_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_reset_password_action
import writeopia.application.core.resources.generated.resources.onboarding_paywall_title
import writeopia.application.core.resources.generated.resources.onboarding_sign_out
import writeopia.application.core.resources.generated.resources.onboarding_sign_out_question
import writeopia.application.core.resources.generated.resources.onboarding_try_again
import writeopia.application.core.resources.generated.resources.onboarding_choose_workspace
import writeopia.application.core.resources.generated.resources.onboarding_choose_workspace_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_loading_workspaces
import writeopia.application.core.resources.generated.resources.onboarding_new_workspace
import writeopia.application.core.resources.generated.resources.onboarding_new_workspace_message
import writeopia.application.core.resources.generated.resources.onboarding_no_team_title
import writeopia.application.core.resources.generated.resources.onboarding_workspace_documents
import writeopia.application.core.resources.generated.resources.onboarding_bringing_documents
import writeopia.application.core.resources.generated.resources.onboarding_sync_subtitle
import writeopia.application.core.resources.generated.resources.onboarding_sync_failed_title
import writeopia.application.core.resources.generated.resources.onboarding_sync_failed_subtitle
import writeopia.application.core.resources.generated.resources.accent_color
import writeopia.application.core.resources.generated.resources.settings_workspace_content
import writeopia.application.core.resources.generated.resources.settings_tags
import writeopia.application.core.resources.generated.resources.settings_header_images
import writeopia.application.core.resources.generated.resources.settings_header_images_description
import writeopia.application.core.resources.generated.resources.settings_header_images_empty
import writeopia.application.core.resources.generated.resources.settings_header_images_offline
import writeopia.application.core.resources.generated.resources.settings_header_images_failed
import writeopia.application.core.resources.generated.resources.settings_header_image_delete_title
import writeopia.application.core.resources.generated.resources.settings_header_image_delete_message
import writeopia.application.core.resources.generated.resources.settings_header_image_delete_failed
import writeopia.application.core.resources.generated.resources.settings_tags_description
import writeopia.application.core.resources.generated.resources.settings_tags_empty
import writeopia.application.core.resources.generated.resources.settings_tag_new
import writeopia.application.core.resources.generated.resources.settings_tag_edit
import writeopia.application.core.resources.generated.resources.settings_tag_delete_title
import writeopia.application.core.resources.generated.resources.settings_tag_delete_message
import writeopia.application.core.resources.generated.resources.settings_tag_name_taken
import writeopia.application.core.resources.generated.resources.drawing_options_title
import writeopia.application.core.resources.generated.resources.drawing_convert_to_equation
import writeopia.application.core.resources.generated.resources.drawing_convert_explanation
import writeopia.application.core.resources.generated.resources.drawing_converting
import writeopia.application.core.resources.generated.resources.drawing_convert_failed
import writeopia.application.core.resources.generated.resources.drawing_convert_retry
import writeopia.application.core.resources.generated.resources.equation_cloud_ai_unavailable
import writeopia.application.core.resources.generated.resources.equation_edit_title
import writeopia.application.core.resources.generated.resources.equation_latex_hint
import writeopia.application.core.resources.generated.resources.equation_rendering
import writeopia.application.core.resources.generated.resources.equation_render_failed
import writeopia.application.core.resources.generated.resources.workspace_sync_title
import writeopia.application.core.resources.generated.resources.workspace_sync_in_background
import writeopia.application.core.resources.generated.resources.workspace_sync_continue
import writeopia.application.core.resources.generated.resources.writing_suggestions
import writeopia.application.core.resources.generated.resources.writing_suggestion_apply
import writeopia.application.core.resources.generated.resources.writing_suggestion_code_block
import writeopia.application.core.resources.generated.resources.writing_suggestion_list
import writeopia.application.core.resources.generated.resources.writing_suggestion_check_list
import writeopia.application.core.resources.generated.resources.writing_suggestion_new_document_link
import writeopia.application.core.resources.generated.resources.writing_suggestion_image
import writeopia.application.core.resources.generated.resources.writing_suggestions_badge
import writeopia.application.core.resources.generated.resources.writing_suggestions_hide
import writeopia.application.core.resources.generated.resources.writing_suggestions_show
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_body
import writeopia.application.core.resources.generated.resources.writing_suggestion_folder
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_creating
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_loading
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_new_folder
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_none
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_not_now
import writeopia.application.core.resources.generated.resources.document_tag_add_dialog_title
import writeopia.application.core.resources.generated.resources.document_tag_add_existing
import writeopia.application.core.resources.generated.resources.document_tag_add_new
import writeopia.application.core.resources.generated.resources.document_tag_add_no_match
import writeopia.application.core.resources.generated.resources.document_tag_add_empty
import writeopia.application.core.resources.generated.resources.document_tag_add_search
import writeopia.application.core.resources.generated.resources.document_tag_ai_failed
import writeopia.application.core.resources.generated.resources.document_tag_cancel
import writeopia.application.core.resources.generated.resources.document_tag_create
import writeopia.application.core.resources.generated.resources.document_tag_create_with_ai
import writeopia.application.core.resources.generated.resources.document_tag_creating_with_ai
import writeopia.application.core.resources.generated.resources.document_tag_description
import writeopia.application.core.resources.generated.resources.document_tag_name
import writeopia.application.core.resources.generated.resources.document_tags_add
import writeopia.application.core.resources.generated.resources.document_tags_dialog_empty
import writeopia.application.core.resources.generated.resources.document_tags_dialog_title
import writeopia.application.core.resources.generated.resources.document_tags_none
import writeopia.application.core.resources.generated.resources.document_tags_more
import writeopia.application.core.resources.generated.resources.graph_grouping_folders
import writeopia.application.core.resources.generated.resources.tag_screen_empty
import writeopia.application.core.resources.generated.resources.folder_screen_create_note
import writeopia.application.core.resources.generated.resources.folder_screen_empty
import writeopia.application.core.resources.generated.resources.documents_graph
import writeopia.application.core.resources.generated.resources.graph_section
import writeopia.application.core.resources.generated.resources.untitled
import writeopia.application.core.resources.generated.resources.undo
import writeopia.application.core.resources.generated.resources.moved_item_to_folder
import writeopia.application.core.resources.generated.resources.moved_items_to_folder
import writeopia.application.core.resources.generated.resources.graph_card_kind_document
import writeopia.application.core.resources.generated.resources.graph_card_kind_folder
import writeopia.application.core.resources.generated.resources.graph_card_kind_tag
import writeopia.application.core.resources.generated.resources.graph_card_updated
import writeopia.application.core.resources.generated.resources.graph_card_in_folder
import writeopia.application.core.resources.generated.resources.graph_card_at_root
import writeopia.application.core.resources.generated.resources.graph_card_tags
import writeopia.application.core.resources.generated.resources.graph_card_no_tags
import writeopia.application.core.resources.generated.resources.graph_card_folder_contents
import writeopia.application.core.resources.generated.resources.graph_card_documents_count
import writeopia.application.core.resources.generated.resources.graph_card_open_document
import writeopia.application.core.resources.generated.resources.graph_card_open_folder
import writeopia.application.core.resources.generated.resources.graph_card_show_documents
import writeopia.application.core.resources.generated.resources.document_tags_remove
import writeopia.application.core.resources.generated.resources.document_tags_title
import writeopia.application.core.resources.generated.resources.document_tags_view
import writeopia.application.core.resources.generated.resources.writing_suggestion_tags
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_add
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_body
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_creating
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_loading
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_new_tag
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_no_catalogue
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_none
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_not_now
import writeopia.application.core.resources.generated.resources.writing_tag_dialog_title
import writeopia.application.core.resources.generated.resources.writing_folder_dialog_title
import writeopia.application.core.resources.generated.resources.writing_suggestion_drawing
import writeopia.application.core.resources.generated.resources.writing_suggestion_spreadsheet
import writeopia.application.core.resources.generated.resources.writing_suggestion_section_heading
import writeopia.application.core.resources.generated.resources.writing_suggestion_document_title
import writeopia.application.core.resources.generated.resources.writing_suggestion_callout
import writeopia.application.core.resources.generated.resources.writing_suggestion_tldr
import writeopia.application.core.resources.generated.resources.writing_suggestion_conclusion
import writeopia.application.core.resources.generated.resources.account
import writeopia.application.core.resources.generated.resources.account_deletion_started_description
import writeopia.application.core.resources.generated.resources.account_deletion_started_title
import writeopia.application.core.resources.generated.resources.action_points
import writeopia.application.core.resources.generated.resources.actions
import writeopia.application.core.resources.generated.resources.add
import writeopia.application.core.resources.generated.resources.add_to_team
import writeopia.application.core.resources.generated.resources.ai
import writeopia.application.core.resources.generated.resources.ai_explanation
import writeopia.application.core.resources.generated.resources.ai_model
import writeopia.application.core.resources.generated.resources.cloud_ai
import writeopia.application.core.resources.generated.resources.cloud_ai_usage
import writeopia.application.core.resources.generated.resources.run_ai_with
import writeopia.application.core.resources.generated.resources.ai_provider_cloud_hint
import writeopia.application.core.resources.generated.resources.ai_provider_cloud_offline_only_hint
import writeopia.application.core.resources.generated.resources.ai_provider_local_hint
import writeopia.application.core.resources.generated.resources.ai_provider_local_unconfigured_hint
import writeopia.application.core.resources.generated.resources.ai_provider_local_unconfigured_offline_hint
import writeopia.application.core.resources.generated.resources.continue_with_google
import writeopia.application.core.resources.generated.resources.create_an_account
import writeopia.application.core.resources.generated.resources.new_to_writeopia
import writeopia.application.core.resources.generated.resources.google_signup_message
import writeopia.application.core.resources.generated.resources.google_signup_title
import writeopia.application.core.resources.generated.resources.current_month_usage
import writeopia.application.core.resources.generated.resources.error_loading_usage
import writeopia.application.core.resources.generated.resources.input_tokens
import writeopia.application.core.resources.generated.resources.loading_usage
import writeopia.application.core.resources.generated.resources.monthly_quota
import writeopia.application.core.resources.generated.resources.no_usage_data
import writeopia.application.core.resources.generated.resources.output_tokens
import writeopia.application.core.resources.generated.resources.requests
import writeopia.application.core.resources.generated.resources.tokens_used
import writeopia.application.core.resources.generated.resources.total_tokens
import writeopia.application.core.resources.generated.resources.are_you_sure
import writeopia.application.core.resources.generated.resources.arrangement
import writeopia.application.core.resources.generated.resources.ask_ai
import writeopia.application.core.resources.generated.resources.quick_actions
import writeopia.application.core.resources.generated.resources.ai_command
import writeopia.application.core.resources.generated.resources.ai_command_hint
import writeopia.application.core.resources.generated.resources.ai_command_run
import writeopia.application.core.resources.generated.resources.quick_actions_cursor_hint
import writeopia.application.core.resources.generated.resources.auto_configure_local_ai
import writeopia.application.core.resources.generated.resources.auto_configure_local_ai_error
import writeopia.application.core.resources.generated.resources.auto_configure_local_ai_success
import writeopia.application.core.resources.generated.resources.available_models
import writeopia.application.core.resources.generated.resources.box
import writeopia.application.core.resources.generated.resources.card
import writeopia.application.core.resources.generated.resources.cancel
import writeopia.application.core.resources.generated.resources.change_workspace
import writeopia.application.core.resources.generated.resources.choose_your_model
import writeopia.application.core.resources.generated.resources.close
import writeopia.application.core.resources.generated.resources.color_theme
import writeopia.application.core.resources.generated.resources.company
import writeopia.application.core.resources.generated.resources.confirm
import writeopia.application.core.resources.generated.resources.confirmation_delete_multiple_items
import writeopia.application.core.resources.generated.resources.content
import writeopia.application.core.resources.generated.resources.copy_note
import writeopia.application.core.resources.generated.resources.create_account
import writeopia.application.core.resources.generated.resources.terms_agree_prefix
import writeopia.application.core.resources.generated.resources.terms_of_service
import writeopia.application.core.resources.generated.resources.terms_agree_and
import writeopia.application.core.resources.generated.resources.privacy_policy
import writeopia.application.core.resources.generated.resources.legal_load_error
import writeopia.application.core.resources.generated.resources.legal_effective
import writeopia.application.core.resources.generated.resources.paywall_message
import writeopia.application.core.resources.generated.resources.paywall_price
import writeopia.application.core.resources.generated.resources.paywall_check_again
import writeopia.application.core.resources.generated.resources.paywall_checking
import writeopia.application.core.resources.generated.resources.paywall_error
import writeopia.application.core.resources.generated.resources.paywall_still_not_premium
import writeopia.application.core.resources.generated.resources.paywall_free_title
import writeopia.application.core.resources.generated.resources.paywall_free_web
import writeopia.application.core.resources.generated.resources.paywall_download_apps
import writeopia.application.core.resources.generated.resources.paywall_benefit_sync
import writeopia.application.core.resources.generated.resources.paywall_benefit_sync_desc
import writeopia.application.core.resources.generated.resources.paywall_benefit_ai
import writeopia.application.core.resources.generated.resources.paywall_benefit_ai_desc
import writeopia.application.core.resources.generated.resources.paywall_benefit_team
import writeopia.application.core.resources.generated.resources.paywall_benefit_team_desc
import writeopia.application.core.resources.generated.resources.paywall_benefit_backup
import writeopia.application.core.resources.generated.resources.paywall_benefit_backup_desc
import writeopia.application.core.resources.generated.resources.create_your_account
import writeopia.application.core.resources.generated.resources.dark_theme
import writeopia.application.core.resources.generated.resources.decoration
import writeopia.application.core.resources.generated.resources.delete
import writeopia.application.core.resources.generated.resources.delete_account
import writeopia.application.core.resources.generated.resources.delete_account_failed
import writeopia.application.core.resources.generated.resources.dismiss
import writeopia.application.core.resources.generated.resources.document
import writeopia.application.core.resources.generated.resources.download_model
import writeopia.application.core.resources.generated.resources.download_models
import writeopia.application.core.resources.generated.resources.download_update
import writeopia.application.core.resources.generated.resources.update_check_failed
import writeopia.application.core.resources.generated.resources.update_open_failed
import writeopia.application.core.resources.generated.resources.email
import writeopia.application.core.resources.generated.resources.email_or_username
import writeopia.application.core.resources.generated.resources.email_to_confirm
import writeopia.application.core.resources.generated.resources.error_loading_teams
import writeopia.application.core.resources.generated.resources.error_loading_workspaces
import writeopia.application.core.resources.generated.resources.error_model_download
import writeopia.application.core.resources.generated.resources.error_requesting_models
import writeopia.application.core.resources.generated.resources.export
import writeopia.application.core.resources.generated.resources.export_json
import writeopia.application.core.resources.generated.resources.export_markdown
import writeopia.application.core.resources.generated.resources.export_txt
import writeopia.application.core.resources.generated.resources.favorite
import writeopia.application.core.resources.generated.resources.favorites
import writeopia.application.core.resources.generated.resources.folder
import writeopia.application.core.resources.generated.resources.font
import writeopia.application.core.resources.generated.resources.appearance
import writeopia.application.core.resources.generated.resources.general
import writeopia.application.core.resources.generated.resources.heading
import writeopia.application.core.resources.generated.resources.highlight
import writeopia.application.core.resources.generated.resources.home
import writeopia.application.core.resources.generated.resources.image
import writeopia.application.core.resources.generated.resources.import_file
import writeopia.application.core.resources.generated.resources.insert
import writeopia.application.core.resources.generated.resources.json
import writeopia.application.core.resources.generated.resources.last_created
import writeopia.application.core.resources.generated.resources.last_updated
import writeopia.application.core.resources.generated.resources.later
import writeopia.application.core.resources.generated.resources.light_theme
import writeopia.application.core.resources.generated.resources.links
import writeopia.application.core.resources.generated.resources.local_folder
import writeopia.application.core.resources.generated.resources.lock_document
import writeopia.application.core.resources.generated.resources.document_icon
import writeopia.application.core.resources.generated.resources.document_icon_title
import writeopia.application.core.resources.generated.resources.document_icon_remove
import writeopia.application.core.resources.generated.resources.logout
import writeopia.application.core.resources.generated.resources.signing_out
import writeopia.application.core.resources.generated.resources.manage_teams
import writeopia.application.core.resources.generated.resources.markdown
import writeopia.application.core.resources.generated.resources.move_to
import writeopia.application.core.resources.generated.resources.move_to_home
import writeopia.application.core.resources.generated.resources.back
import writeopia.application.core.resources.generated.resources.move
import writeopia.application.core.resources.generated.resources.move_here
import writeopia.application.core.resources.generated.resources.move_already_here
import writeopia.application.core.resources.generated.resources.move_items_are_here
import writeopia.application.core.resources.generated.resources.move_location_current
import writeopia.application.core.resources.generated.resources.move_location_hint
import writeopia.application.core.resources.generated.resources.move_no_folders_here
import writeopia.application.core.resources.generated.resources.move_no_folders_found
import writeopia.application.core.resources.generated.resources.move_error_loading_folders
import writeopia.application.core.resources.generated.resources.search_folders
import writeopia.application.core.resources.generated.resources.move_selection_confirmation
import writeopia.application.core.resources.generated.resources.name
import writeopia.application.core.resources.generated.resources.new_password
import writeopia.application.core.resources.generated.resources.new_version_available
import writeopia.application.core.resources.generated.resources.no_models
import writeopia.application.core.resources.generated.resources.notes_will_be_deleted
import writeopia.application.core.resources.generated.resources.ok
import writeopia.application.core.resources.generated.resources.local_ai
import writeopia.application.core.resources.generated.resources.local_ai_setup_description
import writeopia.application.core.resources.generated.resources.local_ai_setup_title
import writeopia.application.core.resources.generated.resources.continue_to_app
import writeopia.application.core.resources.generated.resources.local_folder_description
import writeopia.application.core.resources.generated.resources.local_folder_setup_description
import writeopia.application.core.resources.generated.resources.local_folder_setup_title
import writeopia.application.core.resources.generated.resources.or_word
import writeopia.application.core.resources.generated.resources.page
import writeopia.application.core.resources.generated.resources.page_card
import writeopia.application.core.resources.generated.resources.page_link
import writeopia.application.core.resources.generated.resources.password
import writeopia.application.core.resources.generated.resources.reset_password
import writeopia.application.core.resources.generated.resources.recent
import writeopia.application.core.resources.generated.resources.repeat_password
import writeopia.application.core.resources.generated.resources.retry
import writeopia.application.core.resources.generated.resources.search
import writeopia.application.core.resources.generated.resources.search_no_results
import writeopia.application.core.resources.generated.resources.settings
import writeopia.application.core.resources.generated.resources.sign_in
import writeopia.application.core.resources.generated.resources.sort_by_creation
import writeopia.application.core.resources.generated.resources.sort_by_name
import writeopia.application.core.resources.generated.resources.sort_by_update
import writeopia.application.core.resources.generated.resources.sorting
import writeopia.application.core.resources.generated.resources.subtitle
import writeopia.application.core.resources.generated.resources.suggestions
import writeopia.application.core.resources.generated.resources.summarize
import writeopia.application.core.resources.generated.resources.system_theme
import writeopia.application.core.resources.generated.resources.dynamic_color
import writeopia.application.core.resources.generated.resources.tap_to_start
import writeopia.application.core.resources.generated.resources.teams
import writeopia.application.core.resources.generated.resources.text
import writeopia.application.core.resources.generated.resources.title
import writeopia.application.core.resources.generated.resources.type_new_password
import writeopia.application.core.resources.generated.resources.update_available
import writeopia.application.core.resources.generated.resources.url
import writeopia.application.core.resources.generated.resources.username
import writeopia.application.core.resources.generated.resources.version
import writeopia.application.core.resources.generated.resources.workspaceName
import writeopia.application.core.resources.generated.resources.you_are_offline
import writeopia.application.core.resources.generated.resources.choose_your_space
import writeopia.application.core.resources.generated.resources.where_writing_today
import writeopia.application.core.resources.generated.resources.private_space_title
import writeopia.application.core.resources.generated.resources.open_space_title
import writeopia.application.core.resources.generated.resources.switch_space
import writeopia.application.core.resources.generated.resources.user_email
import writeopia.application.core.resources.generated.resources.your_teams
import writeopia.application.core.resources.generated.resources.drawing
import writeopia.application.core.resources.generated.resources.login_failed
import writeopia.application.core.resources.generated.resources.new_drawing
import writeopia.application.core.resources.generated.resources.registration_failed
import writeopia.application.core.resources.generated.resources.username_taken
import writeopia.application.core.resources.generated.resources.verify_your_email
import writeopia.application.core.resources.generated.resources.verification_code_failed
import writeopia.application.core.resources.generated.resources.confirm_your_email
import writeopia.application.core.resources.generated.resources.resend_code
import writeopia.application.core.resources.generated.resources.invalid_code
import writeopia.application.core.resources.generated.resources.forgot_password
import writeopia.application.core.resources.generated.resources.password_reset_success
import writeopia.application.core.resources.generated.resources.create_workspace
import writeopia.application.core.resources.generated.resources.create
import writeopia.application.core.resources.generated.resources.create_workspace_failed
import writeopia.application.core.resources.generated.resources.add_user_to_workspace
import writeopia.application.core.resources.generated.resources.search_by_username
import writeopia.application.core.resources.generated.resources.enter_at_least_2_chars
import writeopia.application.core.resources.generated.resources.no_users_found
import writeopia.application.core.resources.generated.resources.failed_to_search_users
import writeopia.application.core.resources.generated.resources.enter_username_to_search
import writeopia.application.core.resources.generated.resources.select_role
import writeopia.application.core.resources.generated.resources.role_editor_description
import writeopia.application.core.resources.generated.resources.role_admin_description
import writeopia.application.core.resources.generated.resources.user_already_in_workspace
import writeopia.application.core.resources.generated.resources.failed_to_add_user
import writeopia.application.core.resources.generated.resources.edit_user_role
import writeopia.application.core.resources.generated.resources.current_role
import writeopia.application.core.resources.generated.resources.failed_to_update_role
import writeopia.application.core.resources.generated.resources.workspace_must_have_admin
import writeopia.application.core.resources.generated.resources.save
import writeopia.application.core.resources.generated.resources.publish
import writeopia.application.core.resources.generated.resources.unpublish
import writeopia.application.core.resources.generated.resources.publish_to_web
import writeopia.application.core.resources.generated.resources.view_site
import writeopia.application.core.resources.generated.resources.copy_link
import writeopia.application.core.resources.generated.resources.link_copied
import writeopia.application.core.resources.generated.resources.apply_to
import writeopia.application.core.resources.generated.resources.selected_lines
import writeopia.application.core.resources.generated.resources.cursor
import writeopia.application.core.resources.generated.resources.select_lines_first
import writeopia.application.core.resources.generated.resources.premium_feature
import writeopia.application.core.resources.generated.resources.premium_feature_message
import writeopia.application.core.resources.generated.resources.export_workspace
import writeopia.application.core.resources.generated.resources.export_workspace_description
import writeopia.application.core.resources.generated.resources.select_workspace_to_export
import writeopia.application.core.resources.generated.resources.export_started
import writeopia.application.core.resources.generated.resources.export_failed
import writeopia.application.core.resources.generated.resources.start_export
import writeopia.application.core.resources.generated.resources.password_weak
import writeopia.application.core.resources.generated.resources.password_medium
import writeopia.application.core.resources.generated.resources.password_strong
import writeopia.application.core.resources.generated.resources.password_req_min_length
import writeopia.application.core.resources.generated.resources.password_req_special_char
import writeopia.application.core.resources.generated.resources.manual_configuration
import writeopia.application.core.resources.generated.resources.detecting_local_ai
import writeopia.application.core.resources.generated.resources.configure_local_ai
import writeopia.application.core.resources.generated.resources.select_provider
import writeopia.application.core.resources.generated.resources.select_model_tier
import writeopia.application.core.resources.generated.resources.download_and_configure
import writeopia.application.core.resources.generated.resources.configuration_failed
import writeopia.application.core.resources.generated.resources.provider_available
import writeopia.application.core.resources.generated.resources.provider_not_detected
import writeopia.application.core.resources.generated.resources.error_no_provider_detected
import writeopia.application.core.resources.generated.resources.error_fetch_config
import writeopia.application.core.resources.generated.resources.error_download_model
import writeopia.application.core.resources.generated.resources.ai_configured
import writeopia.application.core.resources.generated.resources.ai_not_configured
import writeopia.application.core.resources.generated.resources.task_cancelled
import writeopia.application.core.resources.generated.resources.unknown_error
import writeopia.application.core.resources.generated.resources.model_tier_light
import writeopia.application.core.resources.generated.resources.model_tier_light_description
import writeopia.application.core.resources.generated.resources.model_tier_medium
import writeopia.application.core.resources.generated.resources.model_tier_medium_description
import writeopia.application.core.resources.generated.resources.model_tier_heavy
import writeopia.application.core.resources.generated.resources.model_tier_heavy_description
import writeopia.application.core.resources.generated.resources.add_comment
import writeopia.application.core.resources.generated.resources.comment
import writeopia.application.core.resources.generated.resources.comments_count
import writeopia.application.core.resources.generated.resources.delete_thread
import writeopia.application.core.resources.generated.resources.reply
import writeopia.application.core.resources.generated.resources.header_title
import writeopia.application.core.resources.generated.resources.header_colors
import writeopia.application.core.resources.generated.resources.header_images
import writeopia.application.core.resources.generated.resources.header_generate_image
import writeopia.application.core.resources.generated.resources.header_image_instructions_hint
import writeopia.application.core.resources.generated.resources.header_generating_image
import writeopia.application.core.resources.generated.resources.header_use_image
import writeopia.application.core.resources.generated.resources.header_try_another
import writeopia.application.core.resources.generated.resources.header_discard
import writeopia.application.core.resources.generated.resources.header_image_failed
import writeopia.application.core.resources.generated.resources.header_image_cost
import writeopia.application.core.resources.generated.resources.header_image_save_failed

object WrStrings {

    @Composable
    fun search() = stringResource(Res.string.search)

    @Composable
    fun searchNoResults() = stringResource(Res.string.search_no_results)

    @Composable
    fun home() = stringResource(Res.string.home)

    @Composable
    fun favorites() = stringResource(Res.string.favorites)

    @Composable
    fun settings() = stringResource(Res.string.settings)

    @Composable
    fun folder() = stringResource(Res.string.folder)

    @Composable
    fun recent() = stringResource(Res.string.recent)

    @Composable
    fun colorTheme() = stringResource(Res.string.color_theme)

    @Composable
    fun accentColor() = stringResource(Res.string.accent_color)

    @Composable
    fun localFolder() = stringResource(Res.string.local_folder)

    @Composable
    fun localAi() = stringResource(Res.string.local_ai)

    @Composable
    fun autoConfigureLocalAi() = stringResource(Res.string.auto_configure_local_ai)

    @Composable
    fun autoConfigureLocalAiSuccess() = stringResource(Res.string.auto_configure_local_ai_success)

    @Composable
    fun autoConfigureLocalAiError() = stringResource(Res.string.auto_configure_local_ai_error)

    @Composable
    fun url() = stringResource(Res.string.url)

    @Composable
    fun availableModels() = stringResource(Res.string.available_models)

    @Composable
    fun noModelsFound() = stringResource(Res.string.no_models)

    @Composable
    fun errorRequestingModels() = stringResource(Res.string.error_requesting_models)

    @Composable
    fun retry() = stringResource(Res.string.retry)

    @Composable
    fun downloadModels() = stringResource(Res.string.download_models)

    @Composable
    fun suggestions() = stringResource(Res.string.suggestions)

    @Composable
    fun errorModelDownload() = stringResource(Res.string.error_model_download)

    @Composable
    fun version() = stringResource(Res.string.version)

    @Composable
    fun updateAvailable() = stringResource(Res.string.update_available)

    @Composable
    fun updateCheckFailed() = stringResource(Res.string.update_check_failed)

    @Composable
    fun updateOpenFailed() = stringResource(Res.string.update_open_failed)

    @Composable
    fun newVersionAvailable() = stringResource(Res.string.new_version_available)

    @Composable
    fun downloadUpdate() = stringResource(Res.string.download_update)

    @Composable
    fun later() = stringResource(Res.string.later)

    @Composable
    fun lightTheme() = stringResource(Res.string.light_theme)

    @Composable
    fun darkTheme() = stringResource(Res.string.dark_theme)

    @Composable
    fun systemTheme() = stringResource(Res.string.system_theme)

    @Composable
    fun dynamicColor() = stringResource(Res.string.dynamic_color)

    @Composable
    fun exportMarkdown() = stringResource(Res.string.export_markdown)

    @Composable
    fun exportAsTxt() = stringResource(Res.string.export_txt)

    @Composable
    fun exportJson() = stringResource(Res.string.export_json)

    @Composable
    fun importFile() = stringResource(Res.string.import_file)

    @Composable
    fun sortByName() = stringResource(Res.string.sort_by_name)

    @Composable
    fun sortByCreation() = stringResource(Res.string.sort_by_creation)

    @Composable
    fun sortByUpdate() = stringResource(Res.string.sort_by_update)

    @Composable
    fun lockDocument() = stringResource(Res.string.lock_document)

    @Composable
    fun documentIcon() = stringResource(Res.string.document_icon)

    @Composable
    fun documentIconTitle() = stringResource(Res.string.document_icon_title)

    @Composable
    fun documentIconRemove() = stringResource(Res.string.document_icon_remove)

    @Composable
    fun moveTo() = stringResource(Res.string.move_to)

    @Composable
    fun moveToHome() = stringResource(Res.string.move_to_home)

    @Composable
    fun back() = stringResource(Res.string.back)

    @Composable
    fun move() = stringResource(Res.string.move)

    @Composable
    fun moveHere() = stringResource(Res.string.move_here)

    @Composable
    fun moveAlreadyHere() = stringResource(Res.string.move_already_here)

    @Composable
    fun moveItemsAreHere() = stringResource(Res.string.move_items_are_here)

    @Composable
    fun moveLocationCurrent() = stringResource(Res.string.move_location_current)

    @Composable
    fun moveLocationHint() = stringResource(Res.string.move_location_hint)

    @Composable
    fun moveNoFoldersHere() = stringResource(Res.string.move_no_folders_here)

    @Composable
    fun moveNoFoldersFound() = stringResource(Res.string.move_no_folders_found)

    @Composable
    fun moveErrorLoadingFolders() = stringResource(Res.string.move_error_loading_folders)

    @Composable
    fun searchFolders() = stringResource(Res.string.search_folders)

    @Composable
    fun moveSelectionConfirmation(folderTitle: String) =
        stringResource(Res.string.move_selection_confirmation, folderTitle)

    @Composable
    fun undo() = stringResource(Res.string.undo)

    @Composable
    fun movedItemToFolder(itemTitle: String, folderTitle: String) =
        stringResource(Res.string.moved_item_to_folder, itemTitle, folderTitle)

    @Composable
    fun movedItemsToFolder(count: Int, folderTitle: String) =
        stringResource(Res.string.moved_items_to_folder, count, folderTitle)

    @Composable
    fun text() = stringResource(Res.string.text)

    @Composable
    fun highlighting() = stringResource(Res.string.highlight)

    @Composable
    fun insert() = stringResource(Res.string.insert)

    @Composable
    fun decoration() = stringResource(Res.string.decoration)

    @Composable
    fun box() = stringResource(Res.string.box)

    @Composable
    fun card() = stringResource(Res.string.card)

    @Composable
    fun content() = stringResource(Res.string.content)

    @Composable
    fun image() = stringResource(Res.string.image)

    @Composable
    fun links() = stringResource(Res.string.links)

    @Composable
    fun page() = stringResource(Res.string.page)

    @Composable
    fun pageLink() = stringResource(Res.string.page_link)

    @Composable
    fun pageCard() = stringResource(Res.string.page_card)

    @Composable
    fun askAi() = stringResource(Res.string.ask_ai)

    @Composable
    fun quickActions() = stringResource(Res.string.quick_actions)

    @Composable
    fun aiCommand() = stringResource(Res.string.ai_command)

    @Composable
    fun aiCommandHint() = stringResource(Res.string.ai_command_hint)

    @Composable
    fun aiCommandRun() = stringResource(Res.string.ai_command_run)

    @Composable
    fun quickActionsCursorHint() = stringResource(Res.string.quick_actions_cursor_hint)

    @Composable
    fun summary() = stringResource(Res.string.summarize)

    @Composable
    fun actionPoints() = stringResource(Res.string.action_points)

    @Composable
    fun export() = stringResource(Res.string.export)

    @Composable
    fun json() = stringResource(Res.string.json)

    @Composable
    fun markdown() = stringResource(Res.string.markdown)

    @Composable
    fun tapToStart() = stringResource(Res.string.tap_to_start)

    @Composable
    fun arrangement() = stringResource(Res.string.arrangement)

    @Composable
    fun sorting() = stringResource(Res.string.sorting)

    @Composable
    fun lastUpdated() = stringResource(Res.string.last_updated)

    @Composable
    fun created() = stringResource(Res.string.last_created)

    @Composable
    fun name() = stringResource(Res.string.name)

    @Composable
    fun username() = stringResource(Res.string.username)

    @Composable
    fun font() = stringResource(Res.string.font)

    @Composable
    fun actions() = stringResource(Res.string.actions)

    @Composable
    fun close() = stringResource(Res.string.close)

    @Composable
    fun copyDocument() = stringResource(Res.string.copy_note)

    @Composable
    fun delete() = stringResource(Res.string.delete)

    @Composable
    fun document() = stringResource(Res.string.document)

    @Composable
    fun favorite() = stringResource(Res.string.favorite)

    @Composable
    fun confirmDeleteMultipleItems() = stringResource(Res.string.confirmation_delete_multiple_items)

    @Composable
    fun ok() = stringResource(Res.string.ok)

    @Composable
    fun cancel() = stringResource(Res.string.cancel)

    @Composable
    fun general() = stringResource(Res.string.general)

    @Composable
    fun appearance() = stringResource(Res.string.appearance)

    @Composable
    fun account() = stringResource(Res.string.account)

    @Composable
    fun accountDeletionStartedTitle() = stringResource(Res.string.account_deletion_started_title)

    @Composable
    fun accountDeletionStartedDescription() =
        stringResource(Res.string.account_deletion_started_description)

    @Composable
    fun workspaceName() = stringResource(Res.string.workspaceName)

    @Composable
    fun singIn() = stringResource(Res.string.sign_in)

    @Composable
    fun youAreOffline() = stringResource(Res.string.you_are_offline)

    @Composable
    fun createYourAccount() = stringResource(Res.string.create_your_account)

    @Composable
    fun createAccount() = stringResource(Res.string.create_account)

    @Composable
    fun termsAgreePrefix() = stringResource(Res.string.terms_agree_prefix)

    @Composable
    fun termsOfService() = stringResource(Res.string.terms_of_service)

    @Composable
    fun termsAgreeAnd() = stringResource(Res.string.terms_agree_and)

    @Composable
    fun privacyPolicy() = stringResource(Res.string.privacy_policy)

    @Composable
    fun legalLoadError() = stringResource(Res.string.legal_load_error)

    @Composable
    fun legalEffective(date: String) = stringResource(Res.string.legal_effective, date)

    @Composable
    fun paywallMessage() = stringResource(Res.string.paywall_message)

    @Composable
    fun paywallPrice(price: String) = stringResource(Res.string.paywall_price, price)

    @Composable
    fun paywallCheckAgain() = stringResource(Res.string.paywall_check_again)

    @Composable
    fun paywallChecking() = stringResource(Res.string.paywall_checking)

    @Composable
    fun paywallError() = stringResource(Res.string.paywall_error)

    @Composable
    fun paywallStillNotPremium() = stringResource(Res.string.paywall_still_not_premium)

    @Composable
    fun paywallFreeTitle() = stringResource(Res.string.paywall_free_title)

    @Composable
    fun paywallFreeWeb() = stringResource(Res.string.paywall_free_web)

    @Composable
    fun paywallDownloadApps() = stringResource(Res.string.paywall_download_apps)

    @Composable
    fun paywallBenefitSync() = stringResource(Res.string.paywall_benefit_sync)

    @Composable
    fun paywallBenefitSyncDesc() = stringResource(Res.string.paywall_benefit_sync_desc)

    @Composable
    fun paywallBenefitAi() = stringResource(Res.string.paywall_benefit_ai)

    @Composable
    fun paywallBenefitAiDesc() = stringResource(Res.string.paywall_benefit_ai_desc)

    @Composable
    fun paywallBenefitTeam() = stringResource(Res.string.paywall_benefit_team)

    @Composable
    fun paywallBenefitTeamDesc() = stringResource(Res.string.paywall_benefit_team_desc)

    @Composable
    fun paywallBenefitBackup() = stringResource(Res.string.paywall_benefit_backup)

    @Composable
    fun paywallBenefitBackupDesc() = stringResource(Res.string.paywall_benefit_backup_desc)

    @Composable
    fun or() = stringResource(Res.string.or_word)

    @Composable
    fun password() = stringResource(Res.string.password)

    @Composable
    fun resetPassword() = stringResource(Res.string.reset_password)

    @Composable
    fun typeNewPassword() = stringResource(Res.string.type_new_password)

    @Composable
    fun newPassword() = stringResource(Res.string.new_password)

    @Composable
    fun repeatPassword() = stringResource(Res.string.repeat_password)

    @Composable
    fun email() = stringResource(Res.string.email)

    @Composable
    fun emailOrUsername() = stringResource(Res.string.email_or_username)

    @Composable
    fun company() = stringResource(Res.string.company)

    @Composable
    fun changeWorkspace() = stringResource(Res.string.change_workspace)

    @Composable
    fun logout() = stringResource(Res.string.logout)

    @Composable
    fun signingOut() = stringResource(Res.string.signing_out)

    @Composable
    fun deleteAccount() = stringResource(Res.string.delete_account)

    @Composable
    fun deleteAccountFailed() = stringResource(Res.string.delete_account_failed)

    @Composable
    fun areYouSure() = stringResource(Res.string.are_you_sure)

    @Composable
    fun notesWillBeDeleted() = stringResource(Res.string.notes_will_be_deleted)

    @Composable
    fun confirmEmail() = stringResource(Res.string.email_to_confirm)

    @Composable
    fun dismiss() = stringResource(Res.string.dismiss)

    @Composable
    fun confirm() = stringResource(Res.string.confirm)

    @Composable
    fun downloadModel() = stringResource(Res.string.download_model)

    @Composable
    fun writeYourAiModel() = stringResource(Res.string.choose_your_model)

    @Composable
    fun chooseYourSpace() = stringResource(Res.string.choose_your_space)

    @Composable
    fun whereWritingToday() = stringResource(Res.string.where_writing_today)

    @Composable
    fun localAiSetupTitle() = stringResource(Res.string.local_ai_setup_title)

    @Composable
    fun localAiSetupDescription() = stringResource(Res.string.local_ai_setup_description)

    @Composable
    fun continueToApp() = stringResource(Res.string.continue_to_app)

    @Composable
    fun localFolderSetupTitle() = stringResource(Res.string.local_folder_setup_title)

    @Composable
    fun localFolderSetupDescription() = stringResource(Res.string.local_folder_setup_description)

    @Composable
    fun localFolderDescription() = stringResource(Res.string.local_folder_description)

    @Composable
    fun privateSpaceTitle() = stringResource(Res.string.private_space_title)

    @Composable
    fun openSpaceTitle() = stringResource(Res.string.open_space_title)

    @Composable
    fun switchSpace() = stringResource(Res.string.switch_space)

    @Composable
    fun aiExplanation() = stringResource(Res.string.ai_explanation)

    @Composable
    fun aiModel() = stringResource(Res.string.ai_model)

    @Composable
    fun title() = stringResource(Res.string.title)

    @Composable
    fun subtitle() = stringResource(Res.string.subtitle)

    @Composable
    fun heading() = stringResource(Res.string.heading)

    @Composable
    fun manageTeams() = stringResource(Res.string.manage_teams)

    @Composable
    fun errorLoadingTeams() = stringResource(Res.string.error_loading_teams)

    @Composable
    fun errorLoadingWorkspaces() = stringResource(Res.string.error_loading_workspaces)

    @Composable
    fun addToTeam() = stringResource(Res.string.add_to_team)

    @Composable
    fun add() = stringResource(Res.string.add)

    @Composable
    fun userEmail() = stringResource(Res.string.user_email)

    @Composable
    fun yourTeams() = stringResource(Res.string.your_teams)

    @Composable
    fun teams() = stringResource(Res.string.teams)

    @Composable
    fun drawing() = stringResource(Res.string.drawing)

    @Composable
    fun newDrawing() = stringResource(Res.string.new_drawing)

    @Composable
    fun loginFailed() = stringResource(Res.string.login_failed)

    @Composable
    fun continueWithGoogle() = stringResource(Res.string.continue_with_google)

    @Composable
    fun newToWriteopia() = stringResource(Res.string.new_to_writeopia)

    @Composable
    fun createAnAccount() = stringResource(Res.string.create_an_account)

    @Composable
    fun registrationFailed() = stringResource(Res.string.registration_failed)

    @Composable
    fun verifyYourEmail() = stringResource(Res.string.verify_your_email)

    @Composable
    fun verificationCodeFailed() = stringResource(Res.string.verification_code_failed)

    @Composable
    fun usernameTaken() = stringResource(Res.string.username_taken)

    @Composable
    fun confirmYourEmail() = stringResource(Res.string.confirm_your_email)

    @Composable
    fun resendCode() = stringResource(Res.string.resend_code)

    @Composable
    fun invalidCode() = stringResource(Res.string.invalid_code)

    @Composable
    fun forgotPassword() = stringResource(Res.string.forgot_password)

    @Composable
    fun passwordResetSuccess() = stringResource(Res.string.password_reset_success)

    @Composable
    fun createWorkspace() = stringResource(Res.string.create_workspace)

    @Composable
    fun create() = stringResource(Res.string.create)

    @Composable
    fun createWorkspaceFailed() = stringResource(Res.string.create_workspace_failed)

    @Composable
    fun addUserToWorkspace(workspaceName: String) = stringResource(Res.string.add_user_to_workspace, workspaceName)

    @Composable
    fun searchByUsername() = stringResource(Res.string.search_by_username)

    @Composable
    fun enterAtLeast2Chars() = stringResource(Res.string.enter_at_least_2_chars)

    @Composable
    fun noUsersFound() = stringResource(Res.string.no_users_found)

    @Composable
    fun failedToSearchUsers() = stringResource(Res.string.failed_to_search_users)

    @Composable
    fun enterUsernameToSearch() = stringResource(Res.string.enter_username_to_search)

    @Composable
    fun selectRole() = stringResource(Res.string.select_role)

    @Composable
    fun roleEditorDescription() = stringResource(Res.string.role_editor_description)

    @Composable
    fun roleAdminDescription() = stringResource(Res.string.role_admin_description)

    @Composable
    fun userAlreadyInWorkspace() = stringResource(Res.string.user_already_in_workspace)

    @Composable
    fun failedToAddUser() = stringResource(Res.string.failed_to_add_user)

    @Composable
    fun editUserRole() = stringResource(Res.string.edit_user_role)

    @Composable
    fun currentRole() = stringResource(Res.string.current_role)

    @Composable
    fun failedToUpdateRole() = stringResource(Res.string.failed_to_update_role)

    @Composable
    fun workspaceMustHaveAdmin() = stringResource(Res.string.workspace_must_have_admin)

    @Composable
    fun save() = stringResource(Res.string.save)

    @Composable
    fun publish() = stringResource(Res.string.publish)

    @Composable
    fun unpublish() = stringResource(Res.string.unpublish)

    @Composable
    fun publishToWeb() = stringResource(Res.string.publish_to_web)

    @Composable
    fun viewSite() = stringResource(Res.string.view_site)

    @Composable
    fun copyLink() = stringResource(Res.string.copy_link)

    @Composable
    fun linkCopied() = stringResource(Res.string.link_copied)

    @Composable
    fun applyTo() = stringResource(Res.string.apply_to)

    @Composable
    fun selectedLines() = stringResource(Res.string.selected_lines)

    @Composable
    fun cursor() = stringResource(Res.string.cursor)

    @Composable
    fun selectLinesFirst() = stringResource(Res.string.select_lines_first)

    @Composable
    fun premiumFeature() = stringResource(Res.string.premium_feature)

    @Composable
    fun premiumFeatureMessage() = stringResource(Res.string.premium_feature_message)

    @Composable
    fun exportWorkspace() = stringResource(Res.string.export_workspace)

    @Composable
    fun exportWorkspaceDescription() = stringResource(Res.string.export_workspace_description)

    @Composable
    fun selectWorkspaceToExport() = stringResource(Res.string.select_workspace_to_export)

    @Composable
    fun exportStarted() = stringResource(Res.string.export_started)

    @Composable
    fun exportFailed() = stringResource(Res.string.export_failed)

    @Composable
    fun startExport() = stringResource(Res.string.start_export)

    @Composable
    fun passwordWeak() = stringResource(Res.string.password_weak)

    @Composable
    fun passwordMedium() = stringResource(Res.string.password_medium)

    @Composable
    fun passwordStrong() = stringResource(Res.string.password_strong)

    @Composable
    fun passwordReqMinLength() = stringResource(Res.string.password_req_min_length)

    @Composable
    fun passwordReqSpecialChar() = stringResource(Res.string.password_req_special_char)

    @Composable
    fun ai() = stringResource(Res.string.ai)

    @Composable
    fun cloudAi() = stringResource(Res.string.cloud_ai)

    @Composable
    fun cloudAiUsage() = stringResource(Res.string.cloud_ai_usage)

    @Composable
    fun runAiWith() = stringResource(Res.string.run_ai_with)

    @Composable
    fun aiProviderCloudHint() = stringResource(Res.string.ai_provider_cloud_hint)

    @Composable
    fun aiProviderCloudOfflineOnlyHint() = stringResource(Res.string.ai_provider_cloud_offline_only_hint)

    @Composable
    fun aiProviderLocalHint() = stringResource(Res.string.ai_provider_local_hint)

    @Composable
    fun aiProviderLocalUnconfiguredHint() = stringResource(Res.string.ai_provider_local_unconfigured_hint)

    @Composable
    fun aiProviderLocalUnconfiguredOfflineHint() =
        stringResource(Res.string.ai_provider_local_unconfigured_offline_hint)

    @Composable
    fun currentMonthUsage() = stringResource(Res.string.current_month_usage)

    @Composable
    fun totalTokens() = stringResource(Res.string.total_tokens)

    @Composable
    fun inputTokens() = stringResource(Res.string.input_tokens)

    @Composable
    fun outputTokens() = stringResource(Res.string.output_tokens)

    @Composable
    fun requests() = stringResource(Res.string.requests)

    @Composable
    fun loadingUsage() = stringResource(Res.string.loading_usage)

    @Composable
    fun errorLoadingUsage() = stringResource(Res.string.error_loading_usage)

    @Composable
    fun noUsageData() = stringResource(Res.string.no_usage_data)

    @Composable
    fun tokensUsed() = stringResource(Res.string.tokens_used)

    @Composable
    fun monthlyQuota() = stringResource(Res.string.monthly_quota)

    @Composable
    fun manualConfiguration() = stringResource(Res.string.manual_configuration)

    @Composable
    fun detectingLocalAi() = stringResource(Res.string.detecting_local_ai)

    @Composable
    fun configureLocalAi() = stringResource(Res.string.configure_local_ai)

    @Composable
    fun selectProvider() = stringResource(Res.string.select_provider)

    @Composable
    fun selectModelTier() = stringResource(Res.string.select_model_tier)

    @Composable
    fun downloadAndConfigure() = stringResource(Res.string.download_and_configure)

    @Composable
    fun configurationFailed() = stringResource(Res.string.configuration_failed)

    @Composable
    fun providerAvailable() = stringResource(Res.string.provider_available)

    @Composable
    fun providerNotDetected() = stringResource(Res.string.provider_not_detected)

    @Composable
    fun errorNoProviderDetected() = stringResource(Res.string.error_no_provider_detected)

    @Composable
    fun errorFetchConfig() = stringResource(Res.string.error_fetch_config)

    @Composable
    fun errorDownloadModel() = stringResource(Res.string.error_download_model)

    @Composable
    fun aiConfigured() = stringResource(Res.string.ai_configured)

    @Composable
    fun aiNotConfigured() = stringResource(Res.string.ai_not_configured)

    @Composable
    fun taskCancelled() = stringResource(Res.string.task_cancelled)

    @Composable
    fun unknownError() = stringResource(Res.string.unknown_error)

    @Composable
    fun modelTierLight() = stringResource(Res.string.model_tier_light)

    @Composable
    fun modelTierLightDescription() = stringResource(Res.string.model_tier_light_description)

    @Composable
    fun modelTierMedium() = stringResource(Res.string.model_tier_medium)

    @Composable
    fun modelTierMediumDescription() = stringResource(Res.string.model_tier_medium_description)

    @Composable
    fun modelTierHeavy() = stringResource(Res.string.model_tier_heavy)

    @Composable
    fun modelTierHeavyDescription() = stringResource(Res.string.model_tier_heavy_description)

    @Composable
    fun addComment() = stringResource(Res.string.add_comment)

    @Composable
    fun comment() = stringResource(Res.string.comment)

    @Composable
    fun comments(count: Int) = stringResource(Res.string.comments_count, count)

    @Composable
    fun deleteThread() = stringResource(Res.string.delete_thread)

    @Composable
    fun reply() = stringResource(Res.string.reply)

    // Writing agent
    @Composable
    fun writingSuggestions() = stringResource(Res.string.writing_suggestions)

    @Composable
    fun writingSuggestionApply() = stringResource(Res.string.writing_suggestion_apply)

    @Composable
    fun writingSuggestionsBadge() = stringResource(Res.string.writing_suggestions_badge)

    @Composable
    fun writingSuggestionsHide() = stringResource(Res.string.writing_suggestions_hide)

    @Composable
    fun writingSuggestionsShow() = stringResource(Res.string.writing_suggestions_show)

    @Composable
    fun writingSuggestionCodeBlock() = stringResource(Res.string.writing_suggestion_code_block)

    @Composable
    fun writingSuggestionList() = stringResource(Res.string.writing_suggestion_list)

    @Composable
    fun writingSuggestionCheckList() = stringResource(Res.string.writing_suggestion_check_list)

    @Composable
    fun writingSuggestionNewDocumentLink() = stringResource(Res.string.writing_suggestion_new_document_link)

    @Composable
    fun writingSuggestionImage() = stringResource(Res.string.writing_suggestion_image)

    @Composable
    fun writingSuggestionDrawing() = stringResource(Res.string.writing_suggestion_drawing)

    @Composable
    fun writingSuggestionSpreadsheet() = stringResource(Res.string.writing_suggestion_spreadsheet)

    @Composable
    fun writingSuggestionSectionHeading() = stringResource(Res.string.writing_suggestion_section_heading)

    @Composable
    fun writingSuggestionDocumentTitle() = stringResource(Res.string.writing_suggestion_document_title)

    @Composable
    fun writingSuggestionCallout() = stringResource(Res.string.writing_suggestion_callout)

    @Composable
    fun writingSuggestionTldr() = stringResource(Res.string.writing_suggestion_tldr)

    @Composable
    fun writingSuggestionConclusion() = stringResource(Res.string.writing_suggestion_conclusion)

    @Composable
    fun writingSuggestionFolder() = stringResource(Res.string.writing_suggestion_folder)

    @Composable
    fun writingFolderDialogTitle() = stringResource(Res.string.writing_folder_dialog_title)

    @Composable
    fun writingFolderDialogBody() = stringResource(Res.string.writing_folder_dialog_body)

    @Composable
    fun writingFolderDialogLoading() = stringResource(Res.string.writing_folder_dialog_loading)

    @Composable
    fun writingFolderDialogNone() = stringResource(Res.string.writing_folder_dialog_none)

    @Composable
    fun writingFolderDialogNewFolder() = stringResource(Res.string.writing_folder_dialog_new_folder)

    @Composable
    fun writingFolderDialogCreating() = stringResource(Res.string.writing_folder_dialog_creating)

    @Composable
    fun writingFolderDialogNotNow() = stringResource(Res.string.writing_folder_dialog_not_now)

    @Composable
    fun writingSuggestionTags() = stringResource(Res.string.writing_suggestion_tags)

    @Composable
    fun writingTagDialogTitle() = stringResource(Res.string.writing_tag_dialog_title)

    @Composable
    fun writingTagDialogBody() = stringResource(Res.string.writing_tag_dialog_body)

    @Composable
    fun writingTagDialogLoading() = stringResource(Res.string.writing_tag_dialog_loading)

    @Composable
    fun writingTagDialogNone() = stringResource(Res.string.writing_tag_dialog_none)

    @Composable
    fun writingTagDialogNoCatalogue() = stringResource(Res.string.writing_tag_dialog_no_catalogue)

    @Composable
    fun writingTagDialogAdd() = stringResource(Res.string.writing_tag_dialog_add)

    @Composable
    fun writingTagDialogNewTag() = stringResource(Res.string.writing_tag_dialog_new_tag)

    @Composable
    fun writingTagDialogCreating() = stringResource(Res.string.writing_tag_dialog_creating)

    @Composable
    fun writingTagDialogNotNow() = stringResource(Res.string.writing_tag_dialog_not_now)

    @Composable
    fun documentTagsTitle() = stringResource(Res.string.document_tags_title)

    @Composable
    fun documentTagsNone() = stringResource(Res.string.document_tags_none)

    @Composable
    fun documentTagsView() = stringResource(Res.string.document_tags_view)

    @Composable
    fun documentTagsAdd() = stringResource(Res.string.document_tags_add)

    @Composable
    fun documentTagsDialogTitle() = stringResource(Res.string.document_tags_dialog_title)

    @Composable
    fun documentTagsDialogEmpty() = stringResource(Res.string.document_tags_dialog_empty)

    @Composable
    fun documentTagsRemove() = stringResource(Res.string.document_tags_remove)

    @Composable
    fun documentTagsMore(count: Int) = stringResource(Res.string.document_tags_more, count)

    @Composable
    fun graphGroupingFolders() = stringResource(Res.string.graph_grouping_folders)

    @Composable
    fun untitled() = stringResource(Res.string.untitled)

    @Composable
    fun graphCardKindDocument() = stringResource(Res.string.graph_card_kind_document)

    @Composable
    fun graphCardKindFolder() = stringResource(Res.string.graph_card_kind_folder)

    @Composable
    fun graphCardKindTag() = stringResource(Res.string.graph_card_kind_tag)

    @Composable
    fun graphCardUpdated(date: String) = stringResource(Res.string.graph_card_updated, date)

    @Composable
    fun graphCardInFolder(folder: String) = stringResource(Res.string.graph_card_in_folder, folder)

    @Composable
    fun graphCardAtRoot() = stringResource(Res.string.graph_card_at_root)

    @Composable
    fun graphCardTags(names: String) = stringResource(Res.string.graph_card_tags, names)

    @Composable
    fun graphCardNoTags() = stringResource(Res.string.graph_card_no_tags)

    @Composable
    fun graphCardFolderContents(folders: Int, documents: Int) =
        stringResource(Res.string.graph_card_folder_contents, folders, documents)

    @Composable
    fun graphCardDocumentsCount(count: Int) = stringResource(Res.string.graph_card_documents_count, count)

    @Composable
    fun graphCardOpenDocument() = stringResource(Res.string.graph_card_open_document)

    @Composable
    fun graphCardOpenFolder() = stringResource(Res.string.graph_card_open_folder)

    @Composable
    fun graphCardShowDocuments() = stringResource(Res.string.graph_card_show_documents)

    @Composable
    fun tagScreenEmpty() = stringResource(Res.string.tag_screen_empty)

    @Composable
    fun folderScreenEmpty() = stringResource(Res.string.folder_screen_empty)

    @Composable
    fun folderScreenCreateNote() = stringResource(Res.string.folder_screen_create_note)

    @Composable
    fun documentsGraph() = stringResource(Res.string.documents_graph)

    @Composable
    fun graphSection() = stringResource(Res.string.graph_section)

    @Composable
    fun documentTagAddDialogTitle() = stringResource(Res.string.document_tag_add_dialog_title)

    @Composable
    fun documentTagAddExisting() = stringResource(Res.string.document_tag_add_existing)

    @Composable
    fun documentTagAddSearch() = stringResource(Res.string.document_tag_add_search)

    @Composable
    fun documentTagAddNoMatch() = stringResource(Res.string.document_tag_add_no_match)

    @Composable
    fun documentTagAddEmpty() = stringResource(Res.string.document_tag_add_empty)

    @Composable
    fun documentTagAddNew() = stringResource(Res.string.document_tag_add_new)

    @Composable
    fun documentTagName() = stringResource(Res.string.document_tag_name)

    @Composable
    fun documentTagDescription() = stringResource(Res.string.document_tag_description)

    @Composable
    fun documentTagCreate() = stringResource(Res.string.document_tag_create)

    @Composable
    fun documentTagCreateWithAi() = stringResource(Res.string.document_tag_create_with_ai)

    @Composable
    fun documentTagCreatingWithAi() = stringResource(Res.string.document_tag_creating_with_ai)

    @Composable
    fun documentTagAiFailed() = stringResource(Res.string.document_tag_ai_failed)

    @Composable
    fun documentTagCancel() = stringResource(Res.string.document_tag_cancel)

    @Composable
    fun headerTitle() = stringResource(Res.string.header_title)

    @Composable
    fun headerColors() = stringResource(Res.string.header_colors)

    @Composable
    fun headerImages() = stringResource(Res.string.header_images)

    @Composable
    fun headerGenerateImage() = stringResource(Res.string.header_generate_image)

    @Composable
    fun headerImageInstructionsHint() = stringResource(Res.string.header_image_instructions_hint)

    @Composable
    fun headerGeneratingImage() = stringResource(Res.string.header_generating_image)

    @Composable
    fun headerUseImage() = stringResource(Res.string.header_use_image)

    @Composable
    fun headerTryAnother() = stringResource(Res.string.header_try_another)

    @Composable
    fun headerDiscard() = stringResource(Res.string.header_discard)

    @Composable
    fun headerImageFailed() = stringResource(Res.string.header_image_failed)

    @Composable
    fun headerImageCost() = stringResource(Res.string.header_image_cost)

    @Composable
    fun headerImageSaveFailed() = stringResource(Res.string.header_image_save_failed)

    @Composable
    fun workspaceSyncTitle() = stringResource(Res.string.workspace_sync_title)

    @Composable
    fun workspaceSyncInBackground() = stringResource(Res.string.workspace_sync_in_background)

    @Composable
    fun workspaceSyncContinue() = stringResource(Res.string.workspace_sync_continue)

    @Composable
    fun drawingOptionsTitle() = stringResource(Res.string.drawing_options_title)

    @Composable
    fun drawingConvertToEquation() = stringResource(Res.string.drawing_convert_to_equation)

    @Composable
    fun drawingConvertExplanation() = stringResource(Res.string.drawing_convert_explanation)

    @Composable
    fun drawingConverting() = stringResource(Res.string.drawing_converting)

    @Composable
    fun drawingConvertFailed() = stringResource(Res.string.drawing_convert_failed)

    @Composable
    fun drawingConvertRetry() = stringResource(Res.string.drawing_convert_retry)

    @Composable
    fun equationCloudAiUnavailable() = stringResource(Res.string.equation_cloud_ai_unavailable)

    @Composable
    fun equationEditTitle() = stringResource(Res.string.equation_edit_title)

    @Composable
    fun equationLatexHint() = stringResource(Res.string.equation_latex_hint)

    @Composable
    fun equationRendering() = stringResource(Res.string.equation_rendering)

    @Composable
    fun equationRenderFailed() = stringResource(Res.string.equation_render_failed)

    @Composable
    fun settingsWorkspaceContent() = stringResource(Res.string.settings_workspace_content)

    @Composable
    fun settingsTags() = stringResource(Res.string.settings_tags)

    @Composable
    fun settingsHeaderImages() = stringResource(Res.string.settings_header_images)

    @Composable
    fun settingsHeaderImagesDescription() = stringResource(Res.string.settings_header_images_description)

    @Composable
    fun settingsHeaderImagesEmpty() = stringResource(Res.string.settings_header_images_empty)

    @Composable
    fun settingsHeaderImagesOffline() = stringResource(Res.string.settings_header_images_offline)

    @Composable
    fun settingsHeaderImagesFailed() = stringResource(Res.string.settings_header_images_failed)

    @Composable
    fun settingsHeaderImageDeleteTitle() = stringResource(Res.string.settings_header_image_delete_title)

    @Composable
    fun settingsHeaderImageDeleteMessage() = stringResource(Res.string.settings_header_image_delete_message)

    @Composable
    fun settingsHeaderImageDeleteFailed() = stringResource(Res.string.settings_header_image_delete_failed)

    @Composable
    fun settingsTagsDescription() = stringResource(Res.string.settings_tags_description)

    @Composable
    fun settingsTagsEmpty() = stringResource(Res.string.settings_tags_empty)

    @Composable
    fun settingsTagNew() = stringResource(Res.string.settings_tag_new)

    @Composable
    fun settingsTagEdit() = stringResource(Res.string.settings_tag_edit)

    @Composable
    fun settingsTagDeleteTitle() = stringResource(Res.string.settings_tag_delete_title)

    @Composable
    fun settingsTagDeleteMessage(name: String) = stringResource(Res.string.settings_tag_delete_message, name)

    @Composable
    fun settingsTagNameTaken() = stringResource(Res.string.settings_tag_name_taken)

    @Composable
    fun googleSignUpTitle() = stringResource(Res.string.google_signup_title)

    @Composable
    fun googleSignUpMessage(email: String) = stringResource(Res.string.google_signup_message, email)

    @Composable
    fun claudeCodeTitle() = stringResource(Res.string.claude_code_title)

    @Composable
    fun claudeCodeDescription() = stringResource(Res.string.claude_code_description)

    @Composable
    fun claudeCodeEnable() = stringResource(Res.string.claude_code_enable)

    @Composable
    fun claudeCodePrivacy() = stringResource(Res.string.claude_code_privacy)

    @Composable
    fun claudeCodeCommandHint() = stringResource(Res.string.claude_code_command_hint)

    @Composable
    fun claudeCodeCopy() = stringResource(Res.string.claude_code_copy)

    @Composable
    fun claudeCodeCopied() = stringResource(Res.string.claude_code_copied)

    @Composable
    fun claudeCodeWriting() = stringResource(Res.string.claude_code_writing)

    @Composable
    fun claudeCodeWorking() = stringResource(Res.string.claude_code_working)

    @Composable
    fun claudeCodeStop() = stringResource(Res.string.claude_code_stop)

    // v4 onboarding (Android), the same copy as the native Apple apps.

    @Composable
    fun onboardingChooseSpaceSubtitle() = stringResource(Res.string.onboarding_choose_space_subtitle)

    @Composable
    fun onboardingPrivateSpace() = stringResource(Res.string.onboarding_private_space)

    @Composable
    fun onboardingOpenSpace() = stringResource(Res.string.onboarding_open_space)

    @Composable
    fun onboardingPrivateSpaceDescription() = stringResource(Res.string.onboarding_private_space_description)

    @Composable
    fun onboardingOpenSpaceDescription() = stringResource(Res.string.onboarding_open_space_description)

    @Composable
    fun onboardingStatusOffline() = stringResource(Res.string.onboarding_status_offline)

    @Composable
    fun onboardingStatusConnected() = stringResource(Res.string.onboarding_status_connected)

    @Composable
    fun onboardingEnterPrivateSpace() = stringResource(Res.string.onboarding_enter_private_space)

    @Composable
    fun onboardingEnterOpenSpace() = stringResource(Res.string.onboarding_enter_open_space)

    @Composable
    fun onboardingNoAccountNeeded() = stringResource(Res.string.onboarding_no_account_needed)

    @Composable
    fun onboardingSignInOrCreate() = stringResource(Res.string.onboarding_sign_in_or_create)

    @Composable
    fun onboardingWelcomeBack() = stringResource(Res.string.onboarding_welcome_back)

    @Composable
    fun onboardingWelcomeBackSubtitle() = stringResource(Res.string.onboarding_welcome_back_subtitle)

    @Composable
    fun onboardingRegisterEmailSubtitle() = stringResource(Res.string.onboarding_register_email_subtitle)

    @Composable
    fun onboardingSendCode() = stringResource(Res.string.onboarding_send_code)

    @Composable
    fun onboardingRegisterCodeSubtitle(arg1: String) = stringResource(Res.string.onboarding_register_code_subtitle, arg1)

    @Composable
    fun onboardingCode() = stringResource(Res.string.onboarding_code)

    @Composable
    fun onboardingVerifyCode() = stringResource(Res.string.onboarding_verify_code)

    @Composable
    fun onboardingResendCodeIn(arg1: Int) = stringResource(Res.string.onboarding_resend_code_in, arg1)

    @Composable
    fun onboardingRegisterDetailsSubtitle(arg1: String) = stringResource(Res.string.onboarding_register_details_subtitle, arg1)

    @Composable
    fun onboardingTeamWorkspaceName() = stringResource(Res.string.onboarding_team_workspace_name)

    @Composable
    fun onboardingConfirmEmailSubtitle(arg1: String) = stringResource(Res.string.onboarding_confirm_email_subtitle, arg1)

    @Composable
    fun onboardingConfirmationCode() = stringResource(Res.string.onboarding_confirmation_code)

    @Composable
    fun onboardingForgotSubtitle() = stringResource(Res.string.onboarding_forgot_subtitle)

    @Composable
    fun onboardingCheckInbox() = stringResource(Res.string.onboarding_check_inbox)

    @Composable
    fun onboardingForgotCodeSubtitle(arg1: String) = stringResource(Res.string.onboarding_forgot_code_subtitle, arg1)

    @Composable
    fun onboardingResetPasswordAction() = stringResource(Res.string.onboarding_reset_password_action)

    @Composable
    fun onboardingPaywallTitle() = stringResource(Res.string.onboarding_paywall_title)

    @Composable
    fun onboardingSignOut() = stringResource(Res.string.onboarding_sign_out)

    @Composable
    fun onboardingSignOutQuestion() = stringResource(Res.string.onboarding_sign_out_question)

    @Composable
    fun onboardingTryAgain() = stringResource(Res.string.onboarding_try_again)

    @Composable
    fun onboardingChooseWorkspace() = stringResource(Res.string.onboarding_choose_workspace)

    @Composable
    fun onboardingChooseWorkspaceSubtitle() = stringResource(Res.string.onboarding_choose_workspace_subtitle)

    @Composable
    fun onboardingLoadingWorkspaces() = stringResource(Res.string.onboarding_loading_workspaces)

    @Composable
    fun onboardingNewWorkspace() = stringResource(Res.string.onboarding_new_workspace)

    @Composable
    fun onboardingNewWorkspaceMessage() = stringResource(Res.string.onboarding_new_workspace_message)

    @Composable
    fun onboardingNoTeamTitle() = stringResource(Res.string.onboarding_no_team_title)

    @Composable
    fun onboardingWorkspaceDocuments(arg1: String, arg2: Int) =
        pluralStringResource(Res.plurals.onboarding_workspace_documents, arg2, arg1, arg2)

    @Composable
    fun onboardingShowPassword() = stringResource(Res.string.onboarding_show_password)

    @Composable
    fun onboardingRequirementMet() = stringResource(Res.string.onboarding_requirement_met)

    @Composable
    fun onboardingRequirementNotMet() = stringResource(Res.string.onboarding_requirement_not_met)

    @Composable
    fun onboardingHidePassword() = stringResource(Res.string.onboarding_hide_password)

    @Composable
    fun onboardingBringingDocuments() = stringResource(Res.string.onboarding_bringing_documents)

    @Composable
    fun onboardingSyncSubtitle() = stringResource(Res.string.onboarding_sync_subtitle)

    @Composable
    fun onboardingSyncFailedTitle() = stringResource(Res.string.onboarding_sync_failed_title)

    @Composable
    fun onboardingSyncFailedSubtitle() = stringResource(Res.string.onboarding_sync_failed_subtitle)
}
