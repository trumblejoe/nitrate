package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable

/** Not here yet: the audio sync check needs Android's camera and microphone timing. */
@Composable
actual fun rememberSyncMeter(): SyncMeter? = null

@Composable
actual fun rememberCameraAndMicPermission(onGranted: () -> Unit, onRefused: (askAgain: Boolean) -> Unit): (proceed: () -> Unit) -> Unit = { it() }

@Composable
actual fun rememberOpenAppSettings(): (() -> Unit)? = null

@Composable
actual fun KeepScreenOn(on: Boolean) = Unit
