package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.platform.FadeInAccessPage
import dev.nitrate.mobile.platform.PlatformBackHandler
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.writing_access_back
import dev.nitrate.mobile.ui.res.writing_access_file_cancel
import dev.nitrate.mobile.ui.res.writing_access_file_new
import dev.nitrate.mobile.ui.res.writing_access_file_save
import dev.nitrate.mobile.ui.res.writing_access_file_title
import dev.nitrate.mobile.ui.res.writing_access_file_update
import dev.nitrate.mobile.ui.res.writing_access_title
import org.jetbrains.compose.resources.stringResource

/** Fade In Access in the script's place in Writing; [cramped] (a phone sideways, typing) gives it the header's room too. */
@Composable
internal fun ColumnScope.FadeInAccessPanel(account: String, cramped: Boolean, headerActions: @Composable () -> Unit, onFile: (ByteArray) -> Unit, onBack: () -> Unit) {
    PlatformBackHandler(onBack = onBack)
    if (!cramped) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.writing_access_back)) }
        Text(stringResource(Res.string.writing_access_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
        headerActions()
    }
    FadeInAccessPage(account, Modifier.weight(1f).fillMaxWidth(), onFile)
}

/** A script downloaded in Fade In Access: into the script open here (each change shown first), a new one, or a file. */
@Composable
fun FromAccessDialog(openTitle: String, onUpdate: () -> Unit, onNew: () -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.writing_access_file_title)) },
        text = {
            Column {
                TextButton(onClick = onUpdate) { Text(stringResource(Res.string.writing_access_file_update, openTitle)) }
                TextButton(onClick = onNew) { Text(stringResource(Res.string.writing_access_file_new)) }
                TextButton(onClick = onSave) { Text(stringResource(Res.string.writing_access_file_save)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.writing_access_file_cancel)) } },
    )
}
