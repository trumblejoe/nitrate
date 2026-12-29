package dev.nitrate.tv

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Nitrate is on the home screen once, whether the box has a TV's home screen or a tablet's. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class LauncherEntryTest {
    private fun entries(category: String): List<String> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val open = Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(context.packageName)
        return context.packageManager.queryIntentActivities(open, 0).map { it.activityInfo.name }
    }

    @Test fun aTvHomeScreenListsIt() = assertEquals(listOf(MainActivity::class.java.name), entries(Intent.CATEGORY_LEANBACK_LAUNCHER))

    @Test fun anOrdinaryHomeScreenListsIt() = assertEquals(listOf(MainActivity::class.java.name), entries(Intent.CATEGORY_LAUNCHER))
}
