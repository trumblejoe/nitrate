package dev.nitrate.mobile.platform

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.files_export_failed
import dev.nitrate.mobile.ui.res.files_exported
import dev.nitrate.mobile.ui.res.files_unreadable
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun rememberFilePickers(onOpened: (ByteArray) -> Unit, onResult: (String) -> Unit): FilePickers {
    val context = LocalContext.current
    val opened by rememberUpdatedState(onOpened)
    val result by rememberUpdatedState(onResult)
    var pendingBytes: ByteArray? = null
    val unreadable = stringResource(Res.string.files_unreadable)
    val exported = stringResource(Res.string.files_exported)
    // The template itself (its %1$s filled in by write, outside composition).
    val exportFailed = stringResource(Res.string.files_export_failed)
    val saveText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> write(context, uri, pendingBytes, result, exported, exportFailed) }
    val saveBinary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> write(context, uri, pendingBytes, result, exported, exportFailed) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                ?.let(opened) ?: result(unreadable)
        }
    }
    return FilePickers(
        save = { name, mime, bytes ->
            pendingBytes = bytes
            if (mime.startsWith("text/")) saveText.launch(name) else saveBinary.launch(name)
        },
        open = { open.launch(arrayOf("text/*", "application/octet-stream", "application/zip", "application/xml")) },
    )
}

private fun write(context: android.content.Context, uri: Uri?, bytes: ByteArray?, onResult: (String) -> Unit, exported: String, exportFailed: String) {
    if (uri == null || bytes == null) return
    runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
        .onSuccess { onResult(exported) }
        .onFailure { onResult(exportFailed.replace("%1\$s", it.message.toString())) }
}
