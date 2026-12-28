package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.platform.showsFadeInAccess
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** Where the writer is in Writing: Fade In Access, or Nitrate's own scripts. */
internal enum class WritingPlace { FADE_IN, NITRATE }

/** The switch between the two, in the same place on both. */
@Composable
internal fun PlaceSwitch(fadeIn: Boolean, onFadeIn: () -> Unit, onNitrate: () -> Unit) {
    val accent = accentColor()
    Row(Modifier.padding(vertical = 6.dp).clip(pillShape()).background(MaterialTheme.colorScheme.surfaceContainerHigh).selectableGroup()) {
        listOf(Triple(Res.string.writing_place_fade_in, fadeIn, onFadeIn), Triple(Res.string.writing_place_nitrate, !fadeIn, onNitrate)).forEach { (label, chosen, go) ->
            Text(
                stringResource(label), maxLines = 1,
                style = MaterialTheme.typography.labelLarge, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                color = if (chosen) contentOn(accent) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(pillShape()).background(if (chosen) accent else androidx.compose.ui.graphics.Color.Transparent)
                    // The chosen one too: over the Scripts page, Nitrate is back to the script.
                    .selectable(chosen, role = Role.Tab, onClick = go).padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}

/** Fade In on the Scripts page: whether it's signed in here, whether Writing opens in it, and signing the TV in. */
@Composable
internal fun FadeInSection(signedIn: Boolean, opensFirst: Boolean, onOpen: () -> Unit, onOpensFirst: (Boolean) -> Unit, follows: Boolean, onFollows: (Boolean) -> Unit, onTvSignIn: (() -> Unit)?) {
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(Res.string.writing_access_title), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(horizontal = 16.dp))
        if (showsFadeInAccess) {
            ListItem(
                headlineContent = { Text(stringResource(if (signedIn) Res.string.writing_access_signed_in else Res.string.writing_access_signed_out)) },
                trailingContent = { TextButton(onClick = onOpen) { Text(stringResource(if (signedIn) Res.string.writing_access_open else Res.string.writing_access_sign_in)) } },
            )
            ListItem(
                modifier = Modifier.toggleable(opensFirst, role = Role.Switch, onValueChange = onOpensFirst),
                headlineContent = { Text(stringResource(Res.string.writing_access_first)) },
                supportingContent = { Text(stringResource(Res.string.writing_access_first_note)) },
                trailingContent = { Switch(opensFirst, onCheckedChange = null) },
            )
            ListItem(
                modifier = Modifier.toggleable(follows, role = Role.Switch, onValueChange = onFollows),
                headlineContent = { Text(stringResource(Res.string.writing_fadein_follow)) },
                supportingContent = { Text(stringResource(Res.string.writing_fadein_follow_note)) },
                trailingContent = { Switch(follows, onCheckedChange = null) },
            )
        } else TextButton(onClick = onOpen, modifier = Modifier.padding(start = 4.dp)) { Text(stringResource(Res.string.writing_access_open_browser)) }
        if (onTvSignIn != null) TextButton(onClick = onTvSignIn, modifier = Modifier.padding(start = 4.dp)) { Text(stringResource(Res.string.writing_access_tv_title)) }
    }
}

/** [why] a script can't go into its own file in Fade In, and whether to send it as a new one. */
@Composable
fun SendAsNewDialog(why: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.writing_fadein_as_new_title)) },
        text = { Text(why) },
        confirmButton = { TextButton(onClick = onSend) { Text(stringResource(Res.string.writing_fadein_as_new)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_fadein_as_new_cancel)) } },
    )
}

/** A script from Fade In Access: into the script called [openTitle] (each change shown first), a new one, or a file. */
@Composable
fun FromAccessDialog(openTitle: String, onUpdate: () -> Unit, onNew: () -> Unit, onSave: (() -> Unit)?, title: String = stringResource(Res.string.writing_access_file_title), onDismiss: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TextButton(onClick = onUpdate) { Text(stringResource(Res.string.writing_access_file_update, openTitle)) }
                TextButton(onClick = onNew) { Text(stringResource(Res.string.writing_access_file_new)) }
                if (onSave != null) TextButton(onClick = onSave) { Text(stringResource(Res.string.writing_access_file_save)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_access_file_cancel)) } },
    )
}
