package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.runtime.Composable

/** The system back of the edit screen (Android); nothing where there is none. */
@Composable
internal expect fun PresentationEditBackHandler(enabled: Boolean, onBack: () -> Unit)
