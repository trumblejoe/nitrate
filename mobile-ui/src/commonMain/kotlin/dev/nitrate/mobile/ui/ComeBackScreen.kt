package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.nitrate.core.account.ComeBack
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.auth_screens_sign_in
import dev.nitrate.mobile.ui.res.come_back_away
import dev.nitrate.mobile.ui.res.come_back_other_way
import dev.nitrate.mobile.ui.res.come_back_signed_out
import dev.nitrate.mobile.ui.res.come_back_signed_out_title
import dev.nitrate.mobile.ui.res.come_back_title
import dev.nitrate.mobile.ui.res.come_back_trying
import dev.nitrate.mobile.ui.res.come_back_waiting
import dev.nitrate.mobile.ui.res.come_back_waiting_title
import org.jetbrains.compose.resources.stringResource

/**
 * The server refused a saved sign-in: this brings the account back by itself
 * (`AppContainer.bringBack`), so the person here has nothing to type and nobody to call. Only a
 * device the server doesn't trust is asked to sign in, its server and name already filled in.
 */
@Composable
fun ComeBackScreen(actions: AppActions, route: ComeBackRoute, onBack: () -> Unit, onSignIn: () -> Unit) {
    var state by remember { mutableStateOf<ComeBack?>(null) }
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(route.key) {
        actions.container.bringBack(route.key) { state = it }
        back()
    }
    ComeBackPage(state, route.serverName.ifBlank { route.serverUrl }, route.userName, onSignIn)
}

@Composable
fun ComeBackPage(state: ComeBack?, serverName: String, userName: String, onSignIn: () -> Unit) {
    FormPage {
        Text(
            when (state) {
                ComeBack.WAITING -> stringResource(Res.string.come_back_waiting_title)
                ComeBack.NOT_TRUSTED -> stringResource(Res.string.come_back_signed_out_title)
                else -> stringResource(Res.string.come_back_title)
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            when (state) {
                ComeBack.WAITING -> stringResource(Res.string.come_back_waiting, serverName)
                ComeBack.NOT_TRUSTED -> stringResource(Res.string.come_back_signed_out, serverName, userName)
                ComeBack.AWAY -> stringResource(Res.string.come_back_away, serverName)
                else -> stringResource(Res.string.come_back_trying, serverName)
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state == ComeBack.NOT_TRUSTED) Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.auth_screens_sign_in)) }
        else OutlinedButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.come_back_other_way)) }
    }
}
