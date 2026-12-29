package dev.nitrate.core.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReleasesTest {
    private fun release(tag: String, pre: Boolean, body: String = "", apps: List<String> = listOf("mobile", "tv")) = """
        {"tag_name":"$tag","name":"Nitrate $tag","prerelease":$pre,"draft":false,"body":${"\"" + body.replace("\n", "\\n") + "\""},
         "assets":[${(apps.map { """{"name":"nitrate-$it-$tag.apk","browser_download_url":"https://example/$tag/nitrate-$it-$tag.apk"}""" } + """{"name":"SHA256SUMS","browser_download_url":"https://example/$tag/SHA256SUMS"}""").joinToString(",")}]}
    """.trimIndent()

    private val list = "[" + listOf(
        release("dev-12", true, "Phone: ...\n\n## What's new\n- Cressida ink colours\n- Auto-update\n<!-- nitrate-version-code: 1012 -->"),
        release("dev-11", true, apps = listOf("tv")),
        release("v0.3.0", false, "<!-- nitrate-version-code: 1010 -->"),
        release("dev-9", true),
        release("v0.1.8", false, "<!-- nitrate-version-code: 1008 -->"),
        release("companion-repo", false, apps = emptyList()),
    ).joinToString(",") + "]"

    @Test
    fun `picks the newest build for this app and channel`() {
        val phone = Releases.parse(list, "mobile")
        assertEquals(listOf("dev-12", "v0.3.0", "dev-9", "v0.1.8"), phone.map { it.tag })
        assertEquals(listOf("Cressida ink colours", "Auto-update"), phone.first { it.tag == "dev-12" }.notes)
        // Beta takes the newest of all; stable only full releases.
        assertEquals("dev-12", Releases.newest(phone, 1009, UpdateChannel.BETA)?.tag)
        assertNull(Releases.newest(phone, 1012, UpdateChannel.BETA))
        assertEquals("v0.3.0", Releases.newest(phone, 1003, UpdateChannel.STABLE)?.tag)
        // Betas off on a newer beta build: nothing until a stable release newer than it.
        assertNull(Releases.newest(phone, 1012, UpdateChannel.STABLE))
        assertNull(Releases.newest(phone, 1, UpdateChannel.NONE))
        // The TV app sees dev-11, which has no phone build.
        assertEquals(1011, Releases.parse(list, "tv").first { it.tag == "dev-11" }.versionCode)
    }

    private fun build(code: Int, pre: Boolean, vararg notes: String) =
        AppRelease("v$code", "Raven $code", code, pre, "a.apk", "https://example/a.apk", null, notes.toList())

    @Test
    fun `an update lists the changes of the versions it skips, the latest three at most`() {
        val all = listOf(build(1, false, "a"), build(2, false, "b"), build(3, true, "beta"), build(4, false, "d"), build(5, false, "e"), build(6, false, "f"))
        fun shown(from: Int, channel: UpdateChannel) = Releases.newest(all.shuffled(), from, channel)?.changes?.map { it.title to it.notes }
        assertEquals(listOf("Raven 6" to listOf("f")), shown(5, UpdateChannel.STABLE))
        assertEquals(listOf("Raven 6" to listOf("f"), "Raven 5" to listOf("e")), shown(4, UpdateChannel.STABLE))
        assertEquals(listOf("Raven 6", "Raven 5", "Raven 4"), shown(1, UpdateChannel.STABLE)?.map { it.first })
        // Betas are listed only for installs that take them.
        assertEquals(listOf("Raven 4", "Raven 2"), Releases.newest(all.take(4), 1, UpdateChannel.STABLE)?.changes?.map { it.title })
        assertEquals(listOf("Raven 4", "Raven 3", "Raven 2"), Releases.newest(all.take(4), 1, UpdateChannel.BETA)?.changes?.map { it.title })
    }

    @Test
    fun `a change a stable release repeats from its betas is listed once`() {
        val all = listOf(build(1, true, "one"), build(2, true, "two", "older"), build(3, true), build(4, false, "two", "one"))
        assertEquals(
            listOf(VersionChanges("Raven 4", listOf("two", "one")), VersionChanges("Raven 2", listOf("older"))),
            Releases.newest(all, 0, UpdateChannel.BETA)?.changes,
        )
    }

    @Test
    fun `a build knows its channel, and checksums are read from SHA256SUMS`() {
        assertEquals(UpdateChannel.BETA, UpdateChannel.builtFor("dev.nitrate.app.dev", "0.0.0-dev.147"))
        assertEquals(UpdateChannel.BETA, UpdateChannel.builtFor("dev.nitrate.app.dev", "0.1.153-beta"))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.builtFor("dev.nitrate.app.dev", "0.1.152"))
        assertEquals(UpdateChannel.NONE, UpdateChannel.builtFor("dev.nitrate.tv.debug", "0.1.0"))
        val sums = "abc123  nitrate-mobile-0.0.0-dev.12.apk\nDEF456 *nitrate-tv-0.0.0-dev.12.apk\n"
        assertEquals("abc123", Releases.checksum(sums, "nitrate-mobile-0.0.0-dev.12.apk"))
        assertEquals("def456", Releases.checksum(sums, "nitrate-tv-0.0.0-dev.12.apk"))
        assertNull(Releases.checksum(sums, "other.apk"))
    }

    @Test
    fun `the desktop app finds its installer, not the phone's APK`() {
        val body = """[{"tag_name":"dev-20","name":"Raven dev-20","prerelease":true,"draft":false,"body":"<!-- nitrate-version-code: 1020 -->",
            "assets":[{"name":"nitrate-mobile-0.0.0-dev.20.apk","browser_download_url":"https://example/a.apk"},
                      {"name":"nitrate-desktop-0.0.0-dev.20.zip","browser_download_url":"https://example/d.zip"},
                      {"name":"nitrate-desktop-0.0.0-dev.20.msi","browser_download_url":"https://example/d.msi"}]}]"""
        val desktop = Releases.parse(body, "desktop", ".msi")
        assertEquals("nitrate-desktop-0.0.0-dev.20.msi", desktop.single().apkName)
        assertEquals(1020, desktop.single().versionCode)
        assertEquals("nitrate-desktop-0.0.0-dev.20.zip", Releases.parse(body, "desktop", ".zip").single().apkName)
        // Phone releases are untouched by the desktop's assets.
        assertEquals("nitrate-mobile-0.0.0-dev.20.apk", Releases.parse(body, "mobile").single().apkName)
    }

    @Test
    fun `a release's Raven files are taken, or the Nitrate ones of an earlier release`() {
        fun body(vararg names: String) = """[{"tag_name":"v0.1.400","name":"Raven 0.1.400","prerelease":false,"draft":false,"body":"<!-- nitrate-version-code: 1400 -->",
            "assets":[${names.joinToString(",") { """{"name":"$it","browser_download_url":"https://example/$it"}""" }}]}]"""
        assertEquals("raven-tv-0.1.400.apk", Releases.parse(body("nitrate-tv-0.1.400.apk", "raven-tv-0.1.400.apk"), "tv").single().apkName)
        assertEquals("nitrate-tv-0.1.400.apk", Releases.parse(body("nitrate-tv-0.1.400.apk", "raven-mobile-0.1.400.apk"), "tv").single().apkName)
        assertEquals(emptyList(), Releases.parse(body("raven-mobile-0.1.400.apk"), "tv"))
    }
}
