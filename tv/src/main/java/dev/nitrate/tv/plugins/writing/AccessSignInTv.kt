package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.writing.AccessPage
import dev.nitrate.android.writing.FadeInLogin
import dev.nitrate.android.writing.FadeInSignIn
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where signing in to Fade In on the TV is. */
internal sealed interface AccessSignIn {
    /** Which way; [email] is the sign-in kept here, [refused] when Fade In didn't take the last one. */
    data class Ways(val email: String?, val refused: Boolean = false) : AccessSignIn

    /** Waiting for the phone, with the [code] to type there (null while it's made). */
    data class Code(val code: String?) : AccessSignIn

    /** The phone couldn't be waited for. */
    data object Failed : AccessSignIn
}

/** On Fade In's sign-in page: with the sign-in kept on this TV, one sent from the phone, or on the page itself. */
@Composable
internal fun AccessSignInTv(account: String, helper: FadeInSignIn) {
    val scope = rememberCoroutineScope()
    var at by remember { mutableStateOf<AccessSignIn?>(null) }
    var kept by remember { mutableStateOf<FadeInLogin?>(null) }
    val arrival = AccessPage.signIn
    LaunchedEffect(arrival, account) {
        at = null
        if (arrival != 0 && helper.available()) {
            kept = helper.kept(account)
            at = AccessSignIn.Ways(kept?.email)
        }
    }
    fun signIn(login: FadeInLogin) {
        kept = login
        at = null
        scope.launch { if (!AccessPage.signIn(login.email, login.password)) at = AccessSignIn.Ways(login.email, refused = true) }
    }
    if (at is AccessSignIn.Code) LaunchedEffect(Unit) {
        try {
            signIn(helper.receive(account) { at = AccessSignIn.Code(it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            at = AccessSignIn.Failed
        }
    }
    at?.let { now ->
        AccessSignInDialog(
            now,
            onKept = { kept?.let(::signIn) },
            onPhone = { at = AccessSignIn.Code(null) },
            onForget = { scope.launch { helper.forget(account); kept = null; at = AccessSignIn.Ways(null) } },
            onDismiss = { at = null },
        )
    }
}

@Composable
internal fun AccessSignInDialog(at: AccessSignIn, onKept: () -> Unit, onPhone: () -> Unit, onForget: () -> Unit, onDismiss: () -> Unit) {
    TvDialog(onDismiss) {
        // Each step's own first choice.
        key(at::class, (at as? AccessSignIn.Ways)?.email) {
            val first = remember { FocusRequester() }
            TakeFocus(first)
            val lead = Modifier.focusRequester(first)
            Text(stringResource(R.string.writing_access_sign_in_title), style = MaterialTheme.typography.titleLarge)
            when (at) {
                is AccessSignIn.Ways -> {
                    if (at.refused) Text(stringResource(R.string.writing_access_sign_in_refused), color = MaterialTheme.colorScheme.error)
                    if (at.email != null) OutlinedButton(onClick = onKept, modifier = lead) { Text(stringResource(R.string.writing_access_sign_in_kept, at.email)) }
                    OutlinedButton(onClick = onPhone, modifier = if (at.email == null) lead else Modifier) { Text(stringResource(R.string.writing_access_sign_in_phone)) }
                    OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.writing_access_sign_in_here)) }
                    if (at.email != null) OutlinedButton(onClick = onForget) { Text(stringResource(R.string.writing_access_sign_in_forget)) }
                }
                is AccessSignIn.Code -> {
                    Text(stringResource(R.string.writing_access_sign_in_steps))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        at.code?.let(FadeInSignIn::shown) ?: stringResource(R.string.writing_access_sign_in_making),
                        style = if (at.code != null) MaterialTheme.typography.displaySmall else MaterialTheme.typography.bodyLarge,
                        fontFamily = if (at.code != null) FontFamily.Monospace else null, maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.writing_access_sign_in_private), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onDismiss, modifier = lead) { Text(stringResource(R.string.writing_access_file_cancel)) }
                }
                AccessSignIn.Failed -> {
                    Text(stringResource(R.string.writing_access_sign_in_failed))
                    OutlinedButton(onClick = onPhone, modifier = lead) { Text(stringResource(R.string.writing_access_retry)) }
                    OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.writing_access_sign_in_here)) }
                }
            }
        }
    }
}

/** The switch between Fade In Access and Nitrate's own scripts; [chosen] has the focus Back gives it. */
@Composable
internal fun PlaceSwitchTv(fadeIn: Boolean, chosen: FocusRequester, onFadeIn: () -> Unit, onNitrate: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple(R.string.writing_place_fade_in, fadeIn, onFadeIn), Triple(R.string.writing_place_nitrate, !fadeIn, onNitrate)).forEach { (label, on, go) ->
            FilterChip(selected = on, onClick = { if (!on) go() }, modifier = if (on) Modifier.focusRequester(chosen) else Modifier) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

/** Fade In on the Scripts page: whether it's signed in on this TV, the sign-in kept here, and whether Writing opens in it. */
@Composable
internal fun FadeInItems(account: String, helper: FadeInSignIn?, opensFirst: suspend () -> Boolean, onOpensFirst: (Boolean) -> Unit, follows: Boolean, onFollows: (Boolean) -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signedIn = remember(account) { AccessPage.signedIn(context, account) }
    var kept by remember { mutableStateOf<String?>(null) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(account) {
        first = opensFirst()
        kept = runCatching { helper?.kept(account) }.getOrNull()?.email
    }
    Text(stringResource(R.string.writing_access_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
    ListItem(
        selected = false, onClick = onOpen,
        headlineContent = { Text(stringResource(if (signedIn) R.string.writing_access_open else R.string.writing_access_sign_in_title)) },
        supportingContent = { Text(stringResource(if (signedIn) R.string.writing_access_signed_in else R.string.writing_access_signed_out)) },
    )
    kept?.let { email ->
        ListItem(
            selected = false, onClick = { scope.launch { helper?.forget(account); kept = null } },
            headlineContent = { Text(stringResource(R.string.writing_access_sign_in_forget)) },
            supportingContent = { Text(email) },
        )
    }
    ListItem(
        selected = false, onClick = { first = !first; onOpensFirst(first) },
        headlineContent = { Text(stringResource(R.string.writing_access_first)) },
        supportingContent = { Text(stringResource(R.string.writing_access_first_note)) },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = first, onCheckedChange = null) },
    )
    ListItem(
        selected = false, onClick = { onFollows(!follows) },
        headlineContent = { Text(stringResource(R.string.writing_fadein_follow)) },
        supportingContent = { Text(stringResource(R.string.writing_fadein_follow_note)) },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = follows, onCheckedChange = null) },
    )
}
