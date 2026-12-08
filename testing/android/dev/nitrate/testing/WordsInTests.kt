package dev.nitrate.testing

import androidx.test.core.app.ApplicationProvider
import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import kotlinx.coroutines.runBlocking

/** Words as English, read from the shared strings file, for checks on screen text in the apps' tests. */
fun Words.en(): String {
    @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    org.jetbrains.compose.resources.setResourceReaderAndroidContext(ApplicationProvider.getApplicationContext<android.content.Context>())
    return runBlocking { string() }
}
