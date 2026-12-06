package dev.nitrate.mobile

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Every entry in the shared strings files can be read in the phone app, so no screen opens without its text. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StringsLoadTest {
    @Test fun everyStringLoads() {
        // The app's resources provider sets this at start; Robolectric doesn't run it.
        @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(ApplicationProvider.getApplicationContext<android.content.Context>())
        val check = runBlocking { dev.nitrate.mobile.ui.readEveryString() }
        assertTrue("no strings were found at all", check.read > 0)
        assertEquals("strings that can't be read", emptyList<String>(), check.unreadable)
    }
}
