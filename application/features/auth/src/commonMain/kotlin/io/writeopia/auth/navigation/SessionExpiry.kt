package io.writeopia.auth.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import io.writeopia.auth.core.token.SessionEvents
import io.writeopia.common.utils.Destinations

/**
 * Leaves the account's screens when the backend ends the session (its refresh token refused):
 * back to the start, which reads the login state again and lands on the sign-in. The sign-out
 * itself is done already ([io.writeopia.auth.core.token.TokenManager]).
 */
@Composable
fun ReturnToStartOnSessionExpiry(navController: NavHostController) {
    LaunchedEffect(navController) {
        SessionEvents.expired.collect {
            navController.navigate(Destinations.START_APP.id) {
                popUpTo(navController.graph.startDestinationId) { inclusive = true }
            }
        }
    }
}
