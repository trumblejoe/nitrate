package dev.raven.mobile

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.pages.DeviceKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.DisplayProfiles
import dev.raven.core.pages.TvMenuStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class DisplayProfilesStoreTest {
    private val user = "profiles-user"
    private fun store() = DisplaySettingsStore(ApplicationProvider.getApplicationContext<Context>(), DeviceKind.TV, "Living room TV")
        .also { runBlocking { it.import(user, emptyMap()); it.useProfile(user, "tv") } }

    @Test
    fun aChangeOnABuiltInProfileStartsANamedOneAndNeverChangesTheDefault() = runBlocking {
        val s = store()
        assertEquals("tv", s.activeProfile(user).first())
        s.savePrefs(user, DisplayPrefs(tvMenu = TvMenuStyle.RADIAL))
        val active = s.activeProfile(user).first()
        assertFalse(DisplayProfiles.isBuiltIn(active))
        assertEquals(listOf("Living room TV"), s.profiles(user).first().map { it.name })
        assertTrue(s.export(user).keys.none { it.startsWith("p:tv:") })
        // Back on the built-in TV profile: still the defaults.
        s.useProfile(user, "tv")
        assertEquals(TvMenuStyle.OVERLAY, s.prefs(user).first().tvMenu)
        s.useProfile(user, active)
        assertEquals(TvMenuStyle.RADIAL, s.prefs(user).first().tvMenu)
    }

    /** Settings saved by a version that had franchise hubs still read, with what's left of them. */
    @Test
    fun settingsWithRemovedFieldsStillRead() = runBlocking {
        val s = store()
        s.savePrefs(user, DisplayPrefs(tvMenu = TvMenuStyle.TOP))
        val active = s.activeProfile(user).first()
        val key = "p:$active:prefs"
        val all = s.export(user)
        val old = all.getValue(key).removeSuffix("}") + ""","franchiseOrders":{"p1":"AIRED"},"franchiseHidden":["p2"]}"""
        s.import(user, all + (key to old))
        s.useProfile(user, active)
        assertEquals(TvMenuStyle.TOP, s.prefs(user).first().tvMenu)
    }

    /** Rows with a look of their own are found on every page, by name, and put back one at a time or all together. */
    @Test
    fun rowLooksAreListedAndPutBack() = runBlocking {
        val s = store()
        val wide = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE)
        val row = dev.raven.core.rows.MediaRow("home/latest/a", dev.raven.core.words.Words.plain("Latest films"), emptyList(), dev.raven.core.rows.RowDisplay())
        val favorites = dev.raven.core.pages.RowSource.Collection("c1", "Favorites")
        s.save(user, row, wide)
        s.saveLayout(user, "home", dev.raven.core.pages.PageLayout(listOf(dev.raven.core.pages.RowEntry("r1", favorites, display = wide), dev.raven.core.pages.RowEntry("r2", favorites))))
        s.saveLayout(user, "custom/p1", dev.raven.core.pages.PageLayout(listOf(dev.raven.core.pages.RowEntry("r3", favorites, title = "Mine", display = wide))))
        suspend fun names() = s.rowLooks(user).first().associate { it.key to it.title }
        val plain = { t: String -> dev.raven.core.words.Words.plain(t) }
        assertEquals(mapOf("custom/r1" to plain("Favorites"), "custom/r3" to plain("Mine"), "home/latest/a" to plain("Latest films")), names())
        assertEquals(mapOf("custom/r1" to "home", "custom/r3" to "custom/p1", "home/latest/a" to "home"), s.rowLooks(user).first().associate { it.key to it.page })
        s.clearRowLooks(user, setOf("custom/r1"))
        assertEquals(setOf("custom/r3", "home/latest/a"), names().keys)
        s.clearRowLooks(user)
        assertTrue(names().isEmpty())
        assertTrue(s.overrides(user).first().isEmpty())
        // The rows themselves stay.
        assertEquals(listOf("r1", "r2"), s.layout(user, "home").first().entries.map { it.id })
    }

    @Test
    fun spoilerHidingIsTheSameInEveryProfileAndDoesNotStartOne() = runBlocking {
        val s = store()
        s.savePrefs(user, DisplayPrefs(hideSpoilers = true))
        assertEquals("tv", s.activeProfile(user).first())
        val other = s.createProfile(user, "Bedroom", from = "phone")
        assertEquals(other, s.activeProfile(user).first())
        assertTrue(s.prefs(user).first().hideSpoilers)
    }

    @Test
    fun followingMyOwnProgressOnAShowIsTheSameInEveryProfileAndDoesNotStartOne() = runBlocking {
        val s = store()
        s.savePrefs(user, DisplayPrefs(ownSpoilerShows = setOf("series-1")))
        assertEquals("tv", s.activeProfile(user).first())
        s.createProfile(user, "Bedroom", from = "phone")
        assertEquals(setOf("series-1"), s.prefs(user).first().ownSpoilerShows)
    }

    @Test
    fun newProfileCopiesItsStartingPointAndDeletingFallsBack() = runBlocking {
        val s = store()
        val a = s.createProfile(user, "Lounge", from = "tv")
        s.savePrefs(user, DisplayPrefs(tvMenu = TvMenuStyle.TOP))
        val b = s.createProfile(user, "Lounge copy", from = a)
        assertEquals(TvMenuStyle.TOP, s.prefs(user).first().tvMenu)
        s.deleteProfile(user, b)
        assertEquals("tv", s.activeProfile(user).first())
        assertEquals(listOf("Lounge"), s.profiles(user).first().map { it.name })
    }

    @Test
    fun oldSettingsBecomeMySettings() = runBlocking {
        val s = store()
        s.import(user, mapOf("prefs" to """{"hideSpoilers":true,"tvMenu":"TOP"}""", "pages" to "[]"))
        s.useProfile(user, "tv")
        assertTrue(s.migrateLocal(user))
        val keys = s.export(user).keys
        assertTrue("p:migrated:prefs" in keys && "pages" in keys && "shared" in keys)
        // A device that hasn't chosen yet uses My settings.
        val fresh = DisplaySettingsStore(ApplicationProvider.getApplicationContext<Context>(), DeviceKind.PHONE, "Pixel")
        assertEquals("tv", fresh.activeProfile(user).first()) // this device chose TV above
        assertTrue(s.prefs(user).first().hideSpoilers)
    }
}
