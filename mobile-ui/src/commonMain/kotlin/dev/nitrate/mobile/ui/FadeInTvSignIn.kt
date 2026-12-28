package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.nitrate.android.writing.FadeInLogin
import dev.nitrate.android.writing.FadeInSignIn
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.writing_access_tv_cancel
import dev.nitrate.mobile.ui.res.writing_access_tv_code
import dev.nitrate.mobile.ui.res.writing_access_tv_done
import dev.nitrate.mobile.ui.res.writing_access_tv_email
import dev.nitrate.mobile.ui.res.writing_access_tv_failed
import dev.nitrate.mobile.ui.res.writing_access_tv_note
import dev.nitrate.mobile.ui.res.writing_access_tv_password
import dev.nitrate.mobile.ui.res.writing_access_tv_send
import dev.nitrate.mobile.ui.res.writing_access_tv_sending
import dev.nitrate.mobile.ui.res.writing_access_tv_sent
import dev.nitrate.mobile.ui.res.writing_access_tv_title
import dev.nitrate.mobile.ui.res.writing_access_tv_wrong_code
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Signs the user's TV in to Fade In Access: the code it shows, and the email and password, which this phone doesn't keep. */
@Composable
fun FadeInTvSignInDialog(onSend: suspend (code: String, login: FadeInLogin) -> FadeInSignIn.Sent, onDismiss: () -> Unit) {
    // Not saved with the page: a password isn't written into its saved state.
    var code by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<FadeInSignIn.Sent?>(null) }
    val scope = rememberCoroutineScope()
    val sent = result == FadeInSignIn.Sent.SENT
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.writing_access_tv_title)) },
        text = {
            if (sent) Text(stringResource(Res.string.writing_access_tv_sent))
            // The email and password say what they are, for a password manager to fill them in.
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    code, { code = it; result = null }, label = { Text(stringResource(Res.string.writing_access_tv_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    email, { email = it }, label = { Text(stringResource(Res.string.writing_access_tv_email)) }, singleLine = true, modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username + ContentType.EmailAddress },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    password, { password = it }, label = { Text(stringResource(Res.string.writing_access_tv_password)) }, singleLine = true, modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                Text(stringResource(Res.string.writing_access_tv_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (result) {
                    FadeInSignIn.Sent.WRONG_CODE -> Text(stringResource(Res.string.writing_access_tv_wrong_code), color = MaterialTheme.colorScheme.error)
                    FadeInSignIn.Sent.FAILED -> Text(stringResource(Res.string.writing_access_tv_failed), color = MaterialTheme.colorScheme.error)
                    else -> Unit
                }
            }
        },
        confirmButton = {
            if (sent) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_access_tv_done)) }
            else TextButton(
                onClick = {
                    busy = true
                    scope.launch {
                        result = onSend(code, FadeInLogin(email.trim(), password))
                        if (result == FadeInSignIn.Sent.SENT) password = ""
                        busy = false
                    }
                },
                enabled = !busy && FadeInSignIn.tidy(code).length == FadeInSignIn.CODE_LENGTH && email.isNotBlank() && password.isNotEmpty(),
            ) { Text(stringResource(if (busy) Res.string.writing_access_tv_sending else Res.string.writing_access_tv_send)) }
        },
        dismissButton = { if (!sent) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_access_tv_cancel)) } },
    )
}
