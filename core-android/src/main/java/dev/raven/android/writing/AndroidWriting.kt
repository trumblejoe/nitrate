package dev.raven.android.writing

import android.content.Context
import dev.raven.core.MediaServer

/** Scripts in the app's files folder, where Android has always kept them. */
fun WritingStore(context: Context, repository: MediaServer) = WritingStore(context.filesDir.absolutePath, repository)
