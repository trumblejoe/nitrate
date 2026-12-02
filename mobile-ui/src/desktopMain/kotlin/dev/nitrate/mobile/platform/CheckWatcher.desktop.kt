package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable

/** Not on computers: watching the TV check needs a phone's camera and microphone (the page says so). */
@Composable
actual fun rememberCheckWatcher(): CheckWatcher? = null
