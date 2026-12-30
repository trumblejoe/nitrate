package dev.raven.core.pages

import dev.raven.core.playlists.PlaylistRecord
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DisplayProfilesTest {
    private fun list(vararg p: Pair<String, String>) = DisplayProfiles.profilesJson(p.map { DisplayProfile(it.first, it.second) })

    @Test
    fun sharedAndProfileNames() {
        assertEquals("pages", DisplayProfiles.scoped("a", "pages"))
        assertEquals("tracks", DisplayProfiles.scoped("a", "tracks"))
        assertEquals("layout:custom/x", DisplayProfiles.scoped("a", "layout:custom/x"))
        assertEquals("p:a:layout:home", DisplayProfiles.scoped("a", "layout:home"))
        assertEquals("p:a:rows", DisplayProfiles.scoped("a", "rows"))
        assertEquals("p:a:view:browse/lib", DisplayProfiles.scoped("a", "view:browse/lib"))
    }

    @Test
    fun oldSettingsBecomeMySettings() {
        val old = mapOf("rows" to "R", "prefs" to "P", "pages" to "G", "tracks" to "T", "layout:home" to "H", "layout:custom/x" to "C")
        val m = DisplayProfiles.migrate(old, "My settings") { """{"hideSpoilers":true}""" }
        assertEquals(
            mapOf(
                "p:migrated:rows" to "R", "p:migrated:prefs" to "P", "p:migrated:layout:home" to "H",
                "pages" to "G", "tracks" to "T", "layout:custom/x" to "C",
                "shared" to """{"hideSpoilers":true}""",
                "profiles" to list("migrated" to "My settings"),
            ),
            m,
        )
        assertFalse(DisplayProfiles.isLegacy(m))
        assertEquals(m, DisplayProfiles.migrate(m, "My settings") { null })
    }

    @Test
    fun copyAndRemoveAProfile() {
        val e = mapOf("p:a:rows" to "R", "p:a:prefs" to "P", "p:b:rows" to "X", "pages" to "G")
        assertEquals(mapOf("p:c:rows" to "R", "p:c:prefs" to "P"), DisplayProfiles.copy(e, "a", "c"))
        assertEquals(mapOf("p:b:rows" to "X", "pages" to "G"), DisplayProfiles.without(e, "a"))
        assertTrue(DisplayProfiles.copy(e, "tv", "c").isEmpty())
    }

    @Test
    fun mergeKeepsBothDevicesChanges() {
        val base = mapOf("p:tv1:rows" to "1", "p:ph:rows" to "1", "tracks" to "t")
        val local = mapOf("p:tv1:rows" to "2", "p:ph:rows" to "1", "tracks" to "t") // the TV changed its rows
        val remote = mapOf("p:tv1:rows" to "1", "p:ph:rows" to "9", "tracks" to "t2") // the phone changed its own
        assertEquals(mapOf("p:tv1:rows" to "2", "p:ph:rows" to "9", "tracks" to "t2"), DisplayProfiles.merge(base, local, remote))
    }

    private fun merged(name: String, base: String?, local: String, remote: String): String =
        DisplayProfiles.merge(listOfNotNull(base?.let { name to it }).toMap(), mapOf(name to local), mapOf(name to remote)).getValue(name)

    @Test
    fun aPlaylistWatchedOnTwoDevicesKeepsBoth() {
        fun raw(r: PlaylistRecord) = Json.encodeToString(PlaylistRecord.serializer(), r)
        val base = PlaylistRecord("p", watched = setOf("a", "b"), resume = mapOf("c" to 100_000, "d" to 100_000, "x" to 90_000), lastId = "b", lastAtMs = 10)
        // Here c is finished and b unmarked; there d is finished, e begun and x carried on with, later.
        val here = base.copy(watched = setOf("a", "c"), resume = mapOf("d" to 100_000, "x" to 95_000), lastId = "c", lastAtMs = 20, startYear = 2024)
        val there = base.copy(watched = setOf("a", "b", "d"), resume = mapOf("c" to 100_000, "e" to 70_000, "x" to 99_000), lastId = "e", lastAtMs = 30)
        val both = PlaylistRecord("p", watched = setOf("a", "c", "d"), resume = mapOf("e" to 70_000, "x" to 99_000), lastId = "e", lastAtMs = 30, startYear = 2024)
        for ((mine, theirs) in listOf(here to there, there to here)) {
            assertEquals(both, Json.decodeFromString(PlaylistRecord.serializer(), merged("plrecord:p", raw(base), raw(mine), raw(theirs))))
        }
        // New on both.
        val (one, two) = PlaylistRecord("p", watched = setOf("a"), lastId = "a", lastAtMs = 5) to PlaylistRecord("p", watched = setOf("b"), lastId = "b", lastAtMs = 4)
        assertEquals(one.copy(watched = setOf("a", "b")), Json.decodeFromString(PlaylistRecord.serializer(), merged("plrecord:p", null, raw(one), raw(two))))
    }

    @Test
    fun aWatchlistChangedOnTwoDevicesKeepsBoth() {
        fun list(name: String, vararg ids: String) = """{"id":"1","name":"$name","titles":[${ids.joinToString(",") { """{"id":"$it"}""" }}]}"""
        // Renamed, b taken out and c added here; a taken out and d added there.
        assertEquals(list("Mine", "d", "c"), merged("watchlist:1", list("L", "a", "b"), list("Mine", "a", "c"), list("L", "b", "d")))
        assertEquals(list("Mine", "b", "c"), merged("watchlist:1", "{torn", list("Mine", "b", "c"), list("L", "d"))) // unreadable: this device's
    }

    @Test
    fun bookmarksOfOneBookFromTwoDevicesKeepBoth() {
        fun mark(id: String, at: Int, note: String = "") = """{"id":"$id","positionMs":$at,"note":"$note"}"""
        assertEquals(
            "[${mark("c", 5)},${mark("a", 10, "good")},${mark("d", 30)}]",
            merged("bookmarks:x", "[${mark("a", 10)},${mark("b", 20)}]", "[${mark("a", 10, "good")},${mark("d", 30)}]", "[${mark("c", 5)},${mark("a", 10)},${mark("b", 20)}]"),
        )
    }

    @Test
    fun mergeRemovals() {
        val base = mapOf("a" to "1", "b" to "1")
        assertEquals(mapOf("b" to "1"), DisplayProfiles.merge(base, mapOf("b" to "1"), base)) // removed here
        assertEquals(mapOf("a" to "1"), DisplayProfiles.merge(base, base, mapOf("a" to "1"))) // removed there
    }

    @Test
    fun mergeProfileLists() {
        val base = mapOf("profiles" to list("a" to "Living room", "b" to "Phone"))
        val local = mapOf("profiles" to list("a" to "Lounge", "b" to "Phone", "c" to "Tablet")) // renamed a, added c
        val remote = mapOf("profiles" to list("a" to "Living room", "d" to "Bedroom")) // removed b, added d
        val merged = DisplayProfiles.profilesOf(DisplayProfiles.merge(base, local, remote))
        assertEquals(listOf("a" to "Lounge", "d" to "Bedroom", "c" to "Tablet"), merged.map { it.id to it.name })
    }
}
