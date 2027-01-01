package dev.raven.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import com.github.takahirom.roborazzi.captureRoboImage
import dev.raven.android.AndroidPlatform
import dev.raven.android.AppContainer
import dev.raven.android.AppPlatform
import dev.raven.core.details.DetailsLook
import dev.raven.core.family.ChildLimits
import dev.raven.core.family.TitleLockSettings
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.ItemKind
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.BrowseView
import dev.raven.core.pages.LibraryTab
import dev.raven.core.pages.LibraryTabKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.playback.AudioCodecCaps
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.VideoCodecCaps
import dev.raven.tv.ui.HoldBack
import dev.raven.tv.ui.RavenNavHost
import dev.raven.tv.ui.TvRequest
import dev.raven.tv.ui.family.ChildLimitsDialog
import dev.raven.tv.ui.family.FamilyScreen
import dev.raven.tv.ui.pages.LocalTvContainer
import dev.raven.tv.ui.theme.RavenTheme
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Appstore listing's screenshots (docs/appstore.md "Screenshots"): the whole app, signed in to a real server with
 * its real client, pressed through with the remote's keys. Drawn by `tools/store-screenshots.sh`; skipped unless
 * RAVEN_STORE_URL is set. PNGs (1920 x 1080) land in tv/build/outputs/store.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class StoreScreenshotsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Takes the file in as a real decoder would, so the player plays it (its pictures: [showFrame]). */
    @get:Rule val decoders = androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val url = System.getenv("RAVEN_STORE_URL")
    private lateinit var container: AppContainer
    private val requests = kotlinx.coroutines.flow.MutableStateFlow<TvRequest?>(null)

    /** A settings page drawn by itself in place of the app; null: the app. */
    private val alone = androidx.compose.runtime.mutableStateOf<(@Composable (AppContainer) -> Unit)?>(null)

    @org.junit.After fun stopSyncing() { if (::container.isInitialized) container.settingsSync.stop() }

    /** Real answers take real time: each 100 ms of the app's clock waits [REAL_MS] for them. */
    private fun settle(ms: Long) = repeat((ms / 100).toInt()) { compose.mainClock.advanceTimeBy(100); Thread.sleep(REAL_MS); compose.waitForIdle() }

    private fun there(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()
    private fun shows(words: String) = there(hasText(words, substring = true, ignoreCase = true))

    private fun until(what: String, step: Long = 500, cond: () -> Boolean) {
        repeat(120) { if (cond()) return; settle(step) }
        check(cond()) { "$what: ${shown()}" }
    }

    private fun said(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().flatMap { n ->
        n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } +
            n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }
    }.distinct().take(80)

    private fun shown() = "shown ${said(SemanticsMatcher("any") { true })}; focused ${said(isFocused())}"

    private fun press(vararg codes: Int) = codes.forEach { code ->
        val at = android.os.SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) compose.runOnUiThread {
            val event = KeyEvent(at, at, action, code, 0)
            if (!HoldBack.take(event)) compose.activity.dispatchKeyEvent(event)
        }
        settle(1_200)
    }

    private fun shoot(name: String, settleMs: Long = 3_000) {
        settle(settleMs)
        compose.onRoot().captureRoboImage("build/outputs/store/$name.png")
    }

    private fun start(style: AppStyle = AppStyle.GLASS, change: (DisplayPrefs) -> DisplayPrefs = { it }, setup: suspend (AppContainer, String) -> Unit = { _, _ -> }) {
        assumeTrue("Set RAVEN_STORE_URL to draw the store's screenshots", url != null)
        // The times on screen ("Ends at") are an evening's, whenever this runs.
        val ahead = Math.floorMod(19 - java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).hour + 11, 24) - 11
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Etc/GMT" + if (ahead > 0) "-$ahead" else "+${-ahead}"))
        val platform = AndroidPlatform(compose.activity, "Raven", "0")
        container = AppContainer(object : AppPlatform by platform {
            override fun serverEngine() = OkHttp.create { addInterceptor(ListingTitles()) }
            // The test's own device decodes nothing: a Fire TV Stick 4K's formats, so films play as they are, as there.
            override fun probeCapabilities() = DeviceCapabilities(
                video = listOf("h264", "hevc", "vp9", "av1").associateWith { VideoCodecCaps(it, DeviceCapabilities.VIDEO_CODECS.getValue(it), "c2.amazon.$it", hardware = true, maxWidth = 3840, maxHeight = 2160, tenBit = it != "h264") },
                audio = listOf("aac", "mp3", "flac", "opus", "ac3", "eac3").associateWith { AudioCodecCaps(it, "c2.amazon.$it", passthrough = it.endsWith("ac3")) },
                hdr = setOf("HDR10", "HLG", "HDR10Plus", "DOVI"), displayWidth = 3840, displayHeight = 2160, model = "AFTKM",
            )
            override fun capabilitiesNow(probed: DeviceCapabilities) = probed
        }, "Raven", "0")
        runBlocking {
            container.server.login(url!!, System.getenv("RAVEN_STORE_USER") ?: "demo", System.getenv("RAVEN_STORE_PASSWORD").orEmpty())
            container.setup.finish()
        }
        @OptIn(coil3.annotation.DelicateCoilApi::class)
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(compose.activity).imageDecoderEnabled(false).build())
        @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(compose.activity)
        compose.setContent { RavenTheme { CompositionLocalProvider(LocalTvContainer provides container) { val page = alone.value; if (page == null) RavenNavHost(container, requests) else androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { page(container) } } } }
        until("Home has its titles") { shows("Caminandes") }
        // Once signed in: that brings the account's stored settings, and others use this account too.
        runBlocking {
            val user = container.server.userId!!
            container.displaySettings.import(user, emptyMap())
            container.displaySettings.savePrefs(user, change(style.settings.copy(style = style)).let { it.copy(
                // No holiday's effects: the listing is up all year.
                effects = it.effects.copy(seasonal = false),
            ) })
            setup(container, user)
        }
        settle(4_000)
    }

    private fun id(name: String) = runBlocking { container.server.findTitles(name, listOf(ItemKind.MOVIE)).first { it.name.startsWith(name) }.id }

    /** Real frames need a real decoder, which the test's device hasn't got: the film's own frame at the time the player shows, in the picture's place. */
    private fun showFrame() = compose.runOnUiThread {
        fun find(v: android.view.View): androidx.media3.ui.PlayerView? = v as? androidx.media3.ui.PlayerView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        val picture = find(compose.activity.window.decorView) ?: error("no player") // English on purpose: a test's own failure
        picture.overlayFrameLayout!!.addView(android.widget.ImageView(compose.activity).apply { setImageBitmap(android.graphics.BitmapFactory.decodeFile(System.getenv("RAVEN_STORE_FRAME"))) })
    }

    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER
    private val menu = KeyEvent.KEYCODE_MENU

    @Test fun home() { start(); press(down, right); shoot("1-home") }

    @Test fun details() {
        start(change = { it.copy(detailsStyle = DetailsLook.SIDE_PANEL.style) })
        requests.value = TvRequest.Open(id("Caminandes: Gran Dillama"))
        until("the film's page") { shows("Resume") && shows("Directed by") }
        shoot("2-details")
    }

    @Test fun player() {
        start()
        requests.value = TvRequest.Play(id("Caminandes: Llamigos"))
        until("the player is open") { said(isFocused()) == listOf("Caminandes: Llamigos") }
        press(down)
        // Caught as soon as it plays: what stands in for the decoders here gives up after a while, and the film would be converted.
        until("playing from where it was left", step = 100) { shows("1:5") && shows("-0:3") && shows("Audio") && (shows("Pause") || there(hasContentDescription("Pause"))) }
        showFrame()
        shoot("3-player", settleMs = 300)
        check(!shows("Transcoding") && shows("1:5")) { "the file plays as it is: ${shown()}" }
    }

    @Test fun rows() { start(AppStyle.STEADY); press(down, right, right); shoot("4-rows") }

    @Test fun mainMenu() { start(); press(down, right, menu); shoot("5-menu") }

    @Test fun customize() {
        start()
        press(menu, *IntArray(6) { down }, ok)
        until("the panel") { shows("Every page") }
        shoot("6-customize")
    }

    @Test fun library() {
        start(change = { it.copy(libraryView = BrowseView.COVERFLOW) }) { c, user ->
            val movies = c.server.views().first { it.collection == CollectionKind.MOVIES }.id
            c.displaySettings.saveLibraryTabs(user, movies, listOf(LibraryTab("all", LibraryTabKind.ALL)))
        }
        press(menu, down, down, down, ok)
        until("the library") { shows("Cover flow") && shows("Gran Dillama") }
        press(down, right)
        shoot("7-library")
    }

    @Test fun style() { start(AppStyle.POSTER_BOARD); press(down, right); shoot("8-style") }

    @Test fun family() {
        start()
        val limits = ChildLimits()
        runBlocking {
            val user = container.server.userId!!
            container.family.setParentPin("2468")
            container.family.setSettings(TitleLockSettings(aboveAge = 12))
            val mia = container.displaySettings.createProfile(user, "Mia", "tv")
            container.displaySettings.profiles(user).first().firstOrNull { it.id != mia }?.let { container.displaySettings.renameProfile(user, it.id, "Alex") }
            container.childTime.setLimits("$user:$mia", limits)
        }
        alone.value = { c ->
            FamilyScreen(c, onBack = {}, startOpen = true)
            ChildLimitsDialog("Mia", limits, onChange = {}, onDismiss = {})
        }
        shoot("9-family")
    }

    private companion object { const val REAL_MS = 25L }
}

/**
 * Between the app and the server: answers hold only the titles cleared for a store listing ([CLEARED]), and nothing the
 * app would save (settings, marks, sessions) reaches a server other people share.
 */
private class ListingTitles : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val path = request.url.encodedPath
        if (request.method != "GET" && !path.endsWith("/AuthenticateByName") && !path.endsWith("/PlaybackInfo")) {
            return okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(204).message("Kept here") // English on purpose: a test's own answer
                .body(okhttp3.ResponseBody.Companion.run { ByteArray(0).toResponseBody(null) }).build()
        }
        val answer = chain.proceed(if (path.endsWith("/Resume")) request.newBuilder().url(partWay(request.url)).build() else request)
        val type = answer.body.contentType()
        if (type?.subtype != "json") return answer
        val text = answer.body.string()
        val kept = runCatching { keep(Json.parseToJsonElement(text)).toString() }.getOrDefault(text)
        return answer.newBuilder().body(okhttp3.ResponseBody.Companion.run { kept.toResponseBody(type) }).build()
    }

    private fun keep(e: JsonElement): JsonElement = when (e) {
        is JsonArray -> JsonArray(e.filter(::cleared).map(::keep))
        is JsonObject -> JsonObject(e.filterKeys { it != "PrimaryImageTag" || "ServerId" !in e || "Policy" !in e }.mapValues { (key, value) -> if (key == "UserData") marks(e["Id"]) else keep(value) })
        else -> e
    }

    /** The account is everyone's: what others watched on it is left out, and two films are part way through. */
    private fun marks(id: JsonElement?): JsonElement {
        val at = PART_WAY[(id as? JsonPrimitive)?.content]
        return Json.parseToJsonElement(
            """{"Played":false,"IsFavorite":false,"PlayCount":0,"Key":"k","ItemId":"k","PlaybackPositionTicks":${(at?.first ?: 0) * 10_000_000L}${at?.let { ",\"PlayedPercentage\":${it.second}" }.orEmpty()}}""",
        )
    }

    /** What the server would say is part way through: those two. */
    private fun partWay(url: okhttp3.HttpUrl) = url.newBuilder().encodedPath(url.encodedPath.substringBefore(if ("/UserItems/" in url.encodedPath) "/UserItems/" else "/Items/") + "/Items")
        .apply { url.queryParameterNames.filter { it.equals("parentId", true) || it.equals("mediaTypes", true) }.forEach { removeAllQueryParameters(it) } }
        .addQueryParameter("ids", PART_WAY.keys.joinToString(",")).build()

    private fun cleared(e: JsonElement): Boolean {
        val o = e as? JsonObject ?: return true
        fun said(key: String) = (o[key] as? JsonPrimitive)?.content
        if (said("Type") !in TITLES) return true
        return CLEARED.any { said("Name").orEmpty().startsWith(it) }
    }

    private companion object {
        /** Caminandes: Gran Dillama and Llamigos on the demo server: seconds watched, and how much of it that is. */
        val PART_WAY = mapOf("1056b7d34f0fa0b8ce635428e8b27f37" to (62 to 42), "c7eb95d14156c803611cf4a78ac469f6" to (115 to 77))

        val TITLES = setOf("Movie", "Series", "Season", "Episode", "MusicAlbum", "Audio", "MusicArtist", "MusicVideo", "Playlist", "BoxSet")

        /** Blender's open films, pictures and all (CC BY; the credit is in the listing's description). */
        val CLEARED = listOf("Caminandes")
    }
}
