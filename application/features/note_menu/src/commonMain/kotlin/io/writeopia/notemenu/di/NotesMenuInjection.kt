package io.writeopia.notemenu.di

import androidx.compose.runtime.Composable
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.notemenu.viewmodel.PresentationEditViewModel

interface NotesMenuInjection {

    @Composable
    fun provideChooseNoteViewModel(notesNavigation: NotesNavigation): ChooseNoteViewModel

    /** The edit screen of a presentation, as a screen of its own; null where there is no backend. */
    @Composable
    fun providePresentationEditViewModel(): PresentationEditViewModel? = null
}
