package dev.nitrate.tv

import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.core.graphics.drawable.toBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app is on the home screen once, under its name and with its own pictures, whether the box has a TV's home screen or a tablet's. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class LauncherEntryTest {
    private fun entries(category: String): List<String> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val open = Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(context.packageName)
        return context.packageManager.queryIntentActivities(open, 0).map { it.activityInfo.name }
    }

    @Test fun aTvHomeScreenListsIt() = assertEquals(listOf(MainActivity::class.java.name), entries(Intent.CATEGORY_LEANBACK_LAUNCHER))

    @Test fun anOrdinaryHomeScreenListsIt() = assertEquals(listOf(MainActivity::class.java.name), entries(Intent.CATEGORY_LAUNCHER))

    @Test fun itIsCalledRavenWithItsBannerAndIcon() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationInfo
        assertEquals("Raven", context.packageManager.getApplicationLabel(app).toString())
        assertEquals(R.drawable.banner, app.banner)
        // The banner is wide (16:9), and the icon's letter is drawn over its background.
        val banner = context.getDrawable(app.banner)!!
        assertEquals(16f / 9f, banner.intrinsicWidth.toFloat() / banner.intrinsicHeight, 0.01f)
        val icon = context.getDrawable(R.mipmap.ic_launcher)!!.toBitmap(216, 216)
        val stem = icon.getPixel(73, 93)
        assertTrue("the icon's letter is pale", Color.red(stem) > 200 && Color.blue(stem) > 180)
        val behind = icon.getPixel(190, 110)
        assertTrue("on deep red", Color.red(behind) > 80 && Color.green(behind) < 60)
    }
}
