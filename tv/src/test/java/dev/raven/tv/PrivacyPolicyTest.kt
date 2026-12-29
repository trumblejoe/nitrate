package dev.raven.tv

import dev.raven.tv.ui.settings.PRIVACY_PARTS
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The policy in the app and the one the Appstore links to (docs/privacy.md) say the same. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PrivacyPolicyTest {
    @Test fun sameAsThePublishedOne() {
        val app = RuntimeEnvironment.getApplication()
        val inApp = PRIVACY_PARTS.map { (title, words) -> app.getString(title) to app.getString(words) }
        val published = File("../docs/privacy.md").readText().split("\n## ").drop(1)
            .map { part -> part.substringBefore("\n") to part.substringAfter("\n").trim() }
        assertEquals(published, inApp)
    }
}
