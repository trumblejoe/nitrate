package dev.nitrate.tv.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.account.ComeBack
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.ComeBackRoute
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton

/**
 * The server refused a saved sign-in: this brings the account back by itself
 * ([AppContainer.bringBack]), so the person here has nothing to type and nobody to call. Only a
 * device the server doesn't trust is asked to sign in, its server and name already filled in.
 */
@Composable
fun ComeBackScreen(container: AppContainer, route: ComeBackRoute, onBack: () -> Unit, onSignIn: () -> Unit) {
    var state by remember { mutableStateOf<ComeBack?>(null) }
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(route.key) {
        container.bringBack(route.key) { state = it }
        back()
    }
    ComeBackPage(state, route.serverName.ifBlank { route.serverUrl }, route.userName, onSignIn)
}

@Composable
internal fun ComeBackPage(state: ComeBack?, serverName: String, userName: String, onSignIn: () -> Unit) {
    val focus = remember { FocusRequester() }
    val signIn = state == ComeBack.NOT_TRUSTED
    LaunchedEffect(signIn) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(720.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(
                when (state) {
                    ComeBack.WAITING -> stringResource(R.string.come_back_waiting_title)
                    ComeBack.NOT_TRUSTED -> stringResource(R.string.come_back_signed_out_title)
                    else -> stringResource(R.string.come_back_title)
                },
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                when (state) {
                    ComeBack.WAITING -> stringResource(R.string.come_back_waiting, serverName)
                    ComeBack.NOT_TRUSTED -> stringResource(R.string.come_back_signed_out, serverName, userName)
                    ComeBack.AWAY -> stringResource(R.string.come_back_away, serverName)
                    else -> stringResource(R.string.come_back_trying, serverName)
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (signIn) Button(onClick = onSignIn, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.login_screen_title)) }
            else OutlinedButton(onClick = onSignIn, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.come_back_other_way)) }
        }
    }
}
