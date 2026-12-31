package dev.raven.mobile

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.assertIsFocused
import dev.raven.core.words.Words

import dev.raven.android.startProfile
import dev.raven.android.words.text
import dev.raven.core.playback.TrackPill as P
import dev.raven.core.playback.TrackMark as M
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollTo
import dev.raven.mobile.ui.LowerQualityPrompt
import dev.raven.mobile.ui.RepackagePrompt
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.Alignment
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.raven.android.AppContainer
import dev.raven.testing.FakeServer
import dev.raven.testing.en
import dev.raven.mobile.ui.AppActions
import dev.raven.mobile.ui.GestureFeedbackView
import dev.raven.mobile.ui.ConnectScreen
import dev.raven.core.downloads.DownloadQuality
import dev.raven.core.downloads.DownloadRecord
import dev.raven.core.downloads.DownloadState
import dev.raven.core.downloads.DownloadsData
import dev.raven.core.downloads.MemoryDownloadStore
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.mobile.ui.DetailsScreen
import dev.raven.mobile.ui.SettingsTab
import dev.raven.mobile.ui.DownloadsScreen
import dev.raven.mobile.ui.SearchScreen
import dev.raven.mobile.ui.ManageItemScreen
import dev.raven.mobile.ui.ServerAdminScreen
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.pages.AccentMode
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.ItemQuery
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLayout
import dev.raven.core.pages.QuerySort
import dev.raven.core.pages.RowEntry
import dev.raven.core.pages.RowSource
import dev.raven.core.pages.WatchFilter
import dev.raven.mobile.ui.PageEditor
import dev.raven.mobile.ui.ProvideDisplayPrefs
import dev.raven.mobile.ui.RowBuilderDialog
import dev.raven.mobile.ui.SettingsScreen
import dev.raven.mobile.ui.SettingsPageScreen
import dev.raven.mobile.ui.SettingsPage
import dev.raven.mobile.ui.ChatTapAway
import dev.raven.mobile.ui.PlayerChatOver
import dev.raven.mobile.ui.PlayerLayout
import dev.raven.mobile.ui.SmallPictureOverlay
import dev.raven.mobile.ui.WritingScreen
import dev.raven.mobile.ui.TransferDialog
import dev.raven.mobile.ui.GestureFeedback
import dev.raven.mobile.ui.GestureFeedbackView
import dev.raven.mobile.ui.TrickplayPreview
import dev.raven.mobile.ui.UpNextCard
import dev.raven.mobile.ui.CreditSceneBanner
import dev.raven.core.model.TrickplayInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import dev.raven.mobile.ui.LoginScreen
import dev.raven.mobile.ui.MainScreen
import dev.raven.mobile.ui.RavenTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performMouseInput
import org.junit.Rule
import dev.raven.mobile.ui.SessionScenePeople
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.flow.first
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the main phone/tablet screens against [FakeServer] so layouts can be checked without a
 * device. PNGs land in build/outputs/roborazzi. Images are blank placeholders (no network).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-night-xxhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = mutableListOf<AppContainer>()

    /** Its settings sync would otherwise still write this test's into the file the next one uses (one process, one file, another server). */
    @org.junit.After fun stopSyncing() = made.forEach { it.settingsSync.stop() }

    private fun shoot(
        name: String,
        downloads: DownloadsData = DownloadsData(),
        setup: suspend (AppContainer) -> Unit = {},
        /** Done on the settled screen before the picture (a scroll, say). */
        act: () -> Unit = {},
        /** Picture every window (a sheet or dialog [act] left open), not only the page's. */
        wholeScreen: Boolean = false,
        server: dev.raven.core.MediaServer = FakeServer(),
        platform: (dev.raven.android.AppPlatform) -> dev.raven.android.AppPlatform = { it },
        content: @Composable (AppActions) -> Unit,
    ) {
        val container = AppContainer(platform(dev.raven.android.AndroidPlatform(compose.activity, "test", "0")), "test", "0", serverOverride = server, downloadStoreOverride = MemoryDownloadStore(downloads))
        made += container
        dev.raven.mobile.ui.CustomizeAsk.place.value = null
        dev.raven.mobile.ui.CustomizeAsk.title.value = null
        // The container reads these files on this thread as it starts, so it runs on while they're set: blocking it
        // (runBlocking) on a file whose first read waits for it would never end.
        val ready = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).async {
            // Stored settings outlive a test in the same process: start each one clean.
            container.displaySettings.import("user-1", emptyMap())
            container.profiles.setTitleLock(dev.raven.core.family.TitleLockSettings())
            setup(container)
        }
        while (!ready.isCompleted) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(2) }
        kotlinx.coroutines.runBlocking { ready.await() }
        // Load artwork without background threads so it's on screen when the picture is taken.
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(compose.activity)
                .coroutineContext(Dispatchers.Unconfined)
                .fetcherCoroutineContext(Dispatchers.Unconfined)
                .decoderCoroutineContext(Dispatchers.Unconfined)
                // Robolectric has no ImageDecoder; BitmapFactory works.
                .imageDecoderEnabled(false)
                .build(),
        )
        // The app's resources provider sets this at start; Robolectric doesn't run it.
        @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(compose.activity)
        compose.setContent {
            RavenTheme {
                // Same root as the app: background and text colours come from this Surface.
                ProvideDisplayPrefs(container, "user-1") {
                    RavenTheme {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            val nav = rememberNavController()
                            val actions = androidx.compose.runtime.remember { AppActions(container, nav, play = { _, _ -> }) }
                            // Customize over any page, as the app has it.
                            dev.raven.mobile.ui.CustomizeStage(actions) { content(actions) }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        settle(1_500)
        // Artwork colours are worked out off the main thread; let them land, then settle animations.
        Thread.sleep(400)
        settle(1_500)
        compose.waitForIdle()
        act()
        compose.waitForIdle()
        if (wholeScreen) com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/$name.png")
        else compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        // Everything that can be tapped says what it is.
        val silent = dev.raven.testing.A11y.silent(compose)
        check(silent.isEmpty()) { "$name: a screen reader would say nothing for:\n" + silent.joinToString("\n") }
        // Every word on screen was read from the strings file.
        val unread = dev.raven.testing.A11y.unread(compose)
        check(unread.isEmpty()) { "$name: words shown before they were read:\n" + unread.joinToString("\n") }
        // Leaving any group stops its clock-sync loop, which would otherwise keep the next test busy.
        compose.runOnUiThread { container.syncPlay.handle(dev.raven.core.events.ServerEvent.SyncPlayGroupUpdate("", dev.raven.core.syncplay.SyncPlayUpdate.Left)) }
        shot = container
    }

    /** The container of the last [shoot], to check what it stored. */
    private var shot: AppContainer? = null

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun swipeLevel() = shoot("phone-swipe-level") {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
            GestureFeedbackView(dev.raven.mobile.ui.GestureFeedback.Level(brightness = false, level = 0.73f))
        }
    }

    /** The phone's player controls over a bright picture: the row's buttons and Media3's own, in the theme. */
    private fun playerChrome(name: String, theme: dev.raven.core.look.AppTheme) = shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(appTheme = theme)) }, act = {
        compose.runOnUiThread {
            fun find(v: android.view.View): androidx.media3.ui.PlayerView? = v as? androidx.media3.ui.PlayerView
                ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            find(compose.activity.window.decorView)!!.apply {
                // A bright picture behind them.
                setShutterBackgroundColor(0xFFD08040.toInt())
                controllerShowTimeoutMs = 0
                showController()
                showController()
            }
        }
        settle(1_000)
    }) {
        val player = androidx.compose.runtime.remember { androidx.media3.exoplayer.ExoPlayer.Builder(compose.activity).build() }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            dev.raven.mobile.platform.VideoSurface(player, onControlsVisible = {}, modifier = androidx.compose.ui.Modifier.fillMaxSize())
            dev.raven.mobile.ui.PlayerTopBar(
                "The Night Reel", "S1:E2 · Episode title 2", easy = false, onBack = {},
                onChapters = {}, onAudio = {}, onSubtitles = {}, onMore = {},
            )
        }
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun playerChromeWide() = playerChrome("phone-player-controls", dev.raven.core.look.AppTheme.DEFAULT)

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun playerChromePosterBoard() = playerChrome("phone-player-controls-poster-board", dev.raven.core.look.AppTheme.POSTER_BOARD)

    @Test fun playerChromeUpright() = playerChrome("phone-player-controls-upright", dev.raven.core.look.AppTheme.DEFAULT)

    /** Dragged to the very end on a narrow screen: the picture of the spot stays whole. */
    @Test fun seekPictureAtTheEnd() {
        shoot("phone-seek-picture-end") { actions ->
            val end = with(androidx.compose.ui.platform.LocalDensity.current) { 395.dp.toPx() to 700.dp.toPx() }
            Box(Modifier.fillMaxSize().background(Color(0xFFD08040))) {
                TrickplayPreview(actions.server, "m1", dev.raven.core.model.TrickplayInfo(320, 180, 10, 10, 700, 10_000, "s"), 6_900_000, end.first, end.second)
            }
        }
        val words = compose.onNodeWithText("1:55:00").fetchSemanticsNode().boundsInRoot
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        // The time sits under the picture's middle, and the picture is 200 dp wide.
        check(words.center.x + 100 * compose.density.density <= screen.right) { "the picture runs off the edge: $words in $screen" }
    }

    @Test fun mediaInfo() = shoot("phone-media-info") {
        val streams = listOf(
            dev.raven.core.model.MediaStream(0, dev.raven.core.model.StreamKind.VIDEO, codec = "hevc", profile = "Main 10", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10"),
            dev.raven.core.model.MediaStream(1, dev.raven.core.model.StreamKind.AUDIO, codec = "eac3", language = "jpn", title = "Japanese", channels = 6, channelLayout = "5.1"),
            dev.raven.core.model.MediaStream(2, dev.raven.core.model.StreamKind.SUBTITLE, codec = "ass", language = "eng", title = "Full", isDefault = true),
        )
        val source = dev.raven.core.model.MediaSource("s", "mkv", 24_000_000, streams, size = 6_100_000_000, defaultAudioIndex = 1, defaultSubtitleIndex = 2, defaultsKnown = true)
        dev.raven.mobile.ui.MediaInfoDialog(dev.raven.core.playback.MediaInfo.render(dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE), source)) {}
    }

    @Test fun downloadTracks() = shoot("phone-download-tracks", setup = { c ->
        c.downloads.updateSettings { it.copy(quality = dev.raven.core.downloads.DownloadQuality.MEDIUM) }
        val film = dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE)
        c.pickTrack(film, c.trackSetup(film), dev.raven.core.model.StreamKind.SUBTITLE, 3)
    }) { dev.raven.mobile.ui.DownloadDialog(it, listOf(dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE, runtimeMs = 6_960_000)), "Raven") {} }

    @Test fun serverSettings() = shoot("phone-server-settings") { dev.raven.mobile.ui.ServerSettingsDialog(it) {} }

    @Test fun connect() = shoot("phone-connect") { ConnectScreen(it) { _, _ -> } }

    @Test fun chat() = shoot("phone-chat") { actions ->
        val chat = androidx.compose.runtime.remember {
            dev.raven.core.companion.GroupChat(actions.server, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) { "user-1" }.also { it.follow("g1") }
        }
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(20.dp)) {
            androidx.compose.material3.Text("Chat · Movie night", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            dev.raven.mobile.ui.ChatContent(chat, positionMs = { 0L })
        }
    }

    /** The whole chat ([pane]) as glass over a bright scene (sideways) or under it (upright). */
    @Composable
    private fun PlayerSplit(pane: @Composable () -> Unit) {
        dev.raven.mobile.ui.PlayerLayout(
            true, dev.raven.core.playback.WritingSplit.AUTO, 16f / 9f, Modifier, { pane() }, over = true, onAside = { chatAside = it },
            picture = { Box(Modifier.fillMaxSize().testTag("picture")) { BrightScene() } },
        ) {
            // What's on the picture's right side (Skip, Up Next) stays clear of it.
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(16.dp).background(Color.Black).padding(8.dp)) { androidx.compose.material3.Text("Skip intro", color = Color.White) }
        }
    }

    private var chatAside = 0

    @Composable
    private fun BrightScene() = Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFFDF3D8), Color(0xFF7FB3D9), Color(0xFFF2B880)))))

    /** The chat's corner over a bright scene at ten seconds in, and what it was told. */
    private fun chatCorner(name: String, act: () -> Unit) = shoot(name, act = act, wholeScreen = true, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "sessions", "notereactions", "notereplies")
        c.refreshCompanionForTests()
        cornerWhole = false
        cornerOpen.value = true
    }) { actions ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { actions.container.timelineChat(scope, live = false).also { it.start("s1e2", 10_000, null) { true } } }
        Box(Modifier.fillMaxSize()) {
            BrightScene()
            if (cornerOpen.value) ChatTapAway { cornerOpen.value = false }
            PlayerChatOver(actions, null, null, chat, open = cornerOpen.value, passing = true, onShowAll = { cornerWhole = true }, onClose = { cornerOpen.value = false }, positionMs = { 10_000L })
        }
    }

    private var cornerWhole = false
    private val cornerOpen = androidx.compose.runtime.mutableStateOf(true)

    /** Answering: the last messages as cards at the top left with the row under them; Show all asks for the whole chat. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun chatCornerOpen() = chatCorner("phone-chat-corner") {
        compose.onNodeWithText("The opening shot!").assertIsDisplayed()
        compose.onNodeWithText("Show all").performClick()
        check(cornerWhole) { "Show all opens the whole chat" }
    }

    /** The replies under the row, the newest message kept above it; sending one, the corner goes by itself. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun chatCornerReplies() {
        chatCorner("phone-chat-corner-replies") {
            compose.onNode(androidx.compose.ui.test.hasContentDescription("Quick replies")).performClick()
            settle(800)
            compose.onNodeWithText("The opening shot!").assertDoesNotExist()
        }
        compose.onNodeWithText("Reactions").performClick()
        settle(800)
        compose.onNodeWithText("No way!").performClick()
        settle(1_500)
        compose.onNodeWithText("No way!").assertIsDisplayed()
        check(cornerOpen.value) { "it stays a moment, so what was sent is seen" }
        settle(4_500)
        check(!cornerOpen.value) { "then it goes by itself" }
    }

    /** A touch on the picture closes the corner; one on its cards does not. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun chatCornerTapAway() = chatCorner("phone-chat-corner-closed") {
        compose.onNodeWithText("The opening shot!").performTouchInput { click() }
        settle(400)
        check(cornerOpen.value) { "a touch on a message keeps it" }
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.8f, height * 0.7f)) }
        settle(800)
        check(!cornerOpen.value) { "a touch on the picture closes it" }
        compose.onNodeWithText("Show all").assertDoesNotExist()
    }

    /** The emojis on a tablet. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun chatCornerTablet() = chatCorner("tablet-chat-corner-emojis") {
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Emoji")).performClick()
        settle(800)
    }

    /** The chat on an older server without chat histories: the group's notes up to 16:40 (not the one at 25:00), reactions, the message box. */
    @Test fun groupChat() = shoot("phone-group-chat", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "notes"
    }) { actions ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { actions.container.timelineChat(scope, live = false) }
        androidx.compose.runtime.LaunchedEffect(Unit) { chat.start("s1e2", 1_000_000) { true } }
        PlayerSplit { dev.raven.mobile.ui.ChatPane(chat, "The Night Reel", positionMs = { 1_000_000 }, onTurn = { chat.turn(it, 1_000_000) }, onClose = {}) }
    }

    /**
     * A playback's chat with chat histories (and favourites), started from a group's card: the chat
     * sheet on a new chat (nothing earlier loaded), with the title's quick replies; with [chats], on Chats.
     */
    private fun chatsPanel(name: String, chats: Boolean = false, list: dev.raven.mobile.ui.ChatList? = null, theme: dev.raven.core.look.AppTheme? = null, act: () -> Unit = {}) = shoot(name, act = act, wholeScreen = true, setup = { c ->
        if (theme != null) c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(appTheme = theme))
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "sessions", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }) { actions ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { actions.container.timelineChat(scope, live = false) }
        val picks = androidx.compose.runtime.remember { actions.container.chatPicks(chat) }.collectAsState(chat.picks.value)
        androidx.compose.runtime.LaunchedEffect(Unit) {
            chat.start("s1e2", 1_000_000) { true }
            chat.focus(listOf("g1"))
        }
        val item by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = actions.server.getItem("s1e2") }
        PlayerSplit {
            dev.raven.mobile.ui.ChatPane(chat, "Will", art = dev.raven.showviews.chatArtUrl(actions.server, item), positionMs = { 1_000_000 }, picks = picks.value, reactions = true, replies = true, onClose = {}, showList = list, glass = true)
        }
    }

    /**
     * The group panel: what the play is for ("Group · Will", locked while it plays), "Watching on
     * your own", "We are in the same room" and Start a Live Group Session; no chat (that's the Chat button's).
     */
    @Test fun groupPanel() = shoot("phone-group-panel", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "sessions")
        c.refreshCompanionForTests()
    }) { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            dev.raven.mobile.ui.GroupSheet(withChip(actions, with = dev.raven.core.partners.WatchingWith.Group("g1")), onDismiss = {})
        }
    }

    /**
     * Held upright, the chat under the picture: "Chat · Will" with its options and close, Will's
     * messages as bubbles (reactions under the first), the title's quick lines and the message box.
     */
    @Test fun chatUpright() = chatsPanel("phone-chat-upright")

    /** Held sideways, the chat as glass over the picture's right side, which says how far in it reaches. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun chatSideways() = chatsPanel("phone-chat-sideways") {
        val picture = compose.onNodeWithTag("picture").fetchSemanticsNode().size
        val screen = compose.onRoot().fetchSemanticsNode().size
        check(picture == screen) { "the picture never changes size: $picture of $screen" }
        check(chatAside in 300 * 3..400 * 3) { "the picture knows what is covered: $chatAside" }
    }

    /** In Editorial and Poster board: the bubbles take the theme's corners and the reaction chips its pill (square in both). */
    @Test fun chatEditorial() = chatsPanel("phone-chat-editorial", theme = dev.raven.core.look.AppTheme.EDITORIAL)

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun chatPosterBoard() = chatsPanel("phone-chat-poster-board", theme = dev.raven.core.look.AppTheme.POSTER_BOARD)

    /** Tapping a message offers the quick reactions and Reply. */
    @Test fun chatMessageChoices() = chatsPanel("phone-chat-message-choices") {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("The opening shot!", substring = true)).performClick()
        settle(800)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Reply")).fetchSemanticsNodes().isNotEmpty()) { "Reply is offered" }
    }

    /** The one emoji button's full list in place of the messages: the title's own and the usual ones first, then the rest by kind. */
    @Test fun chatEmojis() = chatsPanel("phone-chat-emojis", list = dev.raven.mobile.ui.ChatList.EMOJIS)

    /** The replies in place of the messages, by heading; a tap sends one and brings the messages back. */
    @Test fun chatReplies() {
        chatsPanel("phone-chat-replies", list = dev.raven.mobile.ui.ChatList.REPLIES)
        compose.onNodeWithText("Reactions").performClick()
        settle(800)
        compose.onNodeWithText("No way!").assertIsDisplayed()
        compose.onNodeWithText("For this").performClick()
        settle(800)
        compose.onNodeWithText("Iris!").performClick()
        settle(600)
        compose.onNodeWithText("For this").assertDoesNotExist()
        compose.onNodeWithText("Iris!").assertExists()
    }


    /** An episode of The Night Reel, shared with two watch groups (Will; Frank, Tommy and Jane). */
    private fun withChip(
        actions: AppActions,
        with: dev.raven.core.partners.WatchingWith? = null,
        room: dev.raven.core.partners.SameRoom? = null,
        inSession: Boolean = false,
    ): dev.raven.core.partners.WithChip {
        val episode = dev.raven.core.model.MediaItem("s1e2", "Episode 2", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel")
        val fake = actions.server as dev.raven.testing.FakeServer
        val session = if (inSession) fake.sampleSession(joined = true, startedByMe = true) else null
        return dev.raven.core.partners.WithChip.of(episode, fake.partnerInfo, emptyMap(), session, "Me", with, room = room)!!
    }

    /** The player's group button (avatars and the group's name). */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun withChipShown() = shoot("phone-group-button") { actions ->
        Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
            dev.raven.mobile.ui.GroupButton(withChip(actions, with = dev.raven.core.partners.WatchingWith.Group("g2")), easy = false, onOpen = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(12.dp))
        }
    }

    /** "We are in the same room": who's here of the group it counts for. */
    @Test fun withRoom() = shoot("phone-with-room") { actions ->
        // The room page belongs to the group the playback counts for.
        val chip = withChip(actions, with = dev.raven.core.partners.WatchingWith.Group("g2"), room = dev.raven.core.partners.SameRoom("g2", listOf("user-5")))
        check(chip.label.en() == "In the room with Tommy") { chip.label.en() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            dev.raven.mobile.ui.GroupSheet(chip, initialPage = "ROOM", onDismiss = {})
        }
    }

    /** In a Live Group Session the user started: the panel's top line says so; leaving it, ending it for everyone. */
    @Test fun withSession() = shoot("phone-with-session") { actions ->
        val chip = withChip(actions, inSession = true)
        check(chip.label.en() == "In a Live Group Session with Will") { chip.label.en() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            dev.raven.mobile.ui.GroupSheet(chip, onDismiss = {})
        }
    }

    /** The group's notes popping up over the video as they're reached. */
    @Test fun groupChatPopups() = shoot("phone-group-chat-popups", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "notes"
    }) { actions ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val chat = androidx.compose.runtime.remember { actions.container.timelineChat(scope, live = false) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            chat.start("s1e2", 0) { true }
            kotlinx.coroutines.delay(100)
            for (s in 0..8L) chat.at(s * 1_000)
        }
        Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
            dev.raven.mobile.ui.PassingCards(chat, Modifier.align(androidx.compose.ui.Alignment.TopStart).padding(16.dp))
        }
    }

    /** A script shared by sam, who is writing in it now: the header names them and their cursor is marked. */
    @Test fun sharedScript() = shoot("phone-shared-script", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.refreshCompanionForTests()
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.sharedWriting.open("shared-1")
    }) { actions -> WritingScreen(actions, onBack = {}) }

    /** Update from file: a passage changed in both to choose, and one the file added. */
    @Test fun writingUpdate() = shoot("phone-writing-update", wholeScreen = true) {
        val base = "INT. DINER - NIGHT\n\nSam waits.\n\nSAM\nIt's late.\n\nJo laughs.\n\nEXT. PIER - DAWN\n\nGulls.\n"
        val here = base.replace("It's late.", "It's nearly dawn.")
        val file = base.replace("It's late.", "You're late.").replace("Gulls.", "Rain on the boards.\n\nGulls.")
        val merge = dev.raven.core.writing.FileUpdate.compare(here, file, listOf(base))
        dev.raven.mobile.ui.ScriptUpdateDialog(dev.raven.mobile.ui.ScriptUpdate(file, merge), onUpdate = { _, _, _ -> }) {}
    }

    /** An update that skips versions: each one's changes under its own name, in a box that scrolls. */
    @Test fun updateOfferSkippingVersions() = shoot("update-offer-versions", wholeScreen = true) { _ ->
        val all = (117..120).map { n ->
            dev.raven.core.update.AppRelease(
                "v0.1.$n", "Raven 0.1.$n", 1000 + n, false, "raven-mobile-0.1.$n.apk", "https://example.invalid/a.apk", null,
                listOf("Something better about watching in $n", "Something better about browsing in $n"),
            )
        }
        val release = dev.raven.core.update.Releases.newest(all, 1100, dev.raven.core.update.UpdateChannel.STABLE)!!
        dev.raven.mobile.ui.UpdateDialog(dev.raven.android.update.UpdateState.Available(release), onUpdate = {}, onLater = {}, onDismiss = {})
    }

    /** Writing's documents, with a script deleted not long ago to bring back. */
    @Test fun writingDocuments() = shoot("phone-writing-documents", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.deleted.value.forEach { c.writing.deleteForGood(it.id) }
        c.writing.create("Title: Night Shift\n\nINT. DINER - NIGHT")
        c.writing.delete(c.writing.create("Title: Harbour Lights\n\nEXT. PIER - DAWN"), backup = false)
    }, act = {
        compose.onNodeWithContentDescription("Scripts").performClick()
        settle(1_000)
    }) { actions -> WritingScreen(actions, onBack = {}) }

    /** Fade In Access and Raven's own script (the page itself is Fade In's: no web here), a tap apart, with the scripts beside both. */
    @Test fun writingAccess() = shoot("phone-writing-access", act = {
        compose.onNodeWithText("Fade In").performClick()
        settle(1_000)
        compose.onNodeWithContentDescription("More").assertDoesNotExist()
        compose.onNodeWithText("Raven").performClick()
        settle(500)
        compose.onNodeWithContentDescription("More").assertExists()
        compose.onNodeWithText("Fade In").performClick()
        settle(500)
        compose.onNodeWithContentDescription("Scripts").performClick()
        settle(500)
        compose.onNodeWithText("Open Writing in Fade In").assertExists()
        compose.onNodeWithText("Raven").performClick()
        settle(500)
        compose.onNodeWithText("Open Writing in Fade In").assertDoesNotExist()
        compose.onNodeWithText("Fade In").performClick()
        settle(1_000)
    }) { actions -> WritingScreen(actions, onBack = {}) }

    /** Copies of Fade In's scripts on the Scripts page, and the choice when both changed the same passage. */
    @Test fun writingFadeInCopies() = shoot("phone-writing-fadein-copies", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.deleted.value.forEach { c.writing.deleteForGood(it.id) }
        val was = "INT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n"
        fun pair(n: Int) = dev.raven.android.writing.FadeInPair("f=$n", "x", 1_766_900_000_000, "$n")
        suspend fun copy(n: Int, title: String) = c.writing.create("Title: $title\n\n$was").also { c.writing.receive(it, was, pair(n), "Before", backup = false) }
        copy(1, "Harbour Lights")
        val changed = copy(2, "Night Shift")
        c.writing.save(changed, c.writing.read(changed).replace("Sam waits.", "Sam sleeps."))
        val both = copy(3, "Low Water")
        c.writing.save(both, c.writing.read(both).replace("Sam waits.", "Sam sleeps."))
        c.writing.receive(both, was.replace("Sam waits.", "Sam runs."), pair(3), "Before", backup = false)
    }, act = {
        compose.onNodeWithText("Changes from Fade In").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        settle(800)
        compose.onNodeWithText("Changes from Fade In").assertDoesNotExist()
        compose.onNodeWithContentDescription("Scripts").performClick()
        settle(1_500)
        compose.onAllNodesWithText("Changed in Raven since", substring = true).assertCountEquals(1)
    }) { actions -> WritingScreen(actions, onBack = {}) }

    /** Fade In's version arriving for the script on screen goes in by itself when only it changed; asking with nothing open says so. */
    @Test fun writingFadeInArrives() = shoot("phone-writing-fadein-bring", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        val was = "INT. DINER - NIGHT\n\nSam waits.\n"
        val id = c.writing.create("Title: Low Water\n\n$was")
        val pair = dev.raven.android.writing.FadeInPair("f=1", "Low Water", 1, "1")
        c.writing.receive(id, was, pair, "Before", backup = false)
        c.writing.openEditing(id)
        check(c.writing.receive(id, was.replace("waits", "sleeps"), pair, "Before", backup = false) == dev.raven.android.writing.WritingStore.Received.WAITING)
    }, act = {
        compose.onNode(androidx.compose.ui.test.hasSetTextAction() and hasText("Sam sleeps.", substring = true)).assertExists()
        compose.onNodeWithText("Fade In").performClick()
        settle(800)
        compose.onNodeWithContentDescription("Bring into Raven").performClick()
        settle(800)
        compose.onNodeWithText("Open a script in Fade In first.").assertExists()
    }) { actions -> WritingScreen(actions, onBack = {}) }

    private val fadeIn = dev.raven.testing.FakeFadeIn()

    /** Sending to Fade In when both changed the same passage: the writer chooses, then it goes by itself. */
    @Test fun writingFadeInSends() = shoot("phone-writing-fadein-send", setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        val was = "INT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n"
        val id = c.writing.create("Title: Low Water\n\n$was")
        c.writing.receive(id, was, dev.raven.android.writing.FadeInPair("f=1", "Low Water", 1, "1"), "Before", backup = false)
        c.writing.save(id, c.writing.read(id).replace("Sam waits.", "Sam sleeps."))
        fadeIn.write("f=1", was.replace("Sam waits.", "Sam runs."))
    }, act = {
        compose.onNodeWithText("Send to Fade In").assertExists()
        compose.onNodeWithText("Send to Fade In").performClick()
        settleUntil("the choice is shown") { shows("Changes from Fade In") }
        check(fadeIn.uploads == 0) { "nothing is sent before the writer has chosen" }
        compose.onNodeWithText("Keep Raven's").performClick()
        settle(300)
        compose.onNodeWithText("Update").performClick()
        settleUntil("it is sent once chosen") { fadeIn.uploads == 1 && shows("Sent to Fade In", part = true) }
        check(!shows("Send to Fade In")) { "nothing more to send" }
    }, platform = { object : dev.raven.android.AppPlatform by it { override fun fadeInPages() = fadeIn } }) { actions -> WritingScreen(actions, onBack = {}) }

    /** A script Fade In doesn't have: asked about before it goes there as a new one. */
    @Test fun writingFadeInSendsNew() = shoot("phone-writing-fadein-new", wholeScreen = true, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.create("Title: Low Water\n\nINT. DINER - NIGHT\n\nSam waits.\n")
    }, act = {
        compose.onNodeWithContentDescription("More").performClick()
        settle(500)
        compose.onNodeWithText("Send to Fade In").performClick()
        settleUntil("it asks") { shows("Send as a new script?") }
        check(fadeIn.uploads == 0) { "nothing is sent unasked" }
    }, platform = { object : dev.raven.android.AppPlatform by it { override fun fadeInPages() = fadeIn } }) { actions -> WritingScreen(actions, onBack = {}) }

    private fun shows(text: String, part: Boolean = false) = compose.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty()

    /** The script's three parts, each opening at the page last used in it, and Back, the script. */
    @Test fun writingParts() = shoot("phone-writing-plan", setup = ::oneScript, act = {
        for (gone in listOf("Scenes", "Drafts", "Reports")) check(!shows(gone)) { "$gone waits in its part" }
        compose.onNodeWithText("Review").performClick()
        settle(600)
        compose.onNodeWithText("Reports").performClick()
        settle(600)
        compose.onNodeWithText("Plan").performClick()
        settle(600)
        for (page in listOf("Scenes", "Lists", "Map")) check(shows(page)) { "Plan has $page" }
        compose.onNodeWithText("Review").performClick()
        settle(600)
        compose.onNode(androidx.compose.ui.test.isSelected() and hasText("Reports")).assertExists()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        settle(600)
        compose.onNode(androidx.compose.ui.test.hasSetTextAction() and hasText("Sam waits.", substring = true)).assertExists()
        compose.onNodeWithText("Plan").performClick()
        settle(600)
    }) { actions -> WritingScreen(actions, onBack = {}) }

    /** More: only what's done with the open script; the list of scripts has its own name and no More. */
    @Test fun writingMenu() = shoot("phone-writing-menu", wholeScreen = true, setup = ::oneScript, act = {
        compose.onNodeWithContentDescription("Scripts").performClick()
        settle(600)
        compose.onNodeWithText("Scripts").assertExists()
        compose.onNodeWithText("New script").assertExists()
        compose.onNodeWithContentDescription("More").assertDoesNotExist()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        settle(600)
        compose.onNodeWithContentDescription("More").performClick()
        settle(600)
        compose.onNodeWithText("Export…").performClick()
        settle(600)
        for (kind in listOf("PDF", "Final Draft (.fdx)", "Fade In (.fadein)", "Fountain (.fountain)")) check(shows(kind)) { "Export has $kind" }
        androidx.test.espresso.Espresso.pressBack()
        settle(600)
        compose.onNodeWithContentDescription("More").performClick()
        settle(600)
        for (what in listOf("Find and replace", "Focus view", "Send to Fade In", "Export…", "Update from file")) check(shows(what)) { "More has $what" }
        check(!shows("New script")) { "a new script is on the Scripts page" }
    }) { actions -> WritingScreen(actions, onBack = {}) }

    private suspend fun oneScript(c: AppContainer) {
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.create("Title: Low Water\n\nINT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n")
    }

    @Test fun writingScript() = shoot("phone-writing-script") { actions -> WritingScreen(actions, onBack = {}) }

    /** Signing the TV in to Fade In from the phone, with a code no TV is showing. */
    @Test fun writingAccessTvSignIn() = shoot("phone-writing-access-tv", wholeScreen = true, act = {
        // What a password manager goes by.
        fun fills(label: String) = compose.onNodeWithText(label).fetchSemanticsNode().config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentType) { null }
        check(fills("Fade In password") == androidx.compose.ui.autofill.ContentType.Password) { "the password can be filled in" }
        check(fills("Fade In email") != null) { "so can the email" }
        // Typed a sign at a time, no dash; full, it goes on to the email.
        val code = compose.onNodeWithContentDescription("Code shown on the TV")
        code.performClick()
        for (c in "7kq2mx4tw") code.performTextInput(c.toString())
        code.assert(hasText("7KQ2MX4TW"))
        code.performTextInput("d")
        settle(300)
        compose.onNodeWithText("Fade In email").assertIsFocused()
        // Pasted with its dash, it's the same.
        code.performTextReplacement("7kq2m-x4twd")
        code.assert(hasText("7KQ2MX4TWD"))
        compose.onNodeWithText("Fade In email").performTextInput("joe@example.com")
        compose.onNodeWithText("Fade In password").performTextInput("secret")
        compose.onNodeWithText("Send").performClick()
        settle(800)
        compose.onNodeWithText("No TV signed in", substring = true).assertExists()
    }) {
        dev.raven.mobile.ui.FadeInTvSignInDialog({ _, _ -> dev.raven.android.writing.FadeInSignIn.Sent.WRONG_CODE }) {}
    }

    /** A script downloaded in Fade In Access: where it goes. */
    @Test fun writingAccessFile() = shoot("phone-writing-access-file", wholeScreen = true) {
        dev.raven.mobile.ui.FromAccessDialog("Night Shift", onUpdate = {}, onNew = {}, onSave = {}) {}
    }

    private fun storyContext() = dev.raven.android.writing.StoryContext(
        text = dev.raven.testing.SampleStory.text, scenes = dev.raven.testing.SampleStory.scenes, story = dev.raven.testing.SampleStory.story,
        selfId = "user-1", selfName = "joe", people = emptyList(), changeStory = {}, applyText = {}, openInScript = {}, history = null,
    )

    @Test fun storyScenes() = shoot("phone-story-scenes") { dev.raven.mobile.ui.ScenesPanel(storyContext()) }
    /** A scene's progress and who writes it, each a line. */
    @Test fun storyScene() = shoot("phone-story-scene", wholeScreen = true, act = {
        compose.onAllNodesWithText("INT. DINER - NIGHT", substring = true).onFirst().performClick(); settle(800)
        compose.onAllNodesWithText("Progress").onLast().performScrollTo().performClick(); settle(800)
    }) { dev.raven.mobile.ui.ScenesPanel(storyContext()) }
    @Test fun storyLists() = shoot("phone-story-lists") { dev.raven.mobile.ui.ListsPanel(storyContext()) }
    private fun toolsContext() = storyContext().let {
        dev.raven.android.writing.StoryContext(
            text = dev.raven.testing.SampleStory.revisedText, scenes = dev.raven.core.writing.story.Outline.scenes(dev.raven.testing.SampleStory.revisedText),
            story = dev.raven.testing.SampleStory.toolsStory, selfId = it.selfId, selfName = it.selfName, people = it.people,
            changeStory = {}, applyText = {}, openInScript = {}, history = null,
        )
    }

    /** Scenes as index cards (two changed in the Blue revision) with an idea card after them. */
    @Test fun storyCards() = shoot("phone-story-cards") { dev.raven.mobile.ui.SceneCards(toolsContext(), onDetails = {}, modifier = Modifier.fillMaxSize()) }

    /** The Blue revision being marked, and the drafts: First draft and the one the revision counts from. */
    @Test fun storyDrafts() = shoot("phone-story-drafts") { dev.raven.mobile.ui.DraftsPanel(toolsContext(), "2026-12-21", onExport = { _, _ -> }, modifier = Modifier.fillMaxSize()) }

    /** The daily goal (part met, a three-day streak) and the script's report. */
    @Test fun storyReports() = shoot("phone-story-reports") {
        val days = listOf(
            dev.raven.core.writing.WritingDay("2026-12-18", words = 700), dev.raven.core.writing.WritingDay("2026-12-19", words = 520),
            dev.raven.core.writing.WritingDay("2026-12-20", words = 610), dev.raven.core.writing.WritingDay("2026-12-21", words = 240),
        )
        dev.raven.mobile.ui.ReportsPanel(toolsContext(), dev.raven.mobile.ui.GoalView(500, dev.raven.core.writing.GoalUnit.WORDS, days, "2026-12-21") { _, _ -> }, Modifier.fillMaxSize())
    }

    /** Find and replace over the script, on the second of the matches. */
    @Test fun storyFind() = shoot("phone-story-find") {
        val text = dev.raven.testing.SampleStory.revisedText
        val state = androidx.compose.runtime.remember { dev.raven.mobile.ui.FindState().apply { query = "the"; replacement = "a" } }
        val second = dev.raven.core.writing.FindReplace.find(text, state.q)[1]
        dev.raven.mobile.ui.FindBar(state, text, androidx.compose.ui.text.TextRange(second.first, second.last + 1), replacing = true, onSelect = {}, onReplace = { _, _ -> }, onClose = {})
    }

    /** A table read: someone leading one to join, and this user's own line waiting for them. */
    @Test fun storyTableRead() = shoot("phone-story-table-read") {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val reader = androidx.compose.runtime.remember { dev.raven.android.writing.TableReader(ScreenshotSpeech, scope, ScreenshotReadingLink) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val text = dev.raven.testing.SampleStory.revisedText
            reader.setScript(text)
            val lines = dev.raven.core.writing.TableRead.lines(text)
            val mine = lines.indexOfFirst { it.speaker != null }
            reader.takePart(lines[mine].speaker!!, true)
            reader.goTo(mine)
        }
        dev.raven.mobile.ui.TableReadPanel(reader, together = true, modifier = Modifier.fillMaxSize())
    }

    private object ScreenshotSpeech : dev.raven.android.writing.Speech {
        override suspend fun voices() = listOf(dev.raven.android.writing.Voice("n", "Narrator voice", "en-US"), dev.raven.android.writing.Voice("a", "Voice A", "en-US"))
        override suspend fun say(text: String, voice: String?, rate: Float) = true
        override fun stop() = Unit
    }

    private object ScreenshotReadingLink : dev.raven.android.writing.ReadingLink {
        override val selfId = "me"
        override val readers = kotlinx.coroutines.flow.MutableStateFlow(listOf(dev.raven.android.writing.Reader("u2", "Sam", dev.raven.core.writing.ReadingPresence(leads = true, line = 3))))
        override fun share(reading: dev.raven.core.writing.ReadingPresence?) = Unit
    }

    /** The sample script with two bookmarks and two reference clips. */
    private fun marksContext() = toolsContext().let { c ->
        val ids = c.scenes.mapNotNull { it.id }
        val story = c.story
            .apply(dev.raven.core.writing.story.Marks.bookmark("bm1", "Jo's confession", ids[1], ""), "user-1", "joe", 1)
            .apply(dev.raven.core.writing.story.Marks.bookmark("bm2", "Rewrite this ending", ids.last(), ""), "user-1", "joe", 2)
            .apply(dev.raven.core.writing.story.Marks.reference("r1", "item-1", "Night Diner", 3_723_000, "The neon under the sign, for the opening", ids[0], "Sam"), "u2", "Sam", 3)
            .apply(dev.raven.core.writing.story.Marks.reference("r2", "item-2", "Harbour Lights", 905_000, "How long the silence holds", null, "joe"), "user-1", "joe", 4)
        dev.raven.android.writing.StoryContext(c.text, c.scenes, story, c.selfId, c.selfName, c.people, changeStory = {}, applyText = {}, openInScript = {}, history = null, playReference = {})
    }

    /** Jump to (Ctrl+G) with nothing typed: the script's bookmarks. */
    @Test fun storyJump() = shoot("phone-story-jump") { dev.raven.mobile.ui.JumpDialog(marksContext(), onGo = {}, onDismiss = {}) }

    /** The script's reference clips, in the Lists tab. */
    @Test fun storyReferences() = shoot("phone-story-references") { dev.raven.mobile.ui.ReferencesList(marksContext(), Modifier.fillMaxSize()) }

    /** Focus view: the script alone, the line being written in the middle, the goal along the bottom. */
    @Test fun storyFocusView() = shoot("phone-story-focus-view") {
        val text = dev.raven.core.writing.story.Outline.stripMarkers(dev.raven.testing.SampleStory.revisedText)
        val value = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length / 2))
        dev.raven.mobile.ui.FocusEditor(
            value, {}, androidx.compose.ui.text.input.VisualTransformation.None,
            androidx.compose.ui.text.TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = Color.White), Color.White, Modifier,
            goal = 500, progress = 0.6f, onLeave = {}, modifier = Modifier.fillMaxSize(),
        )
    }

    /** A note being kept on the line a table read is on. */
    @Test fun storyTableNote() = shoot("phone-story-table-note") {
        val c = marksContext()
        val line = dev.raven.core.writing.TableRead.lines(c.text).first { it.speaker != null }
        dev.raven.mobile.ui.TableNoteDialog(c, line, onDismiss = {})
    }

    @Test fun storyMap() = shoot("phone-story-map") { androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) { dev.raven.mobile.ui.MapPanel(storyContext(), Modifier.weight(1f)) } }

    @Test fun libraryHealth() = shoot("phone-library-health", setup = { c -> c.checkLibraryHealth(null) }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    @Test fun guide() = shoot("phone-guide") { dev.raven.mobile.ui.GuideScreen(admin = true, onOpen = {}) }

    /** Settings → Tools → Checkup on a phone: the TV's audio sync check and Undo for the last checks. */
    @Test fun checkup() = shoot("phone-checkup", setup = { c ->
        c.playbackSettings.beforeCheck("avsync", 1_700_000_000_000)
        // The check's change (as the audio sync check saves it): Undo puts it back.
        c.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.SOUND_SYNC) { it.copy(audioDelayMs = 60) }
    }, act = {
        compose.onNodeWithText("Checkup").assertExists()
        compose.onNodeWithText("Undo").assertExists()
    }) { dev.raven.mobile.ui.CheckupScreen(it) }

    /** Settings → Tools → What this device plays: reported, checked and chosen, per format, with a disagreement and its fix. */
    @Test fun devicePlays() = shoot("phone-device-plays", setup = { c ->
        val clip = dev.raven.core.playback.PlaybackTest.CLIPS.first { it.label == "HEVC 1080p" }.key
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, clips = mapOf(
            clip to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.FAILED),
        ))) }
    }, act = {
        compose.onNodeWithText("What this device plays").assertExists()
        compose.onNodeWithText("This device reports it, but it did not play well in the checks").assertExists()
        compose.onNodeWithText("Server converts HEVC (H.265)").assertExists()
    }) {
        // A phone with a hardware HEVC decoder, which the playback test found wanting.
        val hevc = dev.raven.core.playback.VideoCodecCaps("hevc", "video/hevc", "c2.qti.hevc.decoder", hardware = true, maxWidth = 3840, maxHeight = 2160, tenBit = true)
        dev.raven.mobile.ui.DevicePlaysScreen(it, caps = it.container.capabilities.let { c -> c.copy(video = c.video + ("hevc" to hevc)) })
    }

    /** What this device plays with the TV's playback test's subtitle results: VobSub wasn't drawn, so Server burns it in is offered. */
    @Test fun devicePlaysSubtitles() = shoot("phone-device-plays-subtitles", setup = { c ->
        val clips = dev.raven.core.playback.PlaybackTest.CLIPS
        c.playbackSettings.update { it.copy(deviceCheck = dev.raven.core.playback.DeviceCheck(1_700_000_000_000, c.capabilities.model, clips = mapOf(
            clips.first { k -> k.subtitle == dev.raven.core.playback.SubtitleKind.PGS }.key to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.PASSED, detail = dev.raven.core.words.Words.plain("Drawn on time by Media3's picture drawing")),
            clips.first { k -> k.subtitle == dev.raven.core.playback.SubtitleKind.VOBSUB }.key to dev.raven.core.playback.CheckedClip(dev.raven.core.playback.Outcome.FAILED, detail = dev.raven.core.words.Words.plain("Never drawn")),
        ))) }
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("⚠ VobSub (DVD pictures) subtitles"))
        compose.onNodeWithText("Not drawn in the playback test").assertExists()
        compose.onNodeWithText("Server burns it in").assertExists()
    }) { dev.raven.mobile.ui.DevicePlaysScreen(it) }

    /** Settings → Subtitles, smart styling: the look, typeface, sound descriptions and speaker names. */
    @Test fun subtitleSettingsSmart() = shoot("phone-subtitle-settings-smart", act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Speaker names"))
        compose.onNodeWithText("Sound descriptions").assertExists()
    }) { SettingsPageScreen(it, SettingsPage.SUBTITLES) }

    /** The typefaces, each named in itself. */
    @Test fun subtitleTypefaces() = shoot("phone-subtitle-typefaces", wholeScreen = true, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Speaker names"))
        compose.onAllNodesWithText("Typeface").onFirst().performClick(); settle(800)
    }) { SettingsPageScreen(it, SettingsPage.SUBTITLES) }

    /** Settings → Subtitles: the sample at the top, then the look. */
    @Test fun subtitleSettings() = shoot("phone-subtitle-settings") { SettingsPageScreen(it, SettingsPage.SUBTITLES) }

    /** Picture & Sound → Advanced: "Server burns it in" for each kind but styled files. */
    @Test fun subtitleSettingsBurnIn() = shoot("phone-subtitle-settings-burn-in", setup = { c ->
        c.playbackSettings.update { it.copy(burnInSubtitles = setOf("vobsub")) }
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("VobSub (DVD pictures)"))
        compose.onNodeWithText("VobSub (DVD pictures)").assertExists()
    }) { SettingsPageScreen(it, SettingsPage.ADVANCED) }

    @Test fun comeBackWaiting() = shoot("phone-come-back-waiting") {
        dev.raven.mobile.ui.ComeBackPage(dev.raven.core.account.ComeBack.WAITING, "Home", "mom", onSignIn = {})
    }

    /** An administrator's phone: a TV that lost its sign-in, approved with "without asking" on. */
    @Test fun returnPrompt() {
        val server = FakeServer().apply { companionFeatures += dev.raven.core.account.TrustedDevice.FEATURE }
        shoot("phone-return-prompt", server = server, wholeScreen = true, setup = { it.refreshAccount(); it.refreshCompanionForTests(); it.refreshReturns() }, act = {
            compose.onNodeWithText("Sign back in without asking").performClick()
            settle(500)
        }) { dev.raven.mobile.ui.ReturnPrompt(it, hidden = false) }
        compose.onNodeWithText("Approve").performClick()
        settle(1_000)
        check(server.trusted.first().let { it.approved && it.auto })
        compose.onNodeWithText("Approve").assertDoesNotExist()
    }

    @Test fun trustedDevice() = shoot("phone-trusted-device", server = FakeServer().apply { companionFeatures += dev.raven.core.account.TrustedDevice.FEATURE }, wholeScreen = true, act = {
        compose.onNodeWithText("Bedroom TV (sam)").performClick()
        settle(1_000)
    }) { dev.raven.mobile.ui.HouseholdDevicesScreen(it) }

    @Test fun householdDevices() = shoot("phone-household-devices", server = FakeServer().apply { companionFeatures += dev.raven.core.account.TrustedDevice.FEATURE }) { dev.raven.mobile.ui.HouseholdDevicesScreen(it) }

    /** Library images overview: total space, per kind of picture and of title. */
    @Test fun imagesOverview() = shoot("phone-images-overview", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.ImagesOverviewScreen(it) }

    /** The image providers: TMDb set to shrink logos, one provider not answering, and the logos saved that way. */
    @Test fun imagesOverviewSources() = shoot("phone-images-overview-sources", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.admin.ImageGuide.FEATURE, dev.raven.core.admin.ImageProvidersCheck.FEATURE)
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.ImagesOverviewScreen(it) }

    /** What to look at, narrowed from its line. */
    @Test fun imagesOverviewProblem() = shoot("phone-images-overview-problem", wholeScreen = true, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Kind of picture"))
        compose.onAllNodesWithText("Problem").onFirst().performClick(); settle(800)
    }) { dev.raven.mobile.ui.ImagesOverviewScreen(it) }

    @Test fun playbackOverviewShowing() = shoot("phone-playback-overview-showing", wholeScreen = true, setup = { c -> c.playbackOverview(null, "All libraries") }, act = {
        compose.onAllNodesWithText("Showing").onFirst().performClick(); settle(800)
    }) { dev.raven.mobile.ui.PlaybackOverviewScreen(it) }

    /** Will's group meets every evening: its next Live Group Session is in two days. */
    private fun comingUpGroup(c: AppContainer) {
        val fake = c.server as dev.raven.testing.FakeServer
        fake.partnerInfo = fake.partnerInfo.copy(groups = listOf(
            dev.raven.core.partners.WatchGroup(
                "g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("user-2", "Will")), 0,
                schedule = dev.raven.core.partners.GroupSchedule(party = dev.raven.core.partners.PartyTime((0..6).toList(), 20)),
                party = System.currentTimeMillis().let { now -> (now - now % 86_400_000L + 2 * 86_400_000L + 20 * 3_600_000L).let { dev.raven.core.partners.WatchParty("g1", it, it, partLabel = "S2:E4") } },
            ),
        ))
    }

    /** Coming up: today's episode, the group's sessions, two episodes of one day in one line; then every show. */
    @Test fun comingUp() {
        shoot("phone-coming-up", setup = { c -> comingUpGroup(c); c.refreshPartners() }) { dev.raven.mobile.ui.ComingUpScreen(it) }
        compose.onNodeWithText("9:00\u202fPM · New season").assertExists()
        compose.onAllNodesWithText("Harbour Lights").assertCountEquals(0)
        compose.onNodeWithText("All shows").performClick()
        compose.onNodeWithText("Harbour Lights").assertExists()
    }

    /** Scrolls the page to the part saying [text]. */
    private fun showTracks(text: String) {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText(text, substring = true))
        settle(300)
    }

    /** Scheduled tasks: the Companion's first, each with its schedule. */
    @Test fun scheduledTasks() = shoot("phone-tasks", act = {
        compose.onNodeWithText("Every day at 2:40\u202FAM").assertExists()
    }) { dev.raven.mobile.ui.ScheduledTasksScreen(it) }

    /** Any task: run now, and a time added, then deleted. */
    @Test fun scheduledTask() {
        lateinit var fake: dev.raven.testing.FakeServer
        fun times() = fake.serverTasks.first { it.id == "t3" }.triggers
        shoot("phone-task", wholeScreen = true, setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            compose.onNodeWithText("Run now").performClick()
            settle(500)
            check(fake.tasksStarted == listOf("t3")) { "started: ${fake.tasksStarted}" }
            compose.onNodeWithText("Add a time…").performClick()
            fun choose(line: String, answer: String) {
                compose.onAllNodesWithText(line).onLast().performClick(); settle(800)
                compose.onAllNodesWithText(answer).onLast().performScrollTo().performClick(); settle(800)
            }
            choose("How often", "Every week")
            choose("Day", "Mondays")
        }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t3") }
        compose.onNodeWithText("Save").performClick()
        settle(500)
        check(times() == listOf(dev.raven.core.admin.TaskTrigger(dev.raven.core.admin.TriggerKind.WEEKLY, 180, 1))) { "added: ${times()}" }
        compose.onNodeWithText("Mondays at 3:00\u202FAM").performClick()
        compose.onNodeWithText("Delete").performClick()
        settle(500)
        check(times().isEmpty()) { "deleted: ${times()}" }
    }

    /** The check's page: a language and a library chosen, then run; one file's tracks say why each stays or goes. */
    @Test fun unwantedTracks() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-unwanted-tracks", wholeScreen = true, setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            showTracks("Audio languages")
            compose.onNodeWithText("Audio languages").performClick()
            compose.onNodeWithText("English").assertIsOn().assertIsNotEnabled()
            compose.onNodeWithText("Original language").assertIsOn().assertIsNotEnabled()
            compose.onNodeWithText("Japanese").performClick()
            compose.onNodeWithText("Close").performClick()
            settle(500)
            check(fake.unwantedRules.audio == listOf("jpn")) { "saved: ${fake.unwantedRules}" }
            showTracks("Newest 100 titles")
            compose.onNodeWithText("Newest 100 titles").performClick()
            settle(500)
            check(fake.unwantedTasks.newest == 100 && !fake.unwantedTasks.allowed) { "saved: ${fake.unwantedTasks}" }
            showTracks("Run now")
            compose.onNodeWithText("Run now").performClick()
            settle(3_000)
            check(fake.tasksStarted == listOf("t4")) { "started: ${fake.tasksStarted}" }
            showTracks("Remove 2 tracks")
            compose.onAllNodesWithText("Remove 2 tracks", substring = true).onFirst().performClick()
            compose.onNodeWithContentDescription("Copy").performClick()
            settle(500)
            compose.onNodeWithContentDescription("Copied").assertExists()
        }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t4") }
        compose.onNodeWithText("Close").performClick()
    }

    /** The removal's page: it says it changes files, can't run until allowed, and allowing asks first. */
    @Test fun unwantedTracksRemoval() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-unwanted-removal", setup = { c -> fake = c.server as dev.raven.testing.FakeServer }, act = {
            compose.onNodeWithText("Modifies your media files").assertExists()
            check(compose.onAllNodesWithText("Run now").fetchSemanticsNodes().isEmpty()) { "can't run while off" }
        }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t5") }
        compose.onNodeWithText("Allow Raven to modify media files").performClick()
        compose.onNodeWithText("Cancel").performClick()
        settle(300)
        check(!fake.unwantedTasks.allowed) { "Cancel leaves it off" }
        compose.onNodeWithText("Allow Raven to modify media files").performClick()
        compose.onNodeWithText("Allow").performClick()
        settle(500)
        check(fake.unwantedTasks.allowed) { "allowed" }
    }

    /** Offered only once files may be changed, and asked about first. */
    @Test fun unwantedTracksNewTitles() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-unwanted-new-titles", wholeScreen = true, setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.unwantedTasks = fake.unwantedTasks.copy(allowed = true, libraries = listOf("lib"))
        }, act = {
            compose.onNodeWithText("Remove unwanted tracks from new titles").performClick()
            compose.onNodeWithText("Cancel").performClick()
            check(!fake.unwantedTasks.newTitles) { "Cancel leaves it off" }
            compose.onNodeWithText("Remove unwanted tracks from new titles").performClick()
            compose.onNodeWithText("Turn on").performClick()
            settle(500)
            check(fake.unwantedTasks.newTitles) { "on" }
        }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t5") }
    }

    @Test fun unwantedTracksAsk() = shoot("phone-unwanted-ask", wholeScreen = true, act = {
        compose.onNodeWithText("Allow Raven to modify media files").performClick()
    }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t5") }

    /** Allowed: running it now asks first; then what changed and what was left, and one put back. */
    @Test fun unwantedTracksRemoved() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-unwanted-removed", wholeScreen = true, setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.unwantedTasks = fake.unwantedTasks.copy(allowed = true, libraries = listOf("lib"))
            fake.checkUnwanted()
        }, act = {
            compose.onNodeWithText("Run now").performClick()
            compose.onNodeWithText("Undo is available for 2 days.").assertExists()
            compose.onNodeWithText("Cancel").performClick()
            check(fake.tasksStarted.isEmpty()) { "Cancel removes nothing" }
            compose.onNodeWithText("Run now").performClick()
            compose.onNodeWithText("Remove").performClick()
            settle(3_000)
            check(fake.tasksStarted == listOf("t5")) { "started: ${fake.tasksStarted}" }
            showTracks("Files changed: 1")
            compose.onNodeWithText("Files changed: 1").performClick()
            compose.onNodeWithText("Self-test passed").assertExists()
            compose.onNodeWithText("It is being played.").assertExists()
        }) { dev.raven.mobile.ui.ScheduledTaskScreen(it, "t5") }
        compose.onNodeWithText("Delete removed tracks (", substring = true).performClick()
        compose.onNodeWithText("Cancel").performClick()
        check(fake.unwantedRemovals.keptBytes > 0) { "Cancel deletes nothing" }
        showTracks("Files changed: 1")
        compose.onNodeWithText("Files changed: 1").performClick()
        compose.onNodeWithText("Undo").performClick()
        settle(500)
        check(fake.unwantedRemovals.changed.single().state == "undone") { "put back" }
    }

    @Test fun unwantedTracksSeason() = shoot("phone-unwanted-season", wholeScreen = true, act = { compose.onAllNodesWithText("Remove 2 tracks", substring = true).onFirst().performClick() }) { a ->
        dev.raven.mobile.ui.UnwantedTracksPreview(a, dev.raven.core.model.MediaItem("season-1", "Season 2", dev.raven.core.model.ItemKind.SEASON)) {}
    }

    @Test fun unwantedTracksPreview() = shoot("phone-unwanted-preview", wholeScreen = true) { a ->
        dev.raven.mobile.ui.UnwantedTracksPreview(a, dev.raven.core.model.MediaItem("m2", "Silver Screen", dev.raven.core.model.ItemKind.MOVIE)) {}
    }

    /** Continue Watching and Next Up: a playlist on its broadcast schedule says what is due, and when the next is. */
    @Test fun scheduledPlaylistsOnHome() {
        shoot("phone-scheduled-playlists-home") { a ->
            val soon = dev.raven.core.model.MediaItem("e4", "Episode 4", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4,
                playlistId = "reel-all~broadcast", playlistCard = true, playlistName = "Every reel",
                onSchedule = dev.raven.core.model.ScheduleNote(dev.raven.core.words.words("broadcast_next", dev.raven.core.words.DayDate(System.currentTimeMillis() / 86_400_000L + 3, short = true)), waiting = true))
            val due = soon.copy(id = "e2", indexNumber = 2, onSchedule = dev.raven.core.model.ScheduleNote(dev.raven.core.words.words("broadcast_due_tonight")))
            androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(28.dp)) {
                dev.raven.mobile.ui.CinematicRow(dev.raven.core.rows.MediaRow(dev.raven.core.rows.ContinueAndNext.KEY, dev.raven.core.rows.ContinueAndNext.TITLE, listOf(due, due.copy(playlistId = null, playlistCard = false, playlistName = null, onSchedule = null), soon), dev.raven.core.rows.RowDisplay()), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), a)
            }
        }
        compose.onNodeWithText("Every reel · Due tonight").assertExists()
    }

    /** Home's calendar button: something is on today, and the week drops down from it with the whole calendar last. */
    @Test fun comingUpButton() {
        shoot("phone-coming-up-button", setup = { c -> comingUpGroup(c); c.refreshPartners() }) { a ->
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(top = 24.dp), contentAlignment = androidx.compose.ui.Alignment.TopEnd) { dev.raven.mobile.ui.ComingUpButton(a) }
        }
        compose.onNodeWithContentDescription("Coming up").performClick()
        settle(1_000)
        compose.onNodeWithText("Today").assertExists()
        compose.onNodeWithText("9:00\u202fPM · New season").assertExists()
        compose.onNodeWithText("Full calendar").assertExists()
        compose.onAllNodesWithText("Harbour Lights").assertCountEquals(0)
        compose.onNode(androidx.compose.ui.test.isPopup()).captureRoboImage("build/outputs/roborazzi/phone-coming-up-dropdown.png")
    }

    /** Free up space: what could go, biggest first. */
    @Test fun freeSpace() = shoot("phone-free-space", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.SpaceOverview.FEATURE
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.FreeSpaceScreen(it) }

    /** Server stats: a tap on a bar reads its time; another period asks again. */
    @Test fun serverStats() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-server-stats", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.companionFeatures += dev.raven.core.stats.ServerStats.FEATURE
            c.refreshCompanionForTests()
        }) { dev.raven.mobile.ui.ServerStatsScreen(it) }
        compose.onNodeWithText("7 days").performClick()
        compose.waitForIdle()
        check(fake.serverStatsAsked == 7) { "asked for ${fake.serverStatsAsked}" }
        val today = dev.raven.core.model.AirDates.civil(System.currentTimeMillis()).day
        val bar = compose.onAllNodes(androidx.compose.ui.test.isSelectable() and androidx.compose.ui.test.hasContentDescription(" $today ", substring = true)).onFirst()
        bar.performClick()
        bar.assert(androidx.compose.ui.test.isSelected())
    }

    private suspend fun libraryUse(c: dev.raven.android.AppContainer) {
        (c.server as dev.raven.testing.FakeServer).companionFeatures += setOf(dev.raven.core.stats.ServerStats.FEATURE, dev.raven.core.stats.LibraryUse.FEATURE, dev.raven.core.admin.SpaceOverview.FEATURE)
        c.refreshCompanionForTests()
    }

    /** Library use, Server stats' other part: how much of each library gets watched, and new additions. */
    @Test fun libraryUse() = shoot("phone-library-use", setup = ::libraryUse, act = {
        compose.onNodeWithText("Library use").performClick()
    }) { dev.raven.mobile.ui.ServerStatsScreen(it) }

    private suspend fun playbackStats(c: dev.raven.android.AppContainer) {
        (c.server as dev.raven.testing.FakeServer).companionFeatures += setOf(dev.raven.core.stats.ServerStats.FEATURE, dev.raven.core.stats.PlaybackStats.FEATURE)
        c.refreshCompanionForTests()
    }

    /** Server stats' playback: how everything played, and why the server converted. */
    @Test fun playbackStats() = shoot("phone-playback-stats", setup = { playbackStats(it) }, act = {
        compose.onNodeWithText("Playback").performClick()
    }) { dev.raven.mobile.ui.ServerStatsScreen(it) }

    /** Server stats' playback further down: the apps and formats. */
    @Test fun playbackStatsBelow() = shoot("phone-playback-stats-below", setup = { playbackStats(it) }, act = {
        compose.onNodeWithText("Playback").performClick()
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("play/video")
    }) { dev.raven.mobile.ui.ServerStatsScreen(it) }

    /** Library use further down: the genres and the shows people stopped watching. */
    @Test fun libraryUseBelow() = shoot("phone-library-use-below", setup = ::libraryUse, act = {
        compose.onNodeWithText("Library use").performClick()
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("use/genres")
    }) { dev.raven.mobile.ui.ServerStatsScreen(it) }

    /** Server stats further down: the week by the hour, and the most watched. */
    @Test fun serverStatsBelow() = shoot("phone-server-stats-below", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.stats.ServerStats.FEATURE
        c.refreshCompanionForTests()
    }, act = { compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("when") }) { dev.raven.mobile.ui.ServerStatsScreen(it) }

    /** Watched at least once: what nobody ever watched goes; pressed again it comes back. */
    @Test fun freeSpaceWatchedOnce() {
        shoot("phone-free-space-watched", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.SpaceOverview.FEATURE
            c.refreshCompanionForTests()
        }, act = { compose.onNodeWithText("Watched at least once").performClick() }) { dev.raven.mobile.ui.FreeSpaceScreen(it) }
        compose.onNodeWithText("The Night Reel (2015)").assertExists()
        compose.onAllNodesWithText("Silver Screen (2019)").assertCountEquals(0)
        compose.onNodeWithText("Watched at least once").performClick()
        compose.onNodeWithText("Silver Screen (2019)").assertExists()
    }

    /** Delete asks first; a refusal leaves the title listed and says why. */
    @Test fun freeSpaceDelete() {
        lateinit var fake: dev.raven.testing.FakeServer
        shoot("phone-free-space-confirm", setup = { c ->
            fake = c.server as dev.raven.testing.FakeServer
            fake.companionFeatures += dev.raven.core.admin.SpaceOverview.FEATURE
            fake.spaceRefusal = dev.raven.core.words.Words.plain("Someone is keeping it.")
            c.refreshCompanionForTests()
        }, act = { compose.onAllNodesWithText("Delete").onFirst().performClick() }, wholeScreen = true) { dev.raven.mobile.ui.FreeSpaceScreen(it) }
        compose.onNodeWithText("Delete The Night Reel (2015)?").assertExists()
        check(fake.deletedForSpace.isEmpty())
        compose.onAllNodesWithText("Delete").onLast().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The Night Reel (2015) was not deleted. Someone is keeping it.").assertExists()
        compose.onNodeWithText("The Night Reel (2015)").assertExists()
    }

    /** Skip marks: each library's intros, recaps and credits, then the shows missing most first. */
    @Test fun skipMarks() = shoot("phone-skip-marks", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.companion.SkipMarks.FEATURE, dev.raven.core.companion.SkipMarks.LIBRARIES_FEATURE)
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.SkipMarksScreen(it) }

    // ---- Ways of watching ----

    private val anime = dev.raven.core.model.MediaItem("m1", "Harbour Lights", dev.raven.core.model.ItemKind.MOVIE, originalLanguage = "ja")

    private fun ways(c: AppContainer) {
        val fake = c.server as dev.raven.testing.FakeServer
        fake.companionFeatures += dev.raven.core.playback.TrackKinds.FEATURE
        fake.originalLanguages = mapOf("m1" to "ja")
    }

    /** A Japanese original's page: Audio and Subtitles named by kind. */
    @Test fun detailsTrackLine() = shoot("phone-details-track-line", setup = { c -> ways(c); c.refreshCompanionForTests() }) { actions ->
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(20.dp)) { dev.raven.mobile.ui.TrackLine(actions, anime) }
    }

    /** A film's Mix panel: four figures, what they mean, and the two unmarked charts. */
    @Test fun detailsMix() = shoot("phone-details-mix", setup = { c ->
        (c.server as FakeServer).mixReports = mapOf("m1" to dev.raven.testing.SampleMix.film)
    }) { actions ->
        val film = kotlinx.coroutines.runBlocking { actions.server.getItem("m1") }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(20.dp)) { dev.raven.mobile.ui.MixPanel(actions.server, film) }
    }

    /** Easy mode keeps the way of watching and drops the per-episode track pills. */
    @Test fun detailsTrackLineEasy() = shoot("phone-details-track-line-easy", setup = { c ->
        ways(c); c.refreshCompanionForTests()
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(easyMode = true))
    }) { actions ->
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(20.dp)) { dev.raven.mobile.ui.TrackLine(actions, anime) }
    }

    private var waySetup: dev.raven.core.playback.TrackSetup? = null

    /** The subtitle list: each track's labels as pills (kind from what it holds), its own title underneath. */
    @Test fun subtitleList() = shoot("phone-subtitle-list", wholeScreen = true, setup = { c ->
        ways(c); c.refreshCompanionForTests()
        waySetup = c.trackSetup(anime)
    }) { _ -> waySetup?.let { dev.raven.mobile.ui.TrackPicker("Subtitles", it.subtitleChoices(), it.subtitleIndex, onSelect = {}) {} } }

    /** Library health with the tracks checks: tags that contradict contents, by show and episode number only. */
    @Test fun libraryHealthTracks() = shoot("phone-library-health-tracks", setup = { c -> ways(c); c.refreshCompanionForTests(); c.checkLibraryHealth(null) },
        act = { compose.onNodeWithText("Incorrectly tagged tracks", substring = true).performClick() }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    // ---- Track fixes (admins) ----

    /** The track fixes are for admins: the account is read, as at sign-in. */
    private suspend fun trackFixes(c: AppContainer) {
        ways(c)
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.diagnostics.TrackFixes.FEATURE
        c.refreshAccount()
    }

    /** Library health with Fix tags, Fix all and Make a signs and songs track on the tracks findings. */
    @Test fun libraryHealthFixes() = shoot("phone-library-health-fixes", setup = { c -> trackFixes(c); c.refreshCompanionForTests(); c.checkLibraryHealth(null) },
        act = { compose.onNodeWithText("Incorrectly tagged tracks", substring = true).performClick() }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    /** The confirmation before tags are changed: each change in words, the count of files. */
    @Test fun fixTagsConfirm() = shoot("phone-fix-tags-confirm", wholeScreen = true, setup = { c -> trackFixes(c); c.refreshCompanionForTests(); c.checkLibraryHealth(null) }, act = {
        compose.onNodeWithText("Incorrectly tagged tracks", substring = true).performClick()
        settle(300)
        compose.onAllNodesWithText("Fix tags").onFirst().performClick()
    }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    /** Remove 1 flagged track: the made copy is removed (an undo), and the count says so. */
    @Test fun trackFixRemoveFlagged() = shoot("phone-track-fix-remove-flagged", wholeScreen = true, setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        compose.onNodeWithText("Changes made to files").performClick()
        compose.onNodeWithText("Remove 1 flagged track").performClick()
        compose.waitForIdle()
        settle(400)
        compose.onNodeWithText("1 track removed.").assertExists()
    }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    /** A subtitle list's labels as pills in the strings file's words, each track's own title underneath, and an admin's Remove under a made track, asking again before it removes. */
    @Test fun subtitleMarks() = shoot("phone-subtitle-marks", wholeScreen = true, act = {
        compose.onAllNodesWithText("Raven").onFirst().assertExists()
        compose.onNodeWithText("Not scanned").assertExists()
        compose.onNodeWithText("Latin America").assertExists()
        compose.onNodeWithText("Remove this track").performClick()
        compose.onNodeWithText("Press again to remove it").assertExists()
    }) { _ ->
        dev.raven.mobile.ui.TrackPicker("Subtitles", listOf(
            dev.raven.core.playback.TrackChoice(-1, Words.plain("Off")),
            dev.raven.core.playback.TrackChoice(3, Words.plain("English · Full"), listOf(P.Language("eng"), P.Kind(dev.raven.core.playback.SubtitleContent.FULL), P.Mark(M.FORCED), P.Format(dev.raven.core.words.Words.plain("SRT"))), name = "English [Forced]"),
            dev.raven.core.playback.TrackChoice(4, Words.plain("Spanish · Full"), listOf(P.Language("spa"), P.Kind(dev.raven.core.playback.SubtitleContent.FULL), P.Mark(M.NOT_SCANNED), P.Format(dev.raven.core.words.Words.plain("SRT"))), name = "Latin America"),
            dev.raven.core.playback.TrackChoice(8, Words.plain("English · Forced"), listOf(P.Language("eng"), P.Mark(M.FORCED), P.Mark(M.RAVEN), P.Mark(M.EXTERNAL), P.Format(dev.raven.core.words.Words.plain("SRT"))),
                name = "Raven foreign lines", madeFix = "fx0"),
        ), 3, onSelect = {}, onRemove = {}, onDismiss = {})
    }

    /** Changes made to files: the flagged made track first with why, then each with its title by number, who made it, and Undo where it can be undone. */
    @Test fun trackFixChanges() = shoot("phone-track-fix-changes", wholeScreen = true, setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        compose.onNodeWithText("Changes made to files").performClick()
    }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    /** Make a subtitle track: forced subtitles, the full track it is made from, the audio it goes with, what it writes. */
    @Test fun makeTrack() = shoot("phone-make-track", wholeScreen = true, setup = { c -> trackFixes(c); c.refreshCompanionForTests() }) { actions ->
        dev.raven.mobile.ui.MakeTrackDialog(actions, anime) {}
    }

    /** Make a subtitle track, Find lines: the groups, why each line was picked with its words hidden, one line left out, nothing written yet. */
    @Test fun makeTrackPreview() = shoot("phone-make-track-preview", wholeScreen = true, setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        compose.onNodeWithText("Find lines").performClick()
        compose.waitForIdle()
        settle(400)
        compose.onNodeWithText("5 lines found", substring = true).assertExists()
        check(compose.onAllNodesWithText("1 of 1 kept", useUnmergedTree = true).fetchSemanticsNodes().size == 2) { "signs and songs each with how many are kept" }
        compose.onNodeWithText("hearing-impaired track leaves it untranslated", substring = true).assertExists()
        compose.onNodeWithText("We ride at dawn. Tell no one.").assertDoesNotExist()
        compose.onNodeWithText("5:12 · Lines in another language").performScrollTo().performClick()
        compose.onNodeWithText("4 lines will be written.").assertExists()
        compose.onNodeWithText("2 of 3 kept").assertExists()
        compose.onNodeWithText("Make track").assertExists()
    }) { actions ->
        dev.raven.mobile.ui.MakeTrackDialog(actions, anime) {}
    }

    /** One show's skip marks: Check now, each season's counts, episodes by number with why one has no intro. */
    @Test fun skipDetail() = shoot("phone-skip-detail") { dev.raven.mobile.ui.SkipDetailScreen(it, "show-west") }

    /** The overview's "Fix these" on the phone: Manage's bar over the first title, its found pictures open. */
    @Test fun manageFixRun() = shoot("phone-manage-fix-run") { actions ->
        val run = listOf(dev.raven.core.admin.FixStep("m1", dev.raven.core.admin.ImageType.LOGO, dev.raven.core.words.Words.plain("Raven")), dev.raven.core.admin.FixStep("m2", dev.raven.core.admin.ImageType.PRIMARY, dev.raven.core.words.Words.plain("Silver Screen")))
        dev.raven.mobile.ui.ManageItemScreen(actions, "m1", images = true, fixRun = run)
    }

    @Test fun logoPreview() = shoot("phone-logo-preview") { actions ->
        val item = kotlinx.coroutines.runBlocking { actions.server.getItem("m1") }
        val logo = dev.raven.core.admin.RemoteImage(actions.server.imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY)!!, null, "Fanart", 800, 310, null, null, transparent = false)
        dev.raven.mobile.ui.LogoPreview(actions, item, dev.raven.core.admin.ImageType.LOGO, logo, false, onUse = {}, onBack = {})
    }

    /** Further down: what to look at (episodes by show and number only) with Images and Find missing, and the biggest files. */
    @Test fun imagesOverviewProblems() = shoot("phone-images-overview-problems", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += dev.raven.core.admin.ImageGuide.FEATURE
        c.refreshCompanionForTests()
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Biggest files"))
    }) { dev.raven.mobile.ui.ImagesOverviewScreen(it) }

    @Test fun playbackTrail() = shoot("phone-playback-trail") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(16.dp)) { dev.raven.mobile.ui.TrailView(dev.raven.testing.sampleTrail()) }
    }

    /** The overview of every title, as read earlier (All titles chosen). */
    @Test fun playbackOverview() = shoot("phone-playback-overview", setup = { c -> c.playbackOverview(null, "All libraries") }) { dev.raven.mobile.ui.PlaybackOverviewScreen(it) }

    @Test fun playbackOverviewPaper() = shoot("phone-playback-overview-paper", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER)); c.playbackOverview(null, "All libraries")
    }) { dev.raven.mobile.ui.PlaybackOverviewScreen(it) }

    /** Opened fresh, nothing is read until a letter is chosen; N reads only the titles filed under N. */
    @Test fun playbackOverviewByLetter() = shoot("phone-playback-overview-letter", act = {
        compose.onNodeWithText("Choose a letter to read the titles filed under it", substring = true).assertExists()
        // The letters scroll sideways: N is brought into view first.
        compose.onNodeWithText("N").performScrollTo().performClick()
        compose.waitForIdle()
        settle(400)
        compose.onNodeWithText("Northern Lights", substring = true).assertExists()
        compose.onNodeWithText("Silver Screen", substring = true).assertDoesNotExist()
    }) { dev.raven.mobile.ui.PlaybackOverviewScreen(it) }

    /** Library health for one letter: H checks only the titles filed under H. */
    @Test fun libraryHealthByLetter() = shoot("phone-library-health-letter", setup = { c -> trackFixes(c); c.refreshCompanionForTests() }, act = {
        compose.onNodeWithText("H").performScrollTo().performClick()
        compose.onNodeWithText("Check").performClick()
        compose.waitForIdle()
        settle(400)
        compose.onNodeWithText("Night Shift", substring = true).assertDoesNotExist()
    }) { dev.raven.mobile.ui.LibraryHealthScreen(it) }

    @Test fun channels() = shoot("phone-channels") { dev.raven.mobile.ui.ChannelsScreen(it) }

    /** With a group chosen in the pill, a channel is tuned in to with them; one they already watch is a tap away. */
    @Test fun channelsWithAGroup() {
        var app: dev.raven.android.AppContainer? = null
        shoot("phone-channels-group", server = FakeServer().apply { watchSessionState = sampleChannelSession("c2") }, setup = { c -> app = c; c.refreshAccount(); c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(saysAny("Join Will on Movie Night")) { "already watching" }
            compose.onAllNodesWithText("Join Will on Movie Night").onFirst().performClick(); settle(600)
            check(app!!.groupSessions.asking.value?.channelId == "c2") { "offered" }
        }) { dev.raven.mobile.ui.ChannelsScreen(it) }
    }

    /** A show starts over on one channel, asked first. */
    @Test fun channelsStartOver() {
        val fake = FakeServer()
        shoot("phone-channels-start-over", server = fake, act = {
            compose.onNodeWithText("Start over…").performClick(); settle(600)
            compose.onNodeWithText("Comfort TV · 3 of 24 watched").performClick(); settle(600)
            check(saysAny("Start The Long Night over?") && fake.startedOver.isEmpty()) { "asked first" }
            compose.onNodeWithText("Start over").performClick(); settle(600)
            check(fake.startedOver == listOf(Triple("c1", "ep-0", null))) { "${fake.startedOver}" }
            check(saysAny("The Long Night starts from the beginning on Comfort TV.")) { "said so" }
            compose.onNodeWithText("Start over…").performClick(); settle(600)
            compose.onNodeWithText("Comfort TV · 3 of 24 watched").performClick(); settle(600)
        }) { dev.raven.mobile.ui.ChannelsScreen(it) }
    }

    /** Admins turn the channels made by themselves off (asked first) at the page's foot. */
    @Test fun channelsAutomatic() {
        val fake = FakeServer()
        shoot("phone-channels-automatic", server = fake, setup = { c -> c.refreshAccount() }, act = {
            compose.onNodeWithText("Automatic channels").performScrollTo().performClick(); settle(600)
            check(saysAny("Turn off automatic channels?") && fake.automaticChannels == true) { "asked first" }
            compose.onNodeWithText("Turn off").performClick(); settle(600)
            check(fake.automaticChannels == false) { "off" }
        }) { dev.raven.mobile.ui.ChannelsScreen(it) }
    }

    @Test fun channelEditor() = shoot("phone-channel-editor") { dev.raven.mobile.ui.ChannelEditorScreen(it, "c1") }

    /** A lineup entry's sheet: shuffled there, it stays open and the line says so. */
    @Test fun channelLineup() = shoot("phone-channel-lineup", wholeScreen = true, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasText("1. ", substring = true)).onFirst().performScrollTo().performClick(); settle(800)
        compose.onAllNodesWithText("Shuffle").onFirst().performClick(); settle(300)
        check(saysAny("shuffled")) { "the line says so" }
        check(saysAny("Move down")) { "the sheet stays open" }
    }) { dev.raven.mobile.ui.ChannelEditorScreen(it, "c1") }

    /** A new time slot opens at once with its own lines; Remove takes it out of the list. */
    @Test fun channelSlot() = shoot("phone-channel-slot", wholeScreen = true, act = { addSlot() }) { dev.raven.mobile.ui.ChannelEditorScreen(it, "c1") }

    @Test fun channelSlotRemoved() = shoot("phone-channel-slot-removed", act = {
        val before = slotLines()
        addSlot()
        check(slotLines() == before + 1) { "added" }
        compose.onAllNodesWithText("Remove").onFirst().performClick(); settle(600)
        check(slotLines() == before) { "removed" }
    }) { dev.raven.mobile.ui.ChannelEditorScreen(it, "c1") }

    private fun slotLines() = compose.onAllNodes(androidx.compose.ui.test.hasText(" in lineup", substring = true)).fetchSemanticsNodes().size

    private fun addSlot() {
        compose.onAllNodesWithText("Add a time slot").onFirst().performScrollTo().performClick(); settle(800)
    }

    /** Bulk edit as lines: a field ticked to lock leaves the ones to unlock, and setting a rating asks which. */
    @Test fun bulkEdit() = shoot("phone-bulk-edit", wholeScreen = true, act = {
        fun open(name: String) { compose.onAllNodesWithText(name).onLast().performScrollTo().performClick(); settle(800) }
        fun tick(name: String) { compose.onAllNodesWithText(name).onLast().performClick(); settle(300) }
        fun done() { compose.onAllNodesWithText("Done").onLast().performClick(); settle(800) }
        open("Fields to lock"); tick("Description"); done()
        check(saysAny("Description")) { "to lock" }
        open("Fields to unlock"); tick("Description"); done()
        check(compose.onAllNodesWithText("Description").fetchSemanticsNodes().size == 1) { "never both" }
        open("Age rating"); tick("Set a rating"); settle(800)
        check(saysAny("Set to")) { "asks which" }
    }) { dev.raven.mobile.ui.BulkEditSheet(it, listOf(MediaItem("m1", "Arrival", ItemKind.MOVIE, genres = listOf("Drama")), MediaItem("m2", "Paddington 2", ItemKind.MOVIE, genres = listOf("Comedy"))), emptyList()) {} }

    /** Movie night's mood, opened from its line. */
    @Test fun movieNightMood() = shoot("phone-movie-night-mood", wholeScreen = true, setup = { c -> c.movieNights.showForTests(nightState()) }, act = {
        compose.onAllNodesWithText("Mood").onFirst().performScrollTo().performClick(); settle(800)
    }) { dev.raven.mobile.ui.MovieNightScreen(it) }

    /** A watch party's reminder as the in-app sheet shows it, and simply in easy mode. */
    @Test fun watchParty() = shoot("phone-watch-party") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.WatchPartyChoices((actions.server as dev.raven.testing.FakeServer).samplePartyPrompt(), onDismiss = {}, onChoose = {})
        }
    }

    /** A session's time has come: start it, or choose something else for it to play. */
    @Test fun sessionReady() = shoot("phone-session-ready") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.WatchPartyChoices((actions.server as dev.raven.testing.FakeServer).sampleStartPrompt(), onDismiss = {}, onChoose = {})
        }
    }

    @Test fun sessionParts() = shoot("phone-session-parts") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.SessionPartChoices(actions, (actions.server as dev.raven.testing.FakeServer).sampleParts(), onChoose = {})
        }
    }

    @Test fun watchPartyEasy() = shoot("phone-watch-party-easy") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.WatchPartyChoices((actions.server as dev.raven.testing.FakeServer).samplePartyPrompt(easy = true), onDismiss = {}, onChoose = {})
        }
    }

    /** Someone's schedule change as the in-app sheet asks it (Yes, No, Later), and the note when it passed (OK). */
    @Test fun scheduleAsk() = shoot("phone-schedule-ask") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.ScheduleChangeChoices((actions.server as dev.raven.testing.FakeServer).sampleSchedulePrompt(), onLater = {}, onAnswer = {})
        }
    }

    @Test fun scheduleDone() = shoot("phone-schedule-done") { actions ->
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.ScheduleChangeChoices((actions.server as dev.raven.testing.FakeServer).sampleSchedulePrompt(done = true), onLater = {}, onAnswer = {})
        }
    }

    /** An invite into a group with a full schedule: labelled lines, the schedule as points, Decline apart from Not now. */
    @Test fun partnerRequestScheduled() = shoot("phone-partner-request-scheduled", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val r = (actions.container.server as dev.raven.testing.FakeServer).partnerInfo.incoming.first()
        dev.raven.mobile.ui.InviteAnswerDialog(actions, r.copy(schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19, together = true, locked = true,
                party = dev.raven.core.partners.PartyTime(listOf(5), 21, 0)))) {}
    }

    /** Changing a two-title group's schedule: every pace's choices, the time, parts per release, the first part, Sequential in order. */
    @Test fun scheduleChange() = shoot("phone-schedule-change", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val g = (actions.container.server as dev.raven.testing.FakeServer).partnerInfo.groups.first().let {
            it.copy(
                titleList = listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven")),
                schedule = dev.raven.core.partners.GroupSchedule(
                    dev.raven.core.partners.GroupSchedule.WEEKLY, weekdays = listOf(1, 4), hour = 20, minute = 30, perRelease = 2, sequential = true,
                ),
            )
        }
        dev.raven.mobile.ui.ScheduleChangeDialog(actions, g) {}
    }

    /** A watch group's page: the title over its art, Play for the group's next episode, the conversation's latest (new ones counted, further on only counted), where everyone is, the titles. */
    @Test fun groupPage() = shoot("phone-group-page", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "groupconversation", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.GroupScreen(it, "g2") }

    /** Group stats (the sheet's contents): what the group watched, what was together, each title's bar, each person's count. */
    @Test fun groupStats() = shoot("phone-group-stats") { actions -> androidx.compose.foundation.layout.Column { dev.raven.mobile.ui.GroupStatsContent(actions, "g2") } }

    /** The user's watch groups (Home's Watching together heading): each group's poster, titles, people and line, Watch something with someone and Invites and privacy below. */
    @Test fun watchGroups() = shoot("phone-watch-groups", setup = { c -> c.refreshCompanionForTests() }) { dev.raven.mobile.ui.WatchGroupsScreen(it) }

    /** The group's whole conversation: headings where it was said, the user's own on the right, further on locked, the message box. */
    @Test fun groupConversation() = shoot("phone-group-conversation", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "groupconversation", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }) { dev.raven.mobile.ui.GroupConversationScreen(it, "g2", "series-1") }

    /** A message tapped in the group's conversation: the quick reactions (the user's own lit) and Reply. */
    @Test fun groupMessageChoices() = shoot("phone-group-message-choices", wholeScreen = true, setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads", "groupconversation", "notereactions", "notereplies")
        c.refreshCompanionForTests()
    }, act = {
        settleUntil("the conversation") { compose.onAllNodes(androidx.compose.ui.test.hasText("That ending!")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("That ending!"))[0].performClick()
        settleUntil("the choices") { compose.onAllNodes(androidx.compose.ui.test.hasText("Reply")).fetchSemanticsNodes().isNotEmpty() }
    }) { dev.raven.mobile.ui.GroupConversationScreen(it, "g2", "series-1") }

    @Test fun watchPartners() = shoot("phone-watch-partners", setup = { c -> c.refreshCompanionForTests() }) { dev.raven.mobile.ui.WatchPartnersScreen(it) }

    /** The guided setup's first step: the search, Browse's libraries and Recently watched (nothing loaded yet), a title picked, Next, and Cancel. */
    @Test fun groupSetupWhat() = shoot("phone-group-setup-what", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        dev.raven.mobile.ui.GroupSetupPages(actions, dev.raven.core.partners.GroupSetup(titles = listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")))) {}
    }

    /** The title picker with a library opened: A–Z and Recently added, the letters, its posters (one picked). */
    @Test fun titlePickerLibrary() = shoot("phone-title-picker-library", setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the library's line") { saysAny("Library") }
        compose.onAllNodesWithText("Library").onFirst().performClick()
        settleUntil("the libraries") { compose.onAllNodes(androidx.compose.ui.test.hasText("Movies")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Movies")).performClick()
        settleUntil("the library's posters") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Arclight", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Arclight", substring = true)).performClick()
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: Arclight")).fetchSemanticsNodes().isNotEmpty()) { "a tap picks it" }
    }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions) {} }

    /** Playlists: square pictures shown whole, and names long enough to tell two orders of one series apart. */
    @Test fun titlePickerPlaylists() = shoot("phone-title-picker-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests() }, act = {
        settleUntil("the library's line") { saysAny("Library") }
        compose.onAllNodesWithText("Library").onFirst().performClick()
        settleUntil("the libraries") { compose.onAllNodes(androidx.compose.ui.test.hasText("Playlists")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Playlists")).performClick()
        settleUntil("the playlists") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Booth Saga Release Order", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions) {} }

    /** Watch groups on playlists: the list and the group's own page show the square pictures whole beside a show's poster. */
    @Test fun watchGroupsPlaylists() = shoot("phone-watch-groups-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { dev.raven.mobile.ui.WatchGroupsScreen(it) }

    @Test fun groupPagePlaylists() = shoot("phone-group-page-playlists", server = dev.raven.testing.SquarePlaylistsServer(), setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { dev.raven.mobile.ui.GroupScreen(it, "g0") }

    /** Recently watched as a sheet over the picker: posters, two picked, the sheet still open. */
    @Test fun titlePickerRecent() = shoot("phone-title-picker-recent", setup = { c -> c.refreshCompanionForTests() }, wholeScreen = true, act = {
        compose.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Recently watched")).performClick()
        settleUntil("the sheet's posters") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Raven, 2023", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("The Night Reel", substring = true)).performClick()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Raven, 2023", substring = true)).performClick()
        settle(400)
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Pick as many as you like")).fetchSemanticsNodes().isNotEmpty()) { "the sheet stays open" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Picked: The Night Reel and Raven")).fetchSemanticsNodes().isNotEmpty()) { "both picked" }
    }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions) {} }

    /** Typing a name shows what's found as posters in place of Browse. */
    @Test fun titlePickerSearch() = shoot("phone-title-picker-search", setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Raven")
        settleUntil("found") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Raven, 2023", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Found")).fetchSemanticsNodes().isNotEmpty()) { "found" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Recently watched")).fetchSemanticsNodes().isEmpty()) { "Browse gives way to what's found" }
    }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions) {} }

    /** Who: several people ticked (and names typed), all invited into one group. */
    @Test fun groupSetupWho() = shoot("phone-group-setup-who", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.WHO,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2", "user-3"), typed = "suzy",
        )
        dev.raven.mobile.ui.GroupSetupPages(actions, start) {}
    }

    /** The release schedule as lines: how often chosen in its sheet, then days ticked in one that stays open, then the time from its two lists. */
    @Test fun groupSetupPace() = shoot("phone-group-setup-pace", setup = { c -> c.refreshCompanionForTests() }, act = { pickPace() }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions, paceStep) {} }

    @Test fun groupSetupTime() = shoot("phone-group-setup-time", wholeScreen = true, setup = { c -> c.refreshCompanionForTests() }, act = {
        pickPace()
        compose.onAllNodesWithText("Time").onFirst().performClick(); settle(800)
        compose.onAllNodesWithText(":30").onFirst().performClick(); settle(300)
        check(saysAny(":30\u202FPM")) { "the time says so at once" }
    }) { actions -> dev.raven.mobile.ui.GroupSetupPages(actions, paceStep) {} }

    private val paceStep = dev.raven.core.partners.GroupSetup(
        dev.raven.core.partners.GroupSetup.Step.PACE,
        listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven")), people = listOf("user-2"),
    )

    private fun pickPace() {
        compose.onAllNodesWithText("How often").onFirst().performClick(); settle(800)
        compose.onAllNodesWithText("Weekly").onFirst().performClick(); settle(800)
        check(saysAny("Weekly") && !saysAny("Monthly")) { "chosen, and its sheet closed" }
        compose.onAllNodesWithText("Days").onFirst().performClick(); settle(800)
        compose.onAllNodesWithText("Monday").onFirst().performClick(); settle(300)
        check(saysAny("Tuesday")) { "the days stay open for more" }
        compose.onAllNodesWithText("Done").onFirst().performClick(); settle(800)
        check(saysAny("Mon") && !saysAny("Tuesday")) { "on the line" }
    }

    /** The group's name: typed or one at random, another each press. */
    @Test fun groupSetupName() {
        val fake = FakeServer().apply { companionFeatures += dev.raven.core.partners.GroupNames.FEATURE }
        val names = dev.raven.core.partners.GroupNames.RANDOM.map { it.en() }
        shoot("phone-group-setup-name", server = fake, setup = { c -> c.refreshCompanionForTests() }, act = {
            compose.onAllNodesWithText("Random name").onFirst().performClick(); settle(300)
            val one = names.single(::saysAny)
            compose.onAllNodesWithText("Random name").onFirst().performClick(); settle(300)
            check(names.single(::saysAny) != one) { "another each press" }
        }) { actions ->
            val start = dev.raven.core.partners.GroupSetup(
                dev.raven.core.partners.GroupSetup.Step.NAME,
                listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
                schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.DAILY, hour = 21),
            )
            dev.raven.mobile.ui.GroupSetupPages(actions, start) {}
        }
    }

    /** A daily release's live sessions: with each release, in one choice, at the time parts open. */
    @Test fun groupSetupSessionWithReleases() = shoot("phone-group-setup-session", server = FakeServer().apply { companionFeatures += dev.raven.core.partners.PartyTime.RELEASES }, setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onAllNodesWithText("Days").onFirst().performClick(); settle(800)
        check(saysAny("Every day") && saysAny("Monday")) { "every day, or single ones" }
        compose.onAllNodesWithText("With each release").onFirst().performClick(); settle(800)
        check(saysAny("With each release") && !saysAny("Monday") && saysAny("9:00\u202FPM")) { "chosen, its sheet closed, at the time parts open" }
    }) { actions ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.SESSION,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.DAILY, hour = 21),
        )
        dev.raven.mobile.ui.GroupSetupPages(actions, start) {}
    }

    /** Its last step: the Together switch, what it means, what's chosen, and Send the invite. */
    @Test fun groupSetupTogether() = shoot("phone-group-setup-together", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.TOGETHER,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, together = true, party = dev.raven.core.partners.PartyTime(listOf(5), 21)),
        )
        dev.raven.mobile.ui.GroupSetupPages(actions, start) {}
    }

    /** The last step with a paced schedule and Together on: "If someone plays ahead", Do not allow chosen, and the summary saying locked. */
    @Test fun groupSetupPlayAhead() = shoot("phone-group-setup-play-ahead", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val start = dev.raven.core.partners.GroupSetup(
            dev.raven.core.partners.GroupSetup.Step.TOGETHER,
            listOf(dev.raven.core.partners.GroupTitle("series-1", "The Night Reel")), people = listOf("user-2"),
            schedule = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, together = true, locked = true),
        )
        dev.raven.mobile.ui.GroupSetupPages(actions, start) {}
    }.also {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText(dev.raven.core.partners.GroupSchedule.PLAY_AHEAD.en())).fetchSemanticsNodes().isNotEmpty()) { "the play-ahead line" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Every Thursday, 7:00\u202FPM, keep pace, locked", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "the summary says locked" }
    }

    /** A group whose schedule doesn't allow playing ahead: "Opens Thursday 7pm", why, and only OK (no Watch individually). */
    @Test fun playAheadRefused() {
        var ask: dev.raven.core.plugins.GuardDecision.Ask? = null
        shoot("phone-play-ahead-refused", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).partnerInfo = dev.raven.core.partners.PartnersInfo(
                listOf(
                    dev.raven.core.partners.WatchGroup(
                        "g1", "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("user-2", "Will")), 0,
                        dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19, locked = true),
                        lockedFromId = "s2e1", opensDay = 4,
                    ),
                ),
                emptyList(), emptyList(),
            )
            ask = c.watchPartners.beforePlay(c.server.getItem("s2e1"), c.plugins.host, null) as dev.raven.core.plugins.GuardDecision.Ask
        }) { dev.raven.mobile.ui.GuardDialog(ask!!) {} }
        check(ask!!.title.en() == "Opens Thursday " + dev.raven.android.words.clockText(19, 0)) { ask!!.title.en() }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("OK")).fetchSemanticsNodes().isNotEmpty()) { "OK" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Watch as Individual")).fetchSemanticsNodes().isEmpty()) { "nothing to watch for oneself" }
    }

    /** A long press on a group's card: that group's choices (mark for the group, same room, add a title, …). */
    @Test fun togetherChoices() = shoot("phone-together-choices", setup = { c -> c.refreshCompanionForTests() }) { actions ->
        val info = (actions.server as dev.raven.testing.FakeServer).partnerInfo
        val card = dev.raven.core.model.MediaItem("s1e2", "Episode 2", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 2, watchGroupId = "g1")
        val choices = dev.raven.core.partners.TogetherRow.choices(card, info, emptyMap(), emptyList(), canWatchNow = true, ownSpoilers = emptySet(), canAsk = true, groupPages = true)
        check(choices.any { it is dev.raven.core.partners.TogetherChoice.InTheRoom }) { choices.map { it.label }.toString() }
        dev.raven.mobile.ui.TogetherChoicesList("The Night Reel", dev.raven.core.partners.TogetherRow.panelLines(card, info, emptyMap()), choices) {}
    }

    /** "Watch live together…": start it, or ask someone in the group to; and "Spoilers", saying what each does and how far it goes. */
    @Test fun togetherChoicePages() = shoot("phone-together-choice-pages") { _ ->
        val episode = dev.raven.core.model.MediaItem("s1e2", "Episode 2", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 2)
        val will = dev.raven.core.words.Words.plain("Will")
        androidx.compose.foundation.layout.Column {
            dev.raven.mobile.ui.WatchLiveList(dev.raven.core.partners.TogetherChoice.WatchLive(dev.raven.core.partners.TogetherChoice.WatchNow(episode, "g1", listOf("u"), will), dev.raven.core.partners.TogetherChoice.AskToWatch(episode, "g1", will)), onBack = {}) {}
            dev.raven.mobile.ui.SpoilersByList(dev.raven.core.partners.TogetherChoice.SpoilersBy("series-1", "The Night Reel", own = false), onBack = {}) {}
        }
    }

    /** After a playback from a group's card that's next in another group too: "Just this group / All groups where it is next". */
    @Test fun countingPrompt() = shoot("phone-counting-prompt") { actions ->
        val info = (actions.server as dev.raven.testing.FakeServer).partnerInfo
        val counting = dev.raven.core.partners.Counting(dev.raven.core.partners.PlayOrigin.GroupCard("g1"), listOf(info.groups[0]), listOf(info.groups[1]))
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            dev.raven.mobile.ui.CountingChoices(dev.raven.core.partners.CountAsk(listOf("s1e2"), "S1:E2 · Episode 2", counting)) {}
        }
    }

    @Test fun seriesWithPartner() = shoot("phone-series-partner", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true))
        c.refreshCompanionForTests()
    }) { DetailsScreen(it, "series-1", null) }

    /** A collection's page: its artwork, how many are watched, Continue with the one under way, its titles in release order. */
    /** A show being watched again: its own marks and next episode, Stop rewatch beside the pill (asked first), and back to the user's own by the pill. */
    @Test fun showRewatch() = shoot("phone-show-rewatch", setup = { c -> check(c.playlists.startRewatch("series-1")) }, act = {
        fun shows(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        fun tap(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasClickAction()).onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(shows("Play S1:E1")) { "the rewatch begins with the first episode" }
        tap("Individual (rewatch)  ▾"); settle(600)
        check(shows("Play S2:E4") && !shows("Stop rewatch")) { "the pill goes back to the user's own marks" }
        tap("Individual  ▾"); settle(600)
        tap("Stop rewatch"); settle(600)
        check(shows("Stop this rewatch?")) { "asked first" }
        tap("Cancel"); settle(600)
        check(shows("Play S1:E1")) { "nothing stopped" }
    }) { DetailsScreen(it, "series-1", null) }

    /** A show watched to its end offers a rewatch by its pill; a season's page has "Rewatch from here" under More. */
    @Test fun showFinishedOffersRewatch() = shoot("phone-show-rewatch-offer", server = object : dev.raven.core.MediaServer by FakeServer() {
        private val fake = FakeServer()
        override suspend fun allEpisodes(seriesId: String) = fake.allEpisodes(seriesId).map { it.copy(user = it.user.copy(played = true, positionMs = 0)) }
    }, act = {
        compose.onNode(androidx.compose.ui.test.hasText("Start a rewatch") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        // Started and read back on real threads: waited for, up to 10 seconds on a slow machine.
        for (i in 1..100) { if (compose.onAllNodes(androidx.compose.ui.test.hasText("Stop rewatch")).fetchSemanticsNodes().isNotEmpty()) break; Thread.sleep(50); settle(100) }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Stop rewatch")).fetchSemanticsNodes().isNotEmpty()) { "started, and the page shows it" }
    }) { DetailsScreen(it, "series-1", null) }

    @Test fun collectionPage() = shoot("phone-collection") { DetailsScreen(it, "c1", null) }

    private fun collections(name: String, section: String? = null, server: dev.raven.core.MediaServer = dev.raven.testing.CollectionsServer(), wholeScreen: Boolean = false, act: () -> Unit = {}) =
        shoot("phone-collections-$name", server = server, act = act, wholeScreen = wholeScreen) { dev.raven.mobile.ui.LibraryScreen(it, "lib-boxsets", startSection = section) }

    /** The Collections library: the one last played large with its play button, the others being watched, then a row for each sort. */
    @Test fun collectionsPage() = collections("page") {
        settle(1_000)
        check(saysAny("The Night Reel S") && saysAny("5 of 8 watched") && saysAny("See all 3") && saysAny("5 of 11")) { "the one last played, and the rows" }
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("See all 3"))).performScrollToNode(androidx.compose.ui.test.hasText("More collections"))
        settle(400)
        check(saysAny("such as") || saysAny("1 collection, Lumen Pictures")) { "the other sorts as lines" }
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("More collections"))).performScrollToIndex(0)
        settle(400)
    }
    @Test fun collectionsSeries() = collections("series", "SERIES") { settle(500); check(saysAny("Film series") && saysAny("Dye Transfer") && !saysAny("Lumen Pictures")) { "one sort only" } }
    @Test fun collectionsOptions() = collections("options", wholeScreen = true) {
        settle(500); compose.onNodeWithContentDescription("Collection options").performClick(); settle(800)
        compose.onNodeWithText("Show missing titles").assertIsOff()
    }

    /** A franchise: what's behind the user folded away, its missing titles only once asked for, in the order chosen. */
    @Test fun franchisePage() = shoot("phone-franchise", server = dev.raven.testing.CollectionsServer(), act = {
        settle(800)
        val page = compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Continue The Night Reel S", substring = true)))
        page.performScrollToNode(androidx.compose.ui.test.hasText("4 watched")); settle(300)
        check(!saysAny("Changeover") && !saysAny("Strikes Back") && saysAny("1977 to 1999")) { "the watched ones folded, nothing missing" }
        compose.onNodeWithText("Not in your library").performClick(); settle(800)
        page.performScrollToNode(androidx.compose.ui.test.hasText("Changeover: A Booth Story")); settle(300)
    }) { DetailsScreen(it, "c-booth", null) }

    private fun tapSaid(name: String) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(name)).onFirst().performClick(); settle(800) }
    private fun tapText(name: String) { compose.onAllNodes(androidx.compose.ui.test.hasText(name)).onFirst().performClick(); settle(800) }

    /** A franchise's watch orders, from its page: the recommended one first; Follow makes the playlist. */
    @Test fun watchOrdersSheet() {
        val server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.CollectionsServer())
        shoot("phone-watch-orders-sheet", server = server, wholeScreen = true, act = {
            settleUntil("the button") { saysAny("Watch orders") }
            tapText("Watch orders")
            check(saysAny("The Booth Release") && saysAny("412 in your library") && saysAny("Best for a first watch.")) { "the orders" }
        }) { DetailsScreen(it, "c-booth", null) }
        tapSaid("Follow The Booth Machete")
        check(server.followed == listOf("booth-machete" to true)) { "followed: ${server.followed}" }
    }

    /** Easy mode leaves the button out. */
    @Test fun watchOrdersEasy() = shoot("phone-watch-orders-easy", server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.CollectionsServer()), setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(easyMode = true))
    }, act = { settle(1_500); check(!saysAny("Watch orders")) { "no extra button in Easy mode" } }) { DetailsScreen(it, "c-booth", null) }

    /** Your watch orders: followed, followed before with its place kept, and how other apps' playlists begin. */
    @Test fun watchOrdersYours() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        shoot("phone-watch-orders-yours", server = server, act = {
            settleUntil("the orders") { saysAny("3 of 19 watched") }
            check(saysAny("Your place is kept: 61 watched") && saysAny("All watch orders")) { "what was followed before, and the rest" }
            tapText("Start at the next unwatched title")
            check(server.startsAtNext) { "the switch is kept on the server" }
        }) { dev.raven.mobile.ui.WatchOrdersScreen(it) }
        tapSaid("Follow Cue Dots Release")
        check(server.followed == listOf("cue-dots-release" to true)) { "followed again: ${server.followed}" }
    }

    @Test fun watchOrdersAll() = shoot("phone-watch-orders-all", server = dev.raven.testing.WatchOrdersServer(FakeServer()), act = {
        settleUntil("the orders") { saysAny("The Booth Release") }
    }) { dev.raven.mobile.ui.WatchOrdersScreen(it, all = true) }

    /** A playlist of a watch order: More has the others, and stopping, which says what it does. */
    @Test fun watchOrderPlaylist() {
        val server = dev.raven.testing.WatchOrdersServer(dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") })
        kotlinx.coroutines.runBlocking { server.followOrder("booth-release", true) }
        shoot("phone-watch-order-playlist", server = server, wholeScreen = true, setup = { c -> c.refreshCompanionForTests() }, act = {
            settleUntil("the page") { saysAny("Booth") }
            settle(1_000); tapSaid("More")
            check(saysAny("Stop following") && saysAny("for you only")) { "stopping, and what it does" }
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "booth-timeline") }
        tapText("Stop following")
        check(server.followed.last() == ("booth-release" to false)) { "stopped: ${server.followed}" }
    }

    /** Settings, for admins: the switch, names, own lists, and each list; one of them; a name matched; a list put together. */
    @Test fun watchOrderSettings() = shoot("phone-watch-order-settings", server = dev.raven.testing.WatchOrdersServer(FakeServer()), act = {
        settleUntil("the settings") { saysAny("412 of 414 in your library") }
        check(saysAny("Keep watch orders") && saysAny("Names that do not match") && saysAny("Your own lists")) { "the lines" }
    }) { dev.raven.mobile.ui.WatchOrderSettingsScreen(it) }

    @Test fun watchOrderList() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        shoot("phone-watch-order-list", server = server, act = {
            settleUntil("what's missing") { saysAny("S07E11-E12") }
            check(saysAny("2 titles missing") && saysAny("8 recommended breaks.")) { "counts and numbers only" }
        }) { dev.raven.mobile.ui.WatchOrderListScreen(it, "booth-release") }
        tapText("Recommended")
        check(!server.admin.orders.first { it.name == "The Booth Release" }.recommended) { "no longer recommended" }
    }

    @Test fun watchOrderNames() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        shoot("phone-watch-order-names", server = server, wholeScreen = true, act = {
            settleUntil("the names") { saysAny("Harbor Lights") }
            tapText("Harbor Lights")
            check(saysAny("Choose the show it is in your library")) { "the search" }
            compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("Night"); settle(1_500)
            check(saysAny("The Night Reel")) { "the show found" }
        }) { dev.raven.mobile.ui.WatchOrderNamesScreen(it) }
        compose.onAllNodes(androidx.compose.ui.test.hasText("The Night Reel", substring = true)).onFirst().performClick(); settle(800)
        check(dev.raven.core.playlists.ListedShow("Harbor Lights", "The Night Reel (2021)") in server.admin.names) { "named: ${server.admin.names}" }
    }

    @Test fun ownWatchOrder() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        shoot("phone-own-watch-order", server = server, act = {
            settleUntil("the list") { saysAny("The Last Reel") }
            check(saysAny("Season 1, episodes 1 to 12") && saysAny("In this order")) { "its steps" }
            // Its handle dragged down one line: the first step becomes the second.
            val rows = compose.onAllNodes(androidx.compose.ui.test.hasText("Season 1, episodes 1 to 12"))
            rows.onFirst().performTouchInput { down(centerRight - androidx.compose.ui.geometry.Offset(30f, 0f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, height / 10f)) }; up() }
            settle(600)
        }) { dev.raven.mobile.ui.OwnListScreen(it, "own.quiet") }
        // Another name: still the same list.
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextReplacement("Quieter Nights"); settle(400)
        tapText("Save")
        check(server.admin.own.single().let { it.id == "own.quiet" && it.name == "Quieter Nights" }) { "renamed: ${server.admin.own}" }
        val steps = server.ownLists.getValue("own.quiet").steps
        check(steps[0] is dev.raven.core.playlists.ListStep.Pause && (steps[1] as dev.raven.core.playlists.ListStep.Episodes).season == 1) { "moved and saved: $steps" }
    }

    /** A new list: a show's season and a film added from the search, a break, and Save only once it has a name. */
    @Test fun newWatchOrder() {
        val server = dev.raven.testing.WatchOrdersServer(FakeServer())
        shoot("phone-new-watch-order", server = server, wholeScreen = true, act = {
            settle(500); tapText("Add titles")
            compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onLast().performTextReplacement("Reel"); settle(1_500)
            tapText("The Night Reel  ·  2021"); tapText("Season 2")
            check(saysAny("Season 2, episodes 1 to 12")) { "the season added" }
            tapText("Add a break")
            check(saysAny("Length")) { "the break's own sheet" }
        }) { dev.raven.mobile.ui.OwnListScreen(it, null) }
        tapText("Done")
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextReplacement("Late Nights"); settle(400)
        tapText("Save")
        check(server.ownLists["own.new"]?.takeIf { it.name == "Late Nights" }?.steps?.size == 2) { "saved: ${server.ownLists.keys}" }
    }

    private fun fakeWithPictures(c: AppContainer) = (c.server as dev.raven.testing.FakeServer).apply { catchUpPictures = true }

    /** What's said in the picture in front of Catch up. */
    private fun catchUpLine() = compose.onAllNodes(androidx.compose.ui.test.hasText("“", substring = true)).fetchSemanticsNodes().first()
        .config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text

    /** Catch up: it opens on the last picture with what's said there; Earlier goes back one. */
    @Test fun catchUp() = shoot("phone-catch-up", setup = { c -> c.openingCatchUp(fakeWithPictures(c).catchUpNext()) }, act = {
        compose.onNodeWithText("Watch from here").assertExists()
        compose.onNodeWithText("Play S2:E4").assertExists()
        val before = catchUpLine()
        compose.onNodeWithContentDescription("Earlier").performClick()
        settle(1_500)
        check(catchUpLine() != before) { "Earlier shows an earlier picture's line" }
    }) { dev.raven.mobile.ui.CatchUpScreen(it) }

    /** The page comes before playing only after a break, once, and never when switched off. */
    @Test fun catchUpDue() = kotlinx.coroutines.runBlocking {
        val c = AppContainer(compose.activity, "test", "0", serverOverride = FakeServer(), downloadStoreOverride = MemoryDownloadStore(DownloadsData()))
        c.displaySettings.import("user-1", emptyMap())
        // No pictures of the last one watched: nothing to stop for.
        val next = fakeWithPictures(c).catchUpNext()
        (c.server as FakeServer).catchUpPictures = false
        check(!c.catchUpDue(next)) { "nothing to show" }
        fakeWithPictures(c)
        c.displaySettings.savePrefs("user-1", DisplayPrefs(recapAfterDays = 0))
        check(!c.catchUpDue(next)) { "switched off" }
        c.displaySettings.savePrefs("user-1", DisplayPrefs(recapAfterDays = 365))
        check(!c.catchUpDue(next)) { "six weeks isn't a year" }
        c.displaySettings.savePrefs("user-1", DisplayPrefs(recapAfterDays = 14))
        check(!c.catchUpDue(next.copy(user = next.user.copy(lastPlayedMs = System.currentTimeMillis())))) { "part watched today" }
        check(c.catchUpDue(next)) { "six weeks since the last one" }
        check(c.catchUpAsk?.checked == true)
        check(!c.catchUpDue(next)) { "its Play goes straight on" }
    }

    @Test fun licenses() = shoot("phone-licenses") { dev.raven.mobile.ui.LicensesScreen() }

    @Test fun serverAddresses() = shoot("phone-servers") { dev.raven.mobile.ui.ServersScreen(it) }

    /** Paper (light): the servers page's panels and results take the page's ink, never white on paper. */
    @Test fun serversPaper() = shoot("phone-servers-paper", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER))
    }) { dev.raven.mobile.ui.ServersScreen(it) }

    @Test fun login() = shoot("phone-login") { LoginScreen(it, "http://192.168.1.20:8096", "Home") {} }

    /** Home opens on the title to carry on with, which its row then leaves out. */
    @Test fun home() {
        shoot("phone-home") { MainScreen(it) {} }
        compose.onNodeWithText("Resume ·", substring = true).assertExists()
        compose.onNodeWithContentDescription("Customize this page").assertExists()
        compose.onAllNodesWithText("Edit rows").assertCountEquals(0)
    }

    /** Scrolled: the page's colour comes in behind the bar, and the rows run on behind the navigation pill. */
    @Test fun homeScrolled() = shoot("phone-home-scrolled", act = {
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.72f, endY = height * 0.05f, durationMillis = 600) }
        settle(1_500)
    }) { MainScreen(it) {} }

    /** Home on its rows: every one in large artwork, no title above them. */
    @Test fun homeArtworkRows() {
        shoot("phone-home-artwork-rows", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS)) }) { MainScreen(it) {} }
        compose.onAllNodesWithText("Resume ·", substring = true).assertCountEquals(0)
    }

    private fun prefsNow() = kotlinx.coroutines.runBlocking { shot!!.displaySettings.prefs("user-1").first() }

    private fun openCustomize() {
        compose.onNodeWithContentDescription("Customize this page").performClick()
        compose.waitForIdle(); settle(1_000); compose.waitForIdle()
    }

    /** [text] is in the Customize sheet, further down maybe. */
    private fun inSheet(text: String) { compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText(text)) }

    /** Taps what says [text] in the Customize sheet, scrolling the sheet to it first. */
    private fun tapInSheet(text: String) {
        val it = androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasClickAction()
        if (compose.onAllNodes(it).fetchSemanticsNodes().isEmpty()) compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(it)
        runCatching { compose.onAllNodes(it).onFirst().performScrollTo() }
        compose.waitForIdle(); settle(300)
        compose.onAllNodes(it).onFirst().performClick()
        compose.waitForIdle(); settle(700); compose.waitForIdle()
    }

    /** Customize on Home: the page itself drawn small, the five lines and what each is set to. */
    @Test fun homeCustomize() {
        shoot("phone-home-customize", act = ::openCustomize) { MainScreen(it) {} }
        listOf("Every page", "Style", "Colors", "Layout", "Rows", "Information", "Done").forEach { compose.onNodeWithText(it).assertExists() }
        inSheet("Atmosphere")
        inSheet("Home opens on")
        compose.onNodeWithText("Home only").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-home-customize-page.png")
        compose.onNodeWithContentDescription("Your page, drawn small", substring = true).assertExists()
        // Nothing on the small page can be found or pressed.
        compose.onAllNodesWithContentDescription("Customize this page").assertCountEquals(0)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle(); settle(800)
        compose.onNodeWithContentDescription("Customize this page").assertExists()
    }

    /** Layout: Artwork rows is saved at the tap and shown in the picture; Undo puts Large title back. */
    @Test fun customizeLayout() {
        shoot("phone-customize-layout", act = { openCustomize(); tapInSheet("Home opens on"); tapInSheet("Artwork rows"); settle(1_500) }) { MainScreen(it) {} }
        settleUntil("Artwork rows wasn't saved") { prefsNow().mobileHome == dev.raven.core.pages.MobileHome.ARTWORK_ROWS }
        compose.onNodeWithText("You chose").assertExists()
        compose.onNodeWithText("Undo").performClick()
        settleUntil("Undo didn't bring Large title back") { prefsNow().mobileHome == dev.raven.core.pages.MobileHome.LARGE_TITLE }
        settle(500)
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    /** Rows: artwork with logos on every row, each title's logo (or its name) on its picture. */
    @Test fun customizeRows() {
        shoot("phone-customize-rows", act = { openCustomize(); tapInSheet("Rows"); tapInSheet("Artwork with logos"); settle(1_500) }) { MainScreen(it) {} }
        settleUntil("the look wasn't saved") { prefsNow().rowLook?.logoCards == true }
        // Film pages, libraries and Home alike: one setting, so no row has its own.
        check(kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }.isEmpty())
    }

    /** Home with artwork and logos on every row, full size. */
    @Test fun homeLogoRows() = shoot("phone-home-logo-rows", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS, rowLook = dev.raven.core.rows.RowPick.ARTWORK_LOGOS.apply(dev.raven.core.rows.RowDisplay())))
    }) { MainScreen(it) {} }

    /** Rows with a look of their own: giving every row one asks first, and Undo brings each back. */
    @Test fun customizeRowsAsk() {
        val row = dev.raven.core.rows.MediaRow("home/latest/lib-movies", dev.raven.core.words.Words.plain("Latest movies"), emptyList(), dev.raven.core.rows.RowDisplay())
        val film = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP)
        shoot("phone-customize-rows-ask", setup = { c -> c.displaySettings.save("user-1", row, film) }, wholeScreen = true, act = { openCustomize(); tapInSheet("Rows"); tapInSheet("Large posters") }) { MainScreen(it) {} }
        compose.onNodeWithText("Use on every row").performClick()
        fun own() = kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }
        settleUntil("every row has it") { prefsNow().rowLook?.size == dev.raven.core.rows.RowSize.LARGE && own().isEmpty() }
        settleUntil("there's an Undo") { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        settleUntil("Undo brings the row's own look back") { prefsNow().rowLook == null && own().singleOrNull()?.display == film }
    }

    /** Style: the ready-made ones first, the rest under More styles; a tap asks, saying what it replaces, then changes the page in the picture. */
    @Test fun customizeStyle() {
        lateinit var c0: AppContainer
        shoot("phone-customize-style", setup = { c -> c0 = c }, act = {
            openCustomize(); tapInSheet("Style"); tapInSheet("Marquee")
            compose.onNodeWithText("Use the Marquee style?").assertExists()
            compose.onNodeWithText("Glass → Marquee").assertExists()
            check(kotlinx.coroutines.runBlocking { c0.displaySettings.prefs("user-1").first() }.style == null) { "nothing is saved before the answer" }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/phone-customize-style-ask.png")
            compose.onNodeWithText("Use Marquee").performClick(); settle(1_500)
        }) { MainScreen(it) {} }
        settleUntil("Marquee wasn't saved") { prefsNow().style == dev.raven.core.pages.AppStyle.MARQUEE }
    }

    /** Colors: the theme and the accent. */
    @Test fun customizeColors() = shoot("phone-customize-colors", act = { openCustomize(); tapInSheet("Colors"); tapInSheet("Paper"); settle(1_500) }) { MainScreen(it) {} }

    @Test fun customizeRowsFine() = shoot("phone-customize-rows-fine", act = { openCustomize(); tapInSheet("Rows"); tapInSheet("Fine-tune") }) { MainScreen(it) {} }

    @Test fun customizeInformation() {
        shoot("phone-customize-information", act = { openCustomize(); tapInSheet("Information"); tapInSheet("Everything"); settle(1_000) }) { MainScreen(it) {} }
        settleUntil("Everything wasn't saved") { prefsNow().let { it.criticRating && it.endTime } }
        tapInSheet("Fine-tune")
        tapInSheet("Critic rating")
        settleUntil("the switch wasn't saved") { !prefsNow().criticRating }
        compose.onNodeWithText("You changed").assertExists()
    }

    /** Home's own information: less is written there and nowhere else, until it's the same as every page again. */
    @Test fun customizePageInformation() {
        fun open() { inSheet("Home only"); compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Character art")); compose.onAllNodes(androidx.compose.ui.test.hasText("Information") and androidx.compose.ui.test.hasText("Same as every page")).onFirst().performClick(); compose.waitForIdle(); settle(700) }
        shoot("phone-customize-page-information", act = { openCustomize(); open(); tapInSheet("Minimal"); settle(1_000) }) { MainScreen(it) {} }
        fun home() = dev.raven.core.pages.PageInformation.forPage(prefsNow(), PageKeys.HOME)
        settleUntil("Home alone says less") { !home().genres && prefsNow().genres }
        tapInSheet("Fine-tune")
        compose.onAllNodesWithText("Taglines").assertCountEquals(0)
        tapInSheet("Genres")
        settleUntil("genres back on Home alone") { home().genres && !home().overview && prefsNow().overview }
        compose.onNodeWithContentDescription("Back").performClick(); settle(700)
        tapInSheet("Same as every page")
        settleUntil("the same as every page") { prefsNow().pageInformation.isEmpty() }
    }

    @Test fun customizeAtmosphere() = shoot("phone-customize-atmosphere", act = { openCustomize(); tapInSheet("Atmosphere") }) { MainScreen(it) {} }

    /** True black is one of the Colors, as on the TV. */
    @Test fun customizeTrueBlack() {
        shoot("phone-customize-true-black", act = { openCustomize(); tapInSheet("Colors"); tapInSheet("True black") }) { MainScreen(it) {} }
        settleUntil("true black wasn't saved") { prefsNow().trueBlack }
    }

    /** What's changed since the style, by page: Home's rows fold out of one line, each with Undo; Back to Glass asks first. */
    @Test fun customizeChanges() {
        val row = dev.raven.core.rows.MediaRow("home/latest/lib-movies", dev.raven.core.words.Words.plain("Latest movies"), emptyList(), dev.raven.core.rows.RowDisplay())
        val other = row.copy(key = "home/latest/lib-shows", title = dev.raven.core.words.Words.plain("Latest shows"))
        shoot("phone-customize-changes", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.GLASS).copy(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS, tvMenu = dev.raven.core.pages.TvMenuStyle.TOP))
            c.displaySettings.save("user-1", row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP))
            c.displaySettings.save("user-1", other, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.LIGHTNING))
        }, act = {
            openCustomize()
            // The TV's own menu isn't counted here.
            compose.onNodeWithText("Glass (Custom)").assertExists()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-customize-custom.png")
            tapInSheet("3 changes from Glass")
            tapInSheet("Home")
        }) { MainScreen(it) {} }
        compose.onNodeWithText("Undo all 2…").assertExists()
        compose.onNodeWithContentDescription("Undo Latest movies").performClick()
        settleUntil("one row back") { kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }.size == 1 }
        settle(500)
        tapInSheet("Back to Glass…")
        compose.onNodeWithText("Back to Glass").performClick()
        settleUntil("everything back") { prefsNow().mobileHome == dev.raven.core.pages.MobileHome.LARGE_TITLE }
        // The TV's menu is left alone.
        check(prefsNow().tvMenu == dev.raven.core.pages.TvMenuStyle.TOP)
    }

    private fun homeOrder() = kotlinx.coroutines.runBlocking { shot!!.displaySettings.layout("user-1", PageKeys.HOME).first() }.entries

    /** Rows on this page: the first row dragged below the next, a hidden one shown by its eye, both undone in turn. */
    @Test fun customizePageRows() {
        shoot("phone-customize-page-rows-edited", setup = ::customizeHome, act = { openCustomize(); tapInSheet("Order, names, and a look for each") }) { MainScreen(it) {} }
        val before = homeOrder().map { it.id }
        val handle = compose.onNodeWithContentDescription("Move Latest in Shows")
        handle.performTouchInput { down(center); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, height * 0.14f)); advanceEventTime(16) } }
        compose.waitForIdle(); settle(200)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-customize-page-rows-drag.png")
        handle.performTouchInput { up() }
        settleUntil("the row wasn't moved") { homeOrder().map { it.id }.let { it.indexOf(before[0]) == 1 && it[0] == before[1] } }
        compose.onNodeWithContentDescription("Show Latest in Movies").performClick()
        settleUntil("the hidden row wasn't shown") { homeOrder().none { it.hidden } }
        settle(400)
        repeat(2) { compose.onNodeWithText("Undo").performClick(); settle(600) }
        settleUntil("Undo didn't put them back") { homeOrder().let { o -> o.map { it.id } == before && o.any { it.hidden } } }
    }

    /** Home only: its rows, and one of them, outlined in the picture. */
    @Test fun customizeOneRow() {
        shoot("phone-customize-page-only", act = { openCustomize(); inSheet("Order, names, and a look for each") }) { MainScreen(it) {} }
        tapInSheet("Order, names, and a look for each")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-customize-page-rows.png")
        tapInSheet("Latest in Shows")
        tapInSheet("Film strip")
        settle(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-customize-row.png")
        settleUntil("the row's own look") { kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }.singleOrNull()?.display?.style == dev.raven.core.rows.RowStyle.FILM_STRIP }
        check(prefsNow().rowLook == null)
        tapInSheet("Same as every page")
        settleUntil("back to every page's") { kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }.isEmpty() }
    }

    /** A tablet: the sheet down the right side, the page whole beside it with what was chosen under it. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletCustomize() = shoot("tablet-customize", act = { openCustomize(); tapInSheet("Home opens on"); tapInSheet("Artwork rows"); settle(1_500) }) { MainScreen(it) {} }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun customizeSideways() = shoot("phone-customize-sideways", act = ::openCustomize) { MainScreen(it) {} }

    /** A tablet held upright: the large title above, the rows a little larger. */
    @Test @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun tabletHomeUpright() = shoot("tablet-home-upright") { MainScreen(it) {} }

    /** Home in Paper (light: paper, ink and red, its showcase fading to the twin's ink) and Poster board (square pills and badges, Anton titles). */
    @Test fun homePaper() = shoot("phone-home-paper", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER))
    }) { MainScreen(it) {} }

    @Test fun homePosterBoard() = shoot("phone-home-poster-board", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.POSTER_BOARD))
    }) { MainScreen(it) {} }

    /** A show's page in Editorial and Paper: the theme's corners, pills and type over the art. */
    @Test fun seriesEditorial() = shoot("phone-series-editorial", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.EDITORIAL))
    }) { DetailsScreen(it, "series-1", null) }

    /** Details layouts from the design boards, any theme: centred (in Velvet) and Catalogue's facts panel (in Archive). */
    @Test fun seriesCentredVelvet() = shoot("phone-series-centred", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.VELVET, detailsLayout = dev.raven.core.pages.DetailsLayout.CENTRED, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
    }) { DetailsScreen(it, "series-1", null) }
    @Test fun episodeCatalogueArchive() = shoot("phone-episode-catalogue", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.ARCHIVE, detailsLayout = dev.raven.core.pages.DetailsLayout.CATALOGUE, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style))
    }) { DetailsScreen(it, "s1e3", null) }

    /** Drench: the page and its sheets in the show's own colour. */
    @Test fun seriesDrench() = shoot("phone-series-drench", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.DRENCH))
    }) { DetailsScreen(it, "series-1", null) }

    @Test fun seriesPaper() = shoot("phone-series-paper", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER))
    }) { DetailsScreen(it, "series-1", null) }

    /** A show's page: Play its next episode, then its seasons as cards with how far through each is (no episodes). */
    @Test fun details() {
        shoot("phone-series") { DetailsScreen(it, "series-1", null) }
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
        scrollTo("season-cards")
        compose.onAllNodesWithText("Seasons").onFirst().assertExists()
        compose.onAllNodesWithText("3 of 6 watched").onFirst().assertExists()
        check(compose.onAllNodesWithText("Episode title 1", substring = true).fetchSemanticsNodes().isEmpty()) { "no episodes on the show's page" }
    }

    /**
     * Every row style shows an episode not seen yet spoiler-safe: Home's rows, all in one style,
     * "Hide spoilers" on, and no unwatched episode's name anywhere on screen.
     */
    private fun spoilerRow(style: dev.raven.core.rows.RowStyle) {
        val hidden = mutableListOf<String>()
        shoot("phone-spoiler-row-${style.name.lowercase()}", setup = { c ->
            c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(hideSpoilers = true))
            c.server.homeRows().forEach { row ->
                c.displaySettings.save("user-1", row, dev.raven.core.rows.RowDisplay(style))
                hidden += row.items.filter { it.kind == dev.raven.core.model.ItemKind.EPISODE && !it.user.played }.map { it.name }
            }
        }) { MainScreen(it) {} }
        check(hidden.isNotEmpty()) { "the sample Home has no unwatched episode to hide" }
        hidden.distinct().forEach { name ->
            compose.onAllNodes(androidx.compose.ui.test.hasText(name, substring = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test fun spoilerRowPosters() = spoilerRow(dev.raven.core.rows.RowStyle.POSTER)
    @Test fun spoilerRowArtwork() = spoilerRow(dev.raven.core.rows.RowStyle.WIDE)
    @Test fun spoilerRowShowcase() = spoilerRow(dev.raven.core.rows.RowStyle.SHOWCASE)
    @Test fun spoilerRowFullShowcase() = spoilerRow(dev.raven.core.rows.RowStyle.FULL_SHOWCASE)
    @Test fun spoilerRowFilmStrip() = spoilerRow(dev.raven.core.rows.RowStyle.FILM_STRIP)
    @Test fun spoilerRowLightning() = spoilerRow(dev.raven.core.rows.RowStyle.LIGHTNING)
    @Test fun spoilerRowCressida() = spoilerRow(dev.raven.core.rows.RowStyle.CRESSIDA)

    @Test fun movie() = shoot("phone-movie") { DetailsScreen(it, "m1", null) }

    /** A season's page: "The Night Reel ›", the season's name, its episode count, Play its next episode. */
    @Test fun season() {
        shoot("phone-season", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }) { DetailsScreen(it, "series-1", "season-2") }
        compose.onAllNodesWithText("Season 2").onFirst().assertExists()
        compose.onAllNodesWithText("6 episodes", substring = true).onFirst().assertExists()
        compose.onNode(androidx.compose.ui.test.hasText("The Night Reel") and androidx.compose.ui.test.hasClickAction()).assertExists()
        scrollTo("seasons")
        compose.onAllNodesWithText("Episodes").onFirst().assertExists()
    }

    /** Display → Details pages → Show pages: the show's page arranged each way. */
    private fun showLayout(name: String, layout: dev.raven.core.pages.ShowLayout, act: () -> Unit = {}) =
        shoot("phone-series-$name", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(showLayout = layout, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }, act = act) { DetailsScreen(it, "series-1", null) }

    @Test fun seriesCinematic() {
        showLayout("cinematic", dev.raven.core.pages.ShowLayout.CINEMATIC)
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
    }

    /** Poster and tabs: the poster and its facts beside the title, the rows one at a time under tabs. */
    @Test fun seriesPosterTabs() {
        showLayout("poster-tabs", dev.raven.core.pages.ShowLayout.POSTER)
        compose.onAllNodesWithText("SEASONS").onFirst().assertExists()
        scrollTo("tabs")
        compose.onNode(androidx.compose.ui.test.hasText("Seasons") and androidx.compose.ui.test.hasClickAction()).assertExists()
    }

    /** Magazine: the artwork framed, the title large and the show's numbers in a row. */
    @Test fun seriesMagazine() {
        showLayout("magazine", dev.raven.core.pages.ShowLayout.MAGAZINE)
        compose.onAllNodesWithText("Seasons").onFirst().assertExists()
        compose.onAllNodesWithText("Episodes").onFirst().assertExists()
    }

    /** Display → Details pages → Season pages: the season's page arranged each way, scrolled to its episodes. */
    private fun seasonLayout(name: String, layout: dev.raven.core.pages.SeasonLayout, key: String, tablet: Boolean = false) =
        shoot((if (tablet) "tablet" else "phone") + "-season-$name", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(seasonLayout = layout, detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }, act = { scrollTo(key) }) {
            DetailsScreen(it, "series-1", "season-2")
        }

    /** List with preview: Play's episode large (with Episode details), the rest as short lines. */
    @Test fun seasonListPreview() {
        seasonLayout("list-preview", dev.raven.core.pages.SeasonLayout.LIST, "episode-preview")
        compose.onAllNodesWithText("Episode details").onFirst().assertExists()
    }

    /** Timeline: the seasons as one bar, the episodes as large pictures in a row. */
    @Test fun seasonTimeline() {
        seasonLayout("timeline", dev.raven.core.pages.SeasonLayout.TIMELINE, "episode-strip")
        compose.onAllNodesWithText("Something flickers in booth 4.").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Play")).onFirst().assertExists()
    }

    @Test fun seasonGrid() {
        seasonLayout("grid", dev.raven.core.pages.SeasonLayout.GRID, "season-poster")
        compose.onAllNodesWithText("Episode title 1", substring = true).onFirst().assertExists()
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletSeasonGrid() = seasonLayout("grid", dev.raven.core.pages.SeasonLayout.GRID, "season-poster", tablet = true)

    /** A tablet's details page: the picture, title and actions on the left, the season's episodes beside them. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletEpisode() {
        shoot("tablet-episode") { DetailsScreen(it, "s1e2", null) }
        compose.onAllNodesWithText("This one").onFirst().assertExists()
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletMovie() = shoot("tablet-movie") { DetailsScreen(it, "m1", null) }

    /** A tablet's Settings: the sections on the left, the chosen one beside them. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletSettings() = shoot("tablet-settings") { SettingsTab(it, onSignedOut = {}) }

    /** What the details page shows while it loads. */
    @Test fun detailsLoading() = shoot("phone-details-loading") { dev.raven.mobile.ui.DetailsPlaceholder() }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletDetailsLoading() = shoot("tablet-details-loading") { dev.raven.mobile.ui.DetailsPlaceholder() }

    @Test fun playlistLoading() = shoot("phone-playlist-loading") { dev.raven.mobile.ui.ListPlaceholder() }

    /** An episode's page: where it belongs (show › season), its own name, and the rest of its season. */
    /**
     * An episode entered from Will's group: its own Watched and, beside it, the group's mark
     * ("Not watched · Group · Will"), which marks it in the group's record only; the episode list
     * shows the group's marks too; "Group page" beside the pill opens the group's page.
     */
    @Test fun episodeFromAGroup() {
        lateinit var server: dev.raven.testing.FakeServer
        shoot("phone-episode-group", setup = { c ->
            server = c.server as dev.raven.testing.FakeServer
            server.partnerInfo = server.partnerInfo.copy(groups = server.partnerInfo.groups.map { if (it.id == "g1") it.copy(ownRecord = setOf("s1e1")) else it })
            c.refreshCompanionForTests()
        }) { DetailsScreen(it, "s1e2", null, group = "g1") }
        compose.onAllNodesWithText("Watching with Will", substring = true).onFirst().assertExists()
        // Beside the pill, the group's page.
        compose.onAllNodesWithText("Group page").onFirst().assertExists()
        org.junit.Assert.assertTrue("only the group it was entered from", compose.onAllNodesWithText("Frank", substring = true).fetchSemanticsNodes().isEmpty())
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Not watched · Group · Will")).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        org.junit.Assert.assertTrue(server.groupMarks.toString(), "[g1] [s1e2]" in server.groupMarks)
        // Down the page, the episodes the group has carry its mark.
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasContentDescription("Watched · Group · Will"))
    }

    /** The server refuses Watched: the page says why, and the tick stays as the server has it (never a mark that didn't happen). */
    @Test fun watchedRefusedSaysWhy() {
        shoot("phone-watched-refused", setup = { c -> (c.server as dev.raven.testing.FakeServer).setPlayedRefusal = "the server said 403 Forbidden" }) { DetailsScreen(it, "m2", null) }
        // The round Watched button shows its check alone and says its name to screen readers.
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Watched") and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Could not mark it as watched: the server said 403 Forbidden").onFirst().assertExists()
    }

    @Test fun episode() {
        shoot("phone-episode") { DetailsScreen(it, "s1e2", null) }
        scrollTo("seasons")
        compose.onAllNodesWithText("In this season").onFirst().assertExists()
    }

    /**
     * Steps the clock until [cond] holds (lists that load on other threads, slow on a cold test
     * process), giving real time too: about 20 s at most; fails saying [what].
     */
    private fun settleUntil(what: String, cond: () -> Boolean) {
        repeat(100) { if (cond()) return; Thread.sleep(150); settle(100) }
        check(cond()) { what }
    }

    /**
     * Moves the test clock on [ms] in steps of 100 ms, giving work on real threads (settings being
     * saved, the fake server answering) a moment between steps, so a check after it never races that
     * work. Use it for every wait; a bare `advanceTimeBy` made checks flaky on slower machines.
     */
    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(100L, left)
            compose.mainClock.advanceTimeBy(step)
            Thread.sleep(5)
            compose.waitForIdle()
            left -= step
        }
    }

    private fun scrollTo(key: String) = compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey(key)

    /** A show's page with every part on: airing and the next new episode, network and creators, how far through it. */
    @Test fun seriesParts() {
        shoot("phone-series-parts") { DetailsScreen(it, "series-1", null) }
        compose.onAllNodesWithText("Continuing · Sundays 21:00").onFirst().assertExists()
        compose.onAllNodesWithText("Next: S3:E7 · Fri 4 Jan").onFirst().assertExists()
        compose.onAllNodesWithText("Raven Pictures · Created by Lena Frame").onFirst().assertExists()
        compose.onAllNodesWithText("10 of 19 watched", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Ends", substring = true).onFirst().assertExists()
    }

    /** Minimal: none of the parts. */
    @Test fun seriesMinimal() {
        shoot("phone-series-minimal", setup = { c ->
            c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsOff = dev.raven.core.details.DetailsPreset.MINIMAL.off))
        }) { DetailsScreen(it, "series-1", null) }
        listOf("Continuing", "Created by", "watched", "left", "Ends").forEach { gone ->
            check(compose.onAllNodesWithText(gone, substring = true).fetchSemanticsNodes().isEmpty()) { "Minimal still shows \"$gone\"" }
        }
    }

    /** Spoilers hidden: the show's cast is only who's been met. */
    @Test fun seriesCastSoFar() {
        shoot("phone-series-cast-so-far", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true)) }) { DetailsScreen(it, "series-1", null) }
        scrollTo("cast")
        compose.onAllNodesWithText("Cast so far").onFirst().assertExists()
        check(compose.onAllNodesWithText("Sam Reel").fetchSemanticsNodes().isEmpty()) { "someone not met yet is listed" }
    }

    /** A season's page: its facts, the special that aired before it, air dates and ratings. */
    @Test fun seasonParts() {
        shoot("phone-season-parts", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = dev.raven.core.details.DetailsLook.CLASSIC.style)) }) { DetailsScreen(it, "series-1", "season-2") }
        compose.onAllNodesWithText("2021 · 6 episodes · 4h 30m", substring = true).onFirst().assertExists()
        scrollTo("ep-s0e1")
        compose.onAllNodesWithText("Special · The Lost Reel").onFirst().assertExists()
        compose.onAllNodesWithText("Aired", substring = true).onFirst().assertExists()
    }

    /** An episode's page: previous and next, credits, the file, chapters and who's in it. */
    @Test fun episodeParts() {
        shoot("phone-episode-parts") { DetailsScreen(it, "s1e2", null) }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Previous episode: S1:E1")).onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Next episode: S1:E3")).onFirst().assertExists()
        compose.onAllNodesWithText("Directed by Ana Bell · Written by Lena Frame").onFirst().assertExists()
        compose.onAllNodesWithText("4K · HDR10 · HEVC 10-bit · 23.976 fps").onFirst().assertExists()
        scrollTo("chapters")
        compose.onAllNodesWithText("Chapters").onFirst().assertExists()
        scrollTo("cast")
        compose.onAllNodesWithText("In this episode").onFirst().assertExists()
    }

    /** A details page in [style] (core `details/DetailsLooks`, the TV's looks at phone sizes). */
    private fun lookShot(name: String, style: dev.raven.core.details.DetailsStyle, id: String = "m1", season: String? = null, act: () -> Unit = {}) =
        shoot(name, setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(detailsStyle = style)) }, act = act) { DetailsScreen(it, id, season) }

    /** Drenched poster (the default): the poster glowing over the title's colour, Resume bright across the page with the time left. */
    @Test fun detailsLookPoster() {
        lookShot("phone-details-look-poster", dev.raven.core.details.DetailsLook.POSTER.style)
        compose.onAllNodesWithText("Resume").onFirst().assertExists()
        compose.onAllNodesWithText("left", substring = true).onFirst().assertExists()
    }
    @Test fun detailsLookMoments() = lookShot("phone-details-look-moments", dev.raven.core.details.DetailsLook.MOMENTS.style)
    @Test fun detailsLookCredits() = lookShot("phone-details-look-credits", dev.raven.core.details.DetailsLook.CREDITS.style)
    /** Steady, a TV frame: the phone draws its top as Artwork, with the bold title. */
    @Test fun detailsLookSteady() = lookShot("phone-details-look-steady", dev.raven.core.details.DetailsLook.STEADY.style)
    /** Side panel, for a TV's width: the phone draws it as Artwork too. */
    @Test fun detailsLookSidePanel() = lookShot("phone-details-look-side-panel", dev.raven.core.details.DetailsLook.SIDE_PANEL.style)
    @Test fun detailsLookFullFrame() = lookShot("phone-details-look-full-frame", dev.raven.core.details.DetailsLook.FULL_FRAME.style)
    @Test fun detailsLookNotStarted() = lookShot("phone-details-look-poster-new", dev.raven.core.details.DetailsLook.POSTER.style, id = "m2")
    @Test fun detailsLookShow() {
        lookShot("phone-details-look-show", dev.raven.core.details.DetailsLook.POSTER.style, id = "series-1")
        compose.onAllNodesWithText("Play S2:E4").onFirst().assertExists()
    }
    @Test fun detailsLookEpisode() {
        lookShot("phone-details-look-episode", dev.raven.core.details.DetailsLook.MOMENTS.style, id = "s1e2")
        compose.onNode(androidx.compose.ui.test.hasText("The Night Reel") and androidx.compose.ui.test.hasClickAction()).assertExists()
        // The name starts where the words under it do, both arrows after it.
        fun box(m: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(m).onFirst().fetchSemanticsNode().boundsInRoot
        val title = box(androidx.compose.ui.test.hasText("Episode title 2", ignoreCase = true))
        val previous = box(androidx.compose.ui.test.hasContentDescription("Previous episode: S1:E1"))
        val next = box(androidx.compose.ui.test.hasContentDescription("Next episode: S1:E3"))
        check(kotlin.math.abs(title.left - box(androidx.compose.ui.test.hasText("Directed by", substring = true)).left) < 3f) { "the title starts at ${title.left}" }
        check(title.right < previous.left && previous.right < next.left) { "title to ${title.right}, previous from ${previous.left}, next from ${next.left}" }
    }
    /** A season's page in the look: the show a link above the season's name, Play its first unwatched. */
    @Test fun detailsLookSeason() {
        lookShot("phone-details-look-season", dev.raven.core.details.DetailsLook.POSTER.style, id = "series-1", season = "season-2")
        compose.onAllNodesWithText("Season 2").onFirst().assertExists()
        compose.onNode(androidx.compose.ui.test.hasText("The Night Reel") and androidx.compose.ui.test.hasClickAction()).assertExists()
    }
    /** A season in a look is episodes first: the seasons bar, then the episodes large in a row, the next one larger. */
    @Test fun detailsLookSeasonEpisodes() {
        lookShot("phone-details-look-season-episodes", dev.raven.core.details.DetailsLook.POSTER.style, id = "series-1", season = "season-2", act = { scrollTo("seasons") })
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Season 3")).onFirst().assertExists()
        scrollTo("episode-strip")
        compose.onAllNodesWithText("Next episode", substring = true).onFirst().assertExists()
        // The show's own download rule sits with the season's downloads.
        scrollTo("download-as-you-watch")
        compose.onAllNodesWithText("Download as you watch").onFirst().assertExists()
    }
    /** The look's touches under the buttons: the cast as faces and the chapters on a strip of film. */
    @Test fun detailsLookTouches() = lookShot(
        "phone-details-look-touches",
        dev.raven.core.details.DetailsLook.MOMENTS.style.copy(touches = setOf(dev.raven.core.details.DetailsTouch.FACES, dev.raven.core.details.DetailsTouch.FILMSTRIP)),
        act = { scrollTo("chapters") },
    )
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletDetailsLook() = lookShot("tablet-details-look-poster", dev.raven.core.details.DetailsLook.POSTER.style)

    private fun openTitleCustomize() {
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle(); settle(1_000)
        compose.onAllNodesWithText("Customize this page").onFirst().performScrollTo().performClick()
        compose.waitForIdle(); settle(1_000); compose.waitForIdle()
    }

    /** A film page's More → Customize this page: the page itself small, its look changed at a tap; Undo brings it back, though the look rearranged the page. */
    @Test fun customizeTitlePage() {
        shoot("phone-customize-title", act = { openTitleCustomize(); tapInSheet("Moments"); settle(1_500) }) { DetailsScreen(it, "m1", null) }
        settleUntil("Moments wasn't saved") { prefsNow().detailsStyle == dev.raven.core.details.DetailsLook.MOMENTS.style }
        compose.onNodeWithText("Every film, show, season and episode page").assertExists()
        tapInSheet("Minimal")
        settleUntil("Minimal wasn't saved") { prefsNow().detailsOff == dev.raven.core.details.DetailsPreset.MINIMAL.off }
        repeat(2) { compose.onNodeWithText("Undo").performClick(); settle(600) }
        settleUntil("Undo didn't bring both back") { prefsNow().let { it.detailsStyle == DisplayPrefs().detailsStyle && it.detailsOff == DisplayPrefs().detailsOff } }
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle(); settle(800)
        compose.onNodeWithContentDescription("More").assertExists()
    }

    /** Its Fine-tune on a season's page: the look's parts, then the season's own parts before the others'. */
    @Test fun customizeTitleFine() {
        shoot("phone-customize-title-fine", act = { openTitleCustomize(); tapInSheet("Fine-tune") }) { DetailsScreen(it, "series-1", "season-2") }
        listOf("Top of the page", "Play button").forEach { compose.onAllNodesWithText(it).onFirst().assertExists() }
        tapInSheet("Air dates")
        settleUntil("the part wasn't turned off") { dev.raven.core.details.DetailsPart.AIR_DATES in prefsNow().detailsOff }
        tapInSheet("Facts, on every page")
        compose.onAllNodesWithText("Critic rating").onFirst().assertExists()
    }

    @androidx.compose.runtime.Composable
    private fun DisplayAndTitles(actions: AppActions) = androidx.navigation.compose.NavHost(actions.nav as androidx.navigation.NavHostController, dev.raven.mobile.ui.MainRoute) {
        composable<dev.raven.mobile.ui.MainRoute> { SettingsPageScreen(actions, SettingsPage.DISPLAY) }
        composable<dev.raven.mobile.ui.DetailsRoute> { DetailsScreen(actions, it.toRoute<dev.raven.mobile.ui.DetailsRoute>().itemId, null) }
    }

    /** Settings → Display → Film, show and episode pages: the newest film's page opens with Customize over it. */
    @Test fun customizeTitleFromSettings() {
        shoot("phone-customize-title-settings", act = {
            compose.onNodeWithText("Film, show and episode pages").performScrollTo().performClick()
            settleUntil("Customize didn't open on a film") { compose.onAllNodesWithText("Every film, show, season and episode page").fetchSemanticsNodes().isNotEmpty() }
            settle(1_000)
        }) { DisplayAndTitles(it) }
    }

    /** With every film and show locked on this device, none is opened: Customize is asked for over Home. */
    @Test fun customizeTitleAllLocked() {
        shoot("phone-customize-title-locked", setup = { c -> c.profiles.setTitleLock(dev.raven.core.family.TitleLockSettings(aboveAge = 1)) }, act = {
            compose.onNodeWithText("Film, show and episode pages").performScrollTo().performClick()
            settleUntil("Home wasn't asked for Customize") { dev.raven.mobile.ui.CustomizeAsk.place.value == dev.raven.mobile.ui.CustomizePlace.TITLE }
        }) { DisplayAndTitles(it) }
        check(dev.raven.mobile.ui.CustomizeAsk.title.value == null) { "a locked title was opened" }
    }

    /** Easy mode's More has no Customize. */
    @Test fun customizeTitleNotInEasyMode() {
        shoot("phone-easy-more", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(easyMode = true)) }, act = {
            compose.onNodeWithContentDescription("More").performClick(); compose.waitForIdle(); settle(1_000)
        }) { DetailsScreen(it, "m1", null) }
        compose.onAllNodesWithText("Customize this page").assertCountEquals(0)
    }

    /** A film's More, grouped under its headings (core `MoreMenu`): the poster and facts at its head, each group on its own panel. */
    @Test fun detailsMoreGrouped() {
        val fake = FakeServer()
        shoot("phone-details-more-grouped", wholeScreen = true, act = {
            // The trailer is one of More's choices, not a button beside Play.
            check(compose.onAllNodesWithText("Trailer").fetchSemanticsNodes().isEmpty()) { "no Trailer button beside Play" }
            compose.onNodeWithContentDescription("More").performClick()
            compose.waitForIdle()
            settle(1_000)
            compose.onAllNodesWithText("Trailer").onFirst().assertExists()
        }, server = object : dev.raven.core.MediaServer by fake {
            override suspend fun getItem(id: String) = fake.getItem(id).let {
                if (id == "m1") it.copy(remoteTrailers = listOf(dev.raven.core.model.RemoteTrailer("https://example.com/trailer"))) else it
            }
        }) { DetailsScreen(it, "m1", null) }
        listOf("SAVE AND SHARE", "LOOK AND SOUND", "FIND MORE").forEach { compose.onAllNodesWithText(it).onFirst().assertExists() }
    }

    /** An episode's More: Go to show and Go to season. */
    @Test fun episodeMore() {
        shoot("phone-episode-actions") { DetailsScreen(it, "s1e2", null) }
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        settle(1_000)
        compose.onAllNodesWithText("Go to show").onFirst().assertExists()
        compose.onAllNodesWithText("Go to season").onFirst().assertExists()
    }

    /** The details page's More: everything the action row leaves out. */
    @Test fun detailsMore() {
        shoot("phone-movie-actions") { DetailsScreen(it, "m1", null) }
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        settle(1_000)
        compose.onAllNodesWithText("How it plays").onFirst().assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-details-more.png")
    }

    /**
     * A part watched in a watch group (the page's pill on Group): a Chat pill beside Audio and
     * Subtitles (On: the user's setting), opening Off, On, that group's older thread to replay (with
     * its heart) and New thread, open to anyone in the group.
     */
    @Test fun detailsChatChoice() {
        shoot("phone-details-chat-line", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf("notes", "threads")
            c.refreshCompanionForTests()
        }) { DetailsScreen(it, "s1e2", null, group = "g1") }
        compose.onAllNodesWithText("Chat").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        settle(1_000)
        compose.onAllNodesWithText("New thread").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/phone-details-chat-choice.png")
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("/", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Replay", substring = true).onFirst().assertExists()
        dev.raven.android.playback.ChatChoices.choose("s1e2", dev.raven.core.companion.ChatPick.On)
    }

    /**
     * Individual chat (`solothreads`): the Chat choice lists the user's own Individual chats (the
     * check; ⋮ for Share…, Stop sharing, Delete) and Will's chat shared with them, to replay; Share…
     * lists their groups and people.
     */
    @Test fun detailsIndividualChats() {
        lateinit var fake: FakeServer
        shoot("phone-details-individual-chats", setup = { c ->
            fake = c.server as FakeServer
            fake.companionFeatures += listOf("notes", "threads", "solothreads")
            c.refreshCompanionForTests()
        }) { DetailsScreen(it, "s1e2", null) }
        compose.onAllNodes(androidx.compose.ui.test.hasText("Chat") and androidx.compose.ui.test.hasClickAction()).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        settle(1_000)
        compose.onAllNodesWithText("Individual").onFirst().assertExists()
        compose.onAllNodesWithText("Will · ", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Shared with Will", substring = true).onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).onFirst().captureRoboImage("build/outputs/roborazzi/phone-details-individual-chat-list.png")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Chat choices"))[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodesWithText("Share…").onFirst().assertExists()
        compose.onAllNodesWithText("Delete").onFirst().assertExists()
        compose.onAllNodes(androidx.compose.ui.test.isDialog()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/phone-details-individual-chat-choices.png")
        // Stop sharing: the one share, gone at once.
        compose.onAllNodesWithText("Stop sharing").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodesWithText("Stop").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.waitForIdle()
        settle(500)
        check(fake.soloShares["solo-old"].orEmpty().isEmpty()) { "no longer shared: ${fake.soloShares}" }
        dev.raven.android.playback.ChatChoices.choose("s1e2", dev.raven.core.companion.ChatPick.On)
    }

    /** Share…'s choices (drawn inline: a dialog with a text field never idles under Robolectric): Will's group shared already, Tommy picked. */
    @Test fun shareChatForm() = shoot("phone-share-chat") { _ ->
        Box(Modifier.fillMaxSize().background(Color(0xFF1B1B22)).padding(24.dp)) {
            dev.raven.mobile.ui.ShareChatForm(
                dev.raven.core.companion.ShareChoices(
                    listOf(dev.raven.core.companion.NoteGroup("g1", "Will"), dev.raven.core.companion.NoteGroup("g2", "Frank, Tommy & Jane")),
                    listOf(dev.raven.core.companion.SharePerson("user-2", "Will"), dev.raven.core.companion.SharePerson("user-5", "Tommy")),
                ),
                already = setOf("g1"), groups = emptySet(), people = setOf("user-5"), typed = "",
                onGroup = {}, onPerson = {}, onTyped = {},
            )
        }
    }

    @Test fun search() = shoot("phone-search") { SearchScreen(it, initialQuery = "re", autoFocus = false) }

    @Test
    fun downloads() = shoot("phone-downloads", sampleDownloads()) { DownloadsScreen(it) }

    private fun sampleDownloads(): DownloadsData {
        val server = FakeServer()
        fun record(item: MediaItem, quality: DownloadQuality, state: DownloadState, bytes: Long, total: Long, error: String? = null) =
            DownloadRecord(item.id, server.serverUrl, server.userId, item, quality, state = state, bytesDownloaded = bytes, totalBytes = total, error = error?.let(dev.raven.core.words.Words::plain), createdAtMs = bytes)
        val runtime = 42 * 60_000L
        fun episode(n: Int, watched: Boolean = false, positionMs: Long = 0) = MediaItem(
            "s1e$n", "Episode title $n", ItemKind.EPISODE, seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, runtimeMs = runtime,
            user = UserState(played = watched, positionMs = positionMs),
        )
        return DownloadsData(
            records = listOf(
                record(episode(4), DownloadQuality.MEDIUM, DownloadState.DOWNLOADING, 412_000_000, 1_310_000_000),
                record(episode(5), DownloadQuality.MEDIUM, DownloadState.FAILED, 0, 1_310_000_000, "Your account is not allowed to download from this server"),
                record(MediaItem("m1", "Raven", ItemKind.MOVIE, runtimeMs = 7_000_000), DownloadQuality.ORIGINAL, DownloadState.COMPLETED, 6_400_000_000, 6_400_000_000),
                record(episode(1, watched = true), DownloadQuality.LOW, DownloadState.COMPLETED, 480_000_000, 480_000_000),
                record(episode(2, positionMs = 754_000).let { it }, DownloadQuality.LOW, DownloadState.COMPLETED, 470_000_000, 470_000_000).copy(pendingSync = true),
            ),
        )
    }

    /** The Downloads tab with "Shows you are watching" on: a show set by hand, what's followed (a playlist, a group's title), what needs room. */
    @Test
    fun downloadsKept() = shoot("phone-downloads-kept", keptDownloads(), setup = ::followSamples) { DownloadsScreen(it) }

    /** "Shows you are watching": how many episodes and how much room, each a line; another number is saved at once. */
    @Test
    fun downloadsOptions() {
        var app: AppContainer? = null
        shoot("phone-downloads-options", keptDownloads(), wholeScreen = true, setup = { c -> app = c; followSamples(c) }, act = {
            compose.onAllNodesWithText("Options", substring = true).onFirst().performClick(); settle(800)
            compose.onAllNodesWithText("Episodes kept").onLast().performClick(); settle(800)
            compose.onAllNodesWithText("5").onLast().performClick(); settle(800)
            check(kotlinx.coroutines.runBlocking { app!!.downloads.settings.first() }.followCount == 5) { "saved" }
        }) { DownloadsScreen(it) }
    }

    /** Further down the same page: what's here, grouped, each saying why. */
    @Test
    fun downloadsHere() = shoot("phone-downloads-here", keptDownloads(), setup = ::followSamples, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Default quality"))
        compose.waitForIdle()
        settle(300)
    }) { DownloadsScreen(it) }

    private val fakeEpisode = { s: Int, n: Int -> MediaItem("s${s}e$n", "Episode title $n", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = s, indexNumber = n, runtimeMs = 2_700_000) }
    private val harbour = { n: Int -> MediaItem("ph$n", "Harbour $n", ItemKind.EPISODE, seriesId = "series-2", seriesName = "Paper Moon Harbour", seasonNumber = 1, indexNumber = n, runtimeMs = 3_000_000) }
    private val reelFilm = MediaItem("m7", "Silver Screen", ItemKind.MOVIE, runtimeMs = 7_200_000)

    private fun keptDownloads(): DownloadsData {
        val server = FakeServer()
        fun rec(item: MediaItem, kept: String?, bytes: Long, group: String? = null, trip: String? = null) =
            DownloadRecord(item.id, server.serverUrl, server.userId, item, DownloadQuality.LOW, state = DownloadState.COMPLETED, bytesDownloaded = bytes, totalBytes = bytes,
                createdAtMs = bytes, auto = kept != null, keptFor = kept, watchGroupId = group, tripId = trip)
        return DownloadsData(
            records = listOf(
                rec(fakeEpisode(2, 1), "show:series-1", 470_000_000),
                rec(fakeEpisode(2, 2), "show:series-1", 465_000_000),
                rec(harbour(3), "show:series-2", 520_000_000),
                rec(harbour(4), "group:g1:series-2", 515_000_000, group = "g1"),
                rec(reelFilm, "playlist:pl1", 1_300_000_000),
                rec(MediaItem("m1", "Raven", ItemKind.MOVIE, runtimeMs = 7_000_000), null, 6_400_000_000).copy(quality = DownloadQuality.ORIGINAL),
            ),
            settings = dev.raven.core.downloads.DownloadSettings(follow = true, followOffered = true, keepLimitBytes = 5_000_000_000),
            rules = listOf(dev.raven.core.downloads.SmartRule(server.serverUrl!!, server.userId!!, "series-1", "The Night Reel", keep = 2, quality = DownloadQuality.LOW)),
        )
    }

    private suspend fun followSamples(c: dev.raven.android.AppContainer) {
        val low = DownloadQuality.LOW
        c.downloads.followed = { _, _ ->
            listOf(
                dev.raven.core.downloads.KeepSource("show:series-2", dev.raven.core.downloads.KeepKind.SHOW, "Paper Moon Harbour", listOf(harbour(3)), low, false),
                dev.raven.core.downloads.KeepSource("group:g1:series-2", dev.raven.core.downloads.KeepKind.GROUP, "Paper Moon Harbour · Group · Sam", listOf(harbour(4), harbour(5), harbour(6)), low, false, groupId = "g1"),
                dev.raven.core.downloads.KeepSource("playlist:pl1", dev.raven.core.downloads.KeepKind.PLAYLIST, "Road trip", listOf(reelFilm), low, false, playlistId = "pl1"),
            )
        }
    }

    /** The player's overlays over a still: seek feedback, scrubbing preview and Up Next. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun playerOverlays() = shoot("phone-player-overlays") { actions ->
        val server = actions.server
        val next = MediaItem("s2e5", "Episode title 5", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 5)
        val info = TrickplayInfo(320, 180, 2, 2, 4, 10_000)
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            GestureFeedbackView(GestureFeedback.Seek(-20_000))
            TrickplayPreview(server, "s2e4", info, positionMs = 21_000, x = 900f, barTop = 1000f)
            UpNextCard(next, server, seconds = 10, onPlay = {}, onHide = {})
        }
    }

    /** The same overlays in Poster board under the player's dark wrapper: square pills and panels over the picture. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun playerOverlaysPosterBoard() = shoot("phone-player-overlays-poster-board", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.POSTER_BOARD))
    }) { actions ->
        val server = actions.server
        val next = MediaItem("s2e5", "Episode title 5", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 5)
        val info = TrickplayInfo(320, 180, 2, 2, 4, 10_000)
        dev.raven.mobile.ui.AlwaysDark {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AsyncImage(server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                GestureFeedbackView(GestureFeedback.Seek(-20_000))
                TrickplayPreview(server, "s2e4", info, positionMs = 21_000, x = 900f, barTop = 1000f)
                UpNextCard(next, server, seconds = 10, onPlay = {}, onHide = {})
            }
        }
    }

    /** A trip's plan: dates, the devices carrying it with what each comes to, and what to pack. */
    @Test
    fun tripPlan() = shoot("phone-trip-plan", setup = { c -> c.trips.register(); c.trips.save(sampleTrip(c)) }) { actions ->
        dev.raven.mobile.ui.TripScreen(actions, "lake")
    }

    @Test
    fun tripsList() = shoot("phone-trips", setup = { c -> c.trips.register(); c.trips.save(sampleTrip(c)) }) { actions ->
        dev.raven.mobile.ui.TripsScreen(actions)
    }

    private fun sampleTrip(c: dev.raven.android.AppContainer): dev.raven.core.downloads.Trip {
        val day = dev.raven.core.downloads.TripPlanner.DAY_MS
        val leave = 1_900_000_000_000L - 1_900_000_000_000L % day
        val here = c.trips.here!!
        return dev.raven.core.downloads.Trip(
            "lake", "Lake house", leave, leave + 7 * day,
            devices = listOf(dev.raven.core.downloads.TripDevice(here.deviceId, here.name, roomBytes = 16_000_000_000)),
            picks = listOf(
                dev.raven.core.downloads.TripPick("series-1", dev.raven.core.downloads.PickKind.SHOW, "The Night Reel", episodes = 6, runtimeMs = 45 * 60_000, bitrate = 12_000_000, seriesId = "series-1", suggested = true),
                dev.raven.core.downloads.TripPick("m1", dev.raven.core.downloads.PickKind.TITLE, "Silver Screen", runtimeMs = 128 * 60_000, bitrate = 24_000_000, suggested = true),
                dev.raven.core.downloads.TripPick("m2", dev.raven.core.downloads.PickKind.TITLE, "Paper Moon Harbour", runtimeMs = 104 * 60_000),
            ),
            hoursPerDay = 1.5,
        )
    }

    /** It kept buffering: "Lower the quality" in the corner, with ✕ to put it aside. */
    @Test
    fun playerLowerQuality() = shoot("phone-player-lower-quality") { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(actions.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            LowerQualityPrompt(6_000_000, onLower = {}, onDismiss = {})
        }
    }

    /** Before any stall: the file's peaks outrun this phone's network. */
    @Test
    fun playerLowerQualityNetwork() = shoot("phone-player-lower-quality-network") { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(actions.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            LowerQualityPrompt(54_000_000, onLower = {}, onDismiss = {}, headline = dev.raven.core.playback.NetworkShortfall(130_000_000, 10, 94_000_000).short.text())
        }
    }

    /** A file players can't skip through: "Repackage on the server" in the corner, with ✕ to put it aside. */
    @Test
    fun playerRepackage() = shoot("phone-player-repackage") { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(actions.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            RepackagePrompt(true, onRepackage = {}, onDismiss = {})
        }
    }

    /** "Play on…" from a details page: the user's TVs, the playing one first. */
    @Test
    fun playOnDialog() = shoot("phone-play-on") { actions ->
        dev.raven.mobile.ui.PlayOnDialog(actions, MediaItem("m2", "Silver Screen", ItemKind.MOVIE), 0, onDismiss = {})
    }

    /** Something playing on the TV while browsing: the bar above the navigation pill. */
    @Test
    fun playingElsewhere() = shoot("phone-playing-elsewhere", act = {
        // The bar appears once the TV's session has been read.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Living room TV", substring = true).fetchSemanticsNodes().isNotEmpty() }
        settle(300)
    }) { actions ->
        Box(Modifier.fillMaxSize()) {
            dev.raven.mobile.ui.PlayingElsewhereBar(actions, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(12.dp))
        }
    }

    /** The next film in a collection: offered at the credits, no countdown. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun nextInCollection() = shoot("phone-next-in-collection") { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            UpNextCard(MediaItem("m3", "Gate Weave", ItemKind.MOVIE, productionYear = 2024), actions.server, seconds = null, onPlay = {}, onHide = {})
        }
    }

    /** Skipped to the scene after the credits, with the way back. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun creditScene() = shoot("phone-credit-scene") { actions ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(actions.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            CreditSceneBanner(dev.raven.core.playback.CreditSkipper.Action.Skip(450_000, 360_000, afterCredits = true), onAct = {}, onDone = {})
        }
    }

    /** "Still watching?" after episodes played on with nothing pressed. */
    @Test
    fun stillWatching() = shoot("phone-still-watching") { actions ->
        dev.raven.mobile.ui.StillWatchingPrompt(
            MediaItem("s2e6", "Episode title 6", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 6),
            dev.raven.core.playback.StillWatching.Rewind(dev.raven.core.playback.StillWatching.Spot("s2e4", 1_410_000, 0, false), listOf("s2e5")),
            {}, {}, {}, {},
        )
    }

    /** Upmix and the speakers of the output in use. */
    @Test fun speakers() = shoot("phone-speakers") { _ ->
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            dev.raven.mobile.ui.SpeakersSettings(
                dev.raven.core.playback.PlaybackSettings(
                    upmixStereo = true,
                    speakerLayouts = mapOf("HDMI:DENON-AVR" to dev.raven.core.playback.SpeakerLayout.FIVE_ONE, "HDMI:Living room soundbar" to dev.raven.core.playback.SpeakerLayout.THREE_ONE),
                ),
                dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.HDMI, "DENON-AVR", 8),
            ) {}
        }
    }

    /** The watch diary. */
    private fun nightState(): dev.raven.android.nights.NightState {
        return dev.raven.android.nights.NightState(
            people = listOf(dev.raven.core.nights.NightPerson("user-1", "Joe", dev.raven.core.nights.NightPerson.Kind.HERE), dev.raven.core.nights.NightPerson("user-2", "Will", dev.raven.core.nights.NightPerson.Kind.HERE), dev.raven.core.nights.NightPerson("user-5", "Tommy", dev.raven.core.nights.NightPerson.Kind.HERE)),
            here = setOf("user-1", "user-2"),
        )
    }

    /** Tonight: who's here, how long, the mood, Deal. */
    @Test fun movieNight() = shoot("phone-movie-night", setup = { c -> c.movieNights.showForTests(nightState()) }) { actions ->
        dev.raven.mobile.ui.MovieNightScreen(actions)
    }

    /** Browse more on Tonight's picks, on a film: why it's here, its backdrop, facts and description, then Play, Details and Next. */
    @Test fun browseMore() = shoot("phone-browse-more", setup = { c ->
        val film = c.server.getItem("m1")
        val pick = dev.raven.core.nights.Pick(listOf(film), dev.raven.core.words.words("nights_why_because", "Interstellar"))
        c.discover.showForTests(dev.raven.android.discover.DiscoverModel.State(picks = listOf(pick), shown = mapOf(pick.id to film)))
    }) { actions -> dev.raven.mobile.ui.DiscoverScreen(actions) }

    /** Tonight's three: a film, a group's next part (Group · Will, never its unwatched name), a film from the queue. */
    @Test fun movieNightPicks() = shoot("phone-movie-night-picks", setup = { c ->
        c.refreshCompanionForTests()
        val film = dev.raven.core.model.MediaItem("m1", "Arrival", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2016, runtimeMs = 116 * 60_000L, officialRating = "PG-13")
        val ep = dev.raven.core.model.MediaItem("s1e4", "The Secret Door", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 4, runtimeMs = 34 * 60_000L)
        val queued = dev.raven.core.model.MediaItem("m2", "Paddington 2", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2017, runtimeMs = 103 * 60_000L, officialRating = "PG")
        c.movieNights.showForTests(nightState().copy(picks = listOf(
            dev.raven.core.nights.Pick(listOf(film), dev.raven.core.words.words("nights_why_because", "Interstellar")),
            dev.raven.core.nights.Pick(listOf(ep, ep.copy(id = "s1e5", indexNumber = 5)), dev.raven.core.words.words("nights_why_group", "Will"), groupId = "g1", groupTitleId = "series-1"),
            dev.raven.core.nights.Pick(listOf(queued), dev.raven.core.words.words("nights_why_queue", "Priya"), fromQueue = true),
        )))
    }, act = {
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("The Secret Door", substring = true)).fetchSemanticsNodes().isEmpty()) { "no unwatched episode's name" }
    }) { actions -> dev.raven.mobile.ui.MovieNightScreen(actions) }

    /** Show plots: the picks' plot overviews together in a sheet (core `PickPlots`), one kept back saying so. */
    @Test fun movieNightPlots() = shoot("phone-movie-night-plots", setup = { c ->
        c.refreshCompanionForTests()
        val film = dev.raven.core.model.MediaItem("m1", "Arrival", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2016, runtimeMs = 116 * 60_000L, officialRating = "PG-13",
            overview = "A linguist is recruited by the military to talk with the visitors whose ships have landed across the world.")
        val queued = dev.raven.core.model.MediaItem("m2", "Paddington 2", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2017, runtimeMs = 103 * 60_000L, officialRating = "PG",
            overview = "Paddington takes on odd jobs to buy the perfect present for his aunt's birthday, until it is stolen.")
        val bare = dev.raven.core.model.MediaItem("m3", "Silver Screen", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2019, runtimeMs = 98 * 60_000L)
        c.movieNights.showForTests(nightState().copy(picks = listOf(
            dev.raven.core.nights.Pick(listOf(film), dev.raven.core.words.words("nights_why_because", "Interstellar")),
            dev.raven.core.nights.Pick(listOf(queued), dev.raven.core.words.words("nights_why_queue", "Priya"), fromQueue = true),
            dev.raven.core.nights.Pick(listOf(bare), dev.raven.core.words.words("nights_why_because", "Arrival")),
        )))
    }, act = {
        compose.onNode(androidx.compose.ui.test.hasText("Show plots") and androidx.compose.ui.test.hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("Plot overviews")).fetchSemanticsNodes().isNotEmpty()) { "the sheet opened" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("A linguist", substring = true)).fetchSemanticsNodes().isNotEmpty()) { "a pick's plot" }
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("No plot overview to show.")).fetchSemanticsNodes().isNotEmpty()) { "a pick without one says so" }
    }) { actions -> dev.raven.mobile.ui.MovieNightScreen(actions) }

    private fun hostedNight() = dev.raven.core.nights.ServerNight(
        "n1", "Joe", isHost = true, joined = true,
        here = listOf(dev.raven.core.nights.NightMember("user-1", "Joe")),
        guests = listOf(dev.raven.core.nights.NightMember("g1", "Priya")),
        queue = listOf(dev.raven.core.nights.NightQueued("m2", "Paddington 2", "Movie", 2017, 103 * 60_000L, "Priya", ups = 4)),
        code = "k7QmXr2pLs9dWv4nTb8yHc1e",
        rules = dev.raven.core.nights.GuestRules(listOf("lib-movies"), 13),
    )

    /** The host on a phone with the Companion: the guests' link (Copy), the rules, Guest rules, tonight's queue and its guests. */
    @Test fun movieNightGuests() = shoot("phone-movie-night-guests", setup = { c ->
        c.movieNights.showForTests(nightState().copy(night = hostedNight(), guestUrl = "http://192.168.1.20:8096/Raven/Night/k7QmXr2pLs9dWv4nTb8yHc1e", libraries = mapOf("lib-movies" to "Movies")))
    }) { actions -> dev.raven.mobile.ui.MovieNightScreen(actions) }

    /** Asked to join someone's movie night: Join and vote, or Not tonight. */
    @Test fun movieNightAsk() = shoot("phone-movie-night-ask", setup = { c ->
        c.movieNights.askingForTests(dev.raven.core.nights.ServerNight("n1", "Joe", isHost = false, joined = false))
    }, wholeScreen = true) { actions -> dev.raven.mobile.ui.MovieNightAskPrompt(actions, inPlayer = false) }

    /** A phone in someone's movie night: tonight's three with their votes, the user's own marked, Vote on the others. */
    @Test fun joinedNight() = shoot("phone-joined-night", setup = { c ->
        val film = dev.raven.core.model.MediaItem("m1", "Arrival", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2016, runtimeMs = 116 * 60_000L)
        val queued = dev.raven.core.model.MediaItem("m2", "Paddington 2", dev.raven.core.model.ItemKind.MOVIE, productionYear = 2017, runtimeMs = 103 * 60_000L)
        val night = dev.raven.core.nights.ServerNight("n1", "Joe", isHost = false, joined = true,
            picks = listOf(dev.raven.core.nights.NightVoteCount("m1", 2), dev.raven.core.nights.NightVoteCount("m2", 1)), myVote = "m1")
        c.movieNights.joinedForTests(dev.raven.android.nights.JoinedNight(night, listOf(film, queued)))
    }) { actions -> dev.raven.mobile.ui.JoinedNightScreen(actions) }

    @Test fun diary() = shoot("phone-diary") { actions -> dev.raven.mobile.ui.DiaryScreen(actions) }

    /** A video playlist's page: how much is watched, Continue from where it was left, the entry you're up to marked NEXT. */
    /** The Playlists page: versions of one series share a tile, what carries on is first; and what View options hides. */
    private fun playlists(name: String, view: dev.raven.core.rows.PlaylistLibraryView = dev.raven.core.rows.PlaylistLibraryView(), wholeScreen: Boolean = false, several: Boolean = false, act: () -> Unit = {}, page: @Composable (AppActions) -> Unit = { dev.raven.mobile.ui.LibraryScreen(it, "lib-playlists") }) {
        val server = dev.raven.testing.PlaylistsServer()
        shoot(name, server = server, wholeScreen = wholeScreen, act = act, setup = { c ->
            c.displaySettings.saveView("user-1", "library/lib-playlists", view)
            if (several) for ((list, title) in listOf("reel-all" to "reel4", "rainy" to "m3")) { c.playlists.stoppedOffline(list, title, 6_000_000, 6_000_000, played = true); Thread.sleep(3) }
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, content = page)
    }
    private fun saysAny(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    /** A break in a playlist: it stands in Continue's place, opens its details, and marked watched, what follows is next. */
    @Test fun playlistBreak() {
        val server = dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") }
        shoot("phone-playlist-break", server = server, wholeScreen = true, setup = { c ->
            c.refreshAccount(); c.refreshCompanionForTests()
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = {
            check(saysAny("1-week break") && saysAny("Break: 7 days left") && saysAny("Recommended")) { "the break in the list, and in Continue's place" }
            compose.onAllNodesWithText("Break: 7 days left").onFirst().performClick(); settle(600)
            check(saysAny("Next: Booth 9")) { "its details" }
            compose.onAllNodesWithText("Mark as watched").onFirst().performClick(); settle(800)
            check(saysAny("Continue") && saysAny("Over") && !saysAny("7 days left")) { "passed: what follows is next" }
            compose.onAllNodesWithText("1-week break").onFirst().performClick(); settle(600)
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "booth-timeline") }
    }
    /** Night Reel Complete, on its broadcast schedule for the user where it's [followed], its first title [startedDaysAgo] days ago. */
    private fun schedulePage(name: String, startedDaysAgo: Int = 1, watched: String? = null, followed: Boolean = true, own: String? = null, page: String = "reel-all", act: (AppContainer) -> Unit) {
        lateinit var kept: AppContainer
        val server = dev.raven.testing.PlaylistsServer().apply { if (followed) starts = startedDaysAgo }
        shoot("phone-schedule-$name", server = server, setup = { c ->
            kept = c
            c.refreshCompanionForTests()
            if (own != null) c.playlists.markUpTo("reel-all", own, true)
            if (followed) c.playlists.follow("reel-all", server.thisYear)
            if (watched != null) c.playlists.markUpTo(dev.raven.core.playlists.PlaylistRuns.broadcast("reel-all"), watched, true)
        }, act = { act(kept) }) { dev.raven.mobile.ui.PlaylistScreen(it, page) }
    }
    /** On its broadcast schedule: titles waiting are Continue's, with how many, and joining late can start from what's on now. */
    @Test fun scheduleToCatchUpOn() = schedulePage("catch-up", startedDaysAgo = 14) {
        check(saysAny("Continue") && saysAny("3 to catch up on") && !saysAny("Play from the start")) { "what's waiting" }
        compose.onAllNodesWithText("3 to catch up on").onFirst().performClick(); settle(800)
        check(saysAny("Coming weeks") && saysAny("Start from what is on now") && saysAny("Night Reel S1:E4")) { "the coming weeks" }
        compose.onAllNodesWithText("Start from what is on now").onFirst().performClick(); settle(1_000)
        check(saysAny("2 of 10 watched") && saysAny("Due tonight")) { "from what's on now" }
    }
    /** Nothing due: when the next one is stands in Continue's place; it can still be watched ahead, and the schedule changed. */
    @Test fun scheduleWaiting() = schedulePage("waiting", watched = "reel1") {
        check(saysAny("Next: ") && !saysAny("Continue")) { "when the next is" }
        compose.onAllNodesWithText("Next: ", substring = true).onFirst().performClick(); settle(800)
        check(saysAny("Watch S1:E2 now") && saysAny("Change the schedule")) { "and watching ahead" }
    }
    /** From Schedule on a playlist's page: its dates from a year chosen, saved for the user alone; from next year once this year's first day has gone by. */
    @Test fun scheduleFollowed() = schedulePage("follow", followed = false) { c ->
        compose.onAllNodesWithText("Schedule").onFirst().performClick(); settle(800)
        compose.onAllNodesWithText("Follow the broadcast schedule").onFirst().performClick(); settle(1_500)
        check(saysAny("March 8")) { "its dates" }
        compose.onAllNodesWithText("Save").onFirst().performClick(); settle(1_000)
        val today = java.time.LocalDate.now()
        val expected = if (today > java.time.LocalDate.of(today.year, 3, 8)) today.year + 1 else today.year
        check(c.playlists.followedFrom("reel-all") == expected) { "followed from ${c.playlists.followedFrom("reel-all")}" }
        check(saysAny("Premieres")) { "the page says when" }
    }
    /** Both ways at once: the page's switch goes between them, each with its own progress. */
    @Test fun scheduleBesideOwnPace() = schedulePage("beside", startedDaysAgo = 14, own = "reel5") {
        check(saysAny("Broadcast schedule") && saysAny("3 to catch up on") && !saysAny("5 of 10 watched")) { "the schedule, begun fresh" }
        compose.onAllNodesWithText("Broadcast schedule", substring = true).onFirst().performClick(); settle(1_200)
        check(saysAny("Your own pace") && saysAny("5 of 10 watched") && !saysAny("to catch up on")) { "the user's own pace, as it was" }
    }
    /** Starting it with something watched already: begun fresh unless that's carried over. */
    @Test fun scheduleCarriedOver() = schedulePage("carry", followed = false, own = "reel3") {
        compose.onAllNodesWithText("Schedule").onFirst().performClick(); settle(800)
        compose.onAllNodesWithText("Follow the broadcast schedule").onFirst().performClick(); settle(1_500)
        compose.onAllNodesWithText("Carry over what has been watched").onFirst().performClick(); settle(300)
        compose.onAllNodesWithText("Save").onFirst().performClick(); settle(1_200)
        check(saysAny("Broadcast schedule") && saysAny("3 of 10 watched")) { "on the schedule, from there" }
    }
    /** One in story order has no broadcast schedule to follow: none is offered. */
    @Test fun scheduleRefused() = schedulePage("refused", followed = false, page = "booth-timeline") {
        check(!saysAny("Schedule")) { "nothing to set" }
    }
    /** A group's playlist both ways: the page's pill chooses between them, each with its own progress. */
    @Test fun scheduleBesideAGroupsOwnPace() {
        val server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() }
        shoot("phone-schedule-group-beside", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners(); c.playlists.loadSchedules() }, act = {
            listOf("Will (broadcast schedule)", "1 of 10 watched", "2 to catch up on").forEach { w -> check(saysAny(w)) { "on the schedule: $w" } }
            compose.onAllNodesWithText("Will (broadcast schedule)", substring = true).onFirst().performClick(); settle(600)
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "reel-all", group = "g1~reel-all~broadcast") }
        compose.onAllNodesWithText("Will").onFirst().performClick(); settle(1_200)
        check(saysAny("3 of 10 watched") && !saysAny("to catch up on")) { "at the group's own pace" }
    }
    /** The user's own schedule and a group at once: one pill lists every way, each with its own progress. */
    @Test fun schedulePillWithAGroup() {
        val server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() }
        shoot("phone-schedule-pill", server = server, setup = { c ->
            c.refreshCompanionForTests(); c.refreshPartners(); c.playlists.markUpTo("reel-all", "reel5", true); c.playlists.follow("reel-all", server.thisYear); c.playlists.loadSchedules()
        }, act = {
            check(saysAny("Individual (broadcast schedule)") && !saysAny("Your own pace")) { "one pill" }
            compose.onAllNodesWithText("Individual (broadcast schedule)", substring = true).onFirst().performClick(); settle(600)
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "reel-all") }
        compose.onAllNodesWithText("Will").onFirst().performClick(); settle(1_500)
        check(saysAny("3 of 10 watched")) { "the group's" }
        compose.onAllNodesWithText("Will  ▾").onFirst().performClick(); settle(600)
        compose.onAllNodesWithText("Individual").onFirst().performClick(); settle(1_500)
        check(saysAny("5 of 10 watched") && !saysAny("to catch up on")) { "the user's own pace" }
    }
    /** A playlist's More: a few choices, editing one step in. */
    @Test fun playlistMoreShort() {
        shoot("phone-playlist-more", server = dev.raven.testing.PlaylistsServer(), setup = { c -> c.refreshCompanionForTests(); c.playlists.markUpTo("reel-all", "reel5", true) }, act = {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More")).onFirst().performClick(); settle(600)
            listOf("Night Reel Complete", "Play from the start", "Shuffle", "Edit playlist", "Reset watched status").forEach { w -> check(saysAny(w)) { "has $w" } }
            listOf("Rename", "In story order", "Hide watched titles", "Carry on from").forEach { w -> check(!saysAny(w)) { "not $w" } }
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "reel-all") }
        compose.onAllNodesWithText("Edit playlist").onFirst().performClick(); settle(800)
        check(saysAny("Move or remove titles") && saysAny("Rename") && saysAny("Delete playlist")) { "changing it" }
        compose.onAllNodesWithText("Rename").onFirst().performClick(); settle(800)
        check(saysAny("Save")) { "renaming opens" }
    }
    /** One the plugin keeps isn't a viewer's to change; one of their own is. */
    /** A playlist of the group's that the account can't read: it says so, and never offers to play the playlist itself. The group's other title still plays. */
    @Test fun groupPagePlaylistRefused() {
        val fake = dev.raven.testing.FakeServer().apply { companionFeatures += listOf("notes", "threads", "groupconversation") }
        val lists = dev.raven.testing.PlaylistsServer(fake).apply { starts = 14; groupOnBothWays() }
        // Someone else's playlist, not shared with the user.
        val server = object : dev.raven.core.MediaServer by lists {
            override suspend fun titleItems(titleId: String) = if (titleId == "reel-films") throw dev.raven.core.ItemUnavailable(titleId) else lists.titleItems(titleId)
        }
        shoot("phone-group-page-refused", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(saysAny("Your account cannot open Night Reel Essentials") && saysAny("About Night Reel Essentials")) { "it says why, and whose conversation it is" }
            check(!saysAny("Play ") && !saysAny("Everything here is watched")) { "nothing to play" }
            compose.onAllNodesWithText("Night Reel Complete").onFirst().performClick(); settle(1_200)
            check(saysAny("Play S") && !saysAny("cannot open")) { "the other title plays its next part" }
        }) { dev.raven.mobile.ui.GroupScreen(it, "g1~reel-films") }
    }

    /** An invite waiting as the app opens is asked about once. */
    @Test fun partnerInvitePrompt() {
        lateinit var container: AppContainer
        shoot("phone-partner-invite-prompt", setup = { c -> container = c; c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(saysAny("Accept")) { "asked" }
            container.partnerInviteSeen("rq1"); settle(600)
            check(!saysAny("Accept")) { "put off: not asked again" }
        }) { a -> androidx.compose.material3.Text("Home"); dev.raven.mobile.ui.PartnerInvitePrompt(a, inPlayer = false) }
    }

    private fun playlistMoreAsViewer(name: String, page: String, edits: Boolean) = shoot("phone-playlist-more-$name", server = dev.raven.testing.PlaylistsServer().asViewer(), setup = { c -> c.refreshCompanionForTests() }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More")).onFirst().performClick(); settle(600)
        check(!saysAny("Keep separate") && saysAny("Edit playlist") == edits) { "editing: $edits" }
    }) { dev.raven.mobile.ui.PlaylistScreen(it, page) }
    @Test fun playlistMoreForAViewer() = playlistMoreAsViewer("viewer", "reel-all", edits = false)
    @Test fun playlistMoreForAViewersOwn() = playlistMoreAsViewer("viewer-own", "rainy", edits = true)
    /** The group's page has a title once for each way, and progress of its own in each. */
    @Test fun groupPageOfSeveralTitles() {
        val server = dev.raven.testing.PlaylistsServer().apply { starts = 14; groupOnBothWays() }
        shoot("phone-group-page-titles", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { dev.raven.mobile.ui.GroupScreen(it, "g1~reel-films") }
        check(saysAny("Night Reel Complete (broadcast schedule)") && saysAny("Night Reel Essentials")) { "its titles" }
    }
    /** A group's schedule is changed on the group's page, not a title's: proposed to the group, never the user's own. */
    @Test fun scheduleProposedToAGroup() {
        val onGroupPage = androidx.compose.runtime.mutableStateOf(false)
        val server = dev.raven.testing.PlaylistsServer().apply { groupOn("reel-all", listOf("reel1"), dev.raven.core.partners.GroupFinish(System.currentTimeMillis())) }
        shoot("phone-schedule-group", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(saysAny("Will") && saysAny("Group page") && !saysAny("Schedule")) { "the playlist's page has the way to the group's, and no schedule" }
            onGroupPage.value = true; settle(1_500)
            compose.onAllNodesWithText("Schedule").onFirst().performClick(); settle(1_000)
        }) { a -> androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalAppContainer provides a.container) {
            if (onGroupPage.value) dev.raven.mobile.ui.GroupScreen(a, "g1") else dev.raven.mobile.ui.PlaylistScreen(a, "reel-all", group = "g1")
        } }
        check(saysAny("Follow the broadcast schedule")) { "with its broadcast schedule among the choices" }
        check(saysAny("Schedule with Will") && saysAny("Will must agree to any change.")) { "whose schedule it is" }
        check(saysAny("Keep pace with the group") && saysAny("spoilers past the group's progress are hidden")) { "what the switch does" }
        check(saysAny("Ask the group") && !saysAny("Watch at your own pace")) { "the group's" }
        compose.onAllNodesWithText("Ask the group").onFirst().performClick(); settle(1_000)
        check(saysAny("The group has been asked.")) { "and it says so" }
    }
    /** Coming up, month by month: what comes round on the broadcast schedules the user follows. */
    @Test fun comingUpByMonth() {
        val server = dev.raven.testing.PlaylistsServer().apply { starts = 0 }
        shoot("phone-coming-up-month", server = server, setup = { c -> c.refreshCompanionForTests(); c.playlists.follow("reel-all", server.thisYear) }, act = {
            check(saysAny("Night Reel S1:E1") && saysAny("Night Reel Complete")) { "in the four weeks" }
            compose.onNodeWithText("By month").performClick(); settle(800)
            compose.onNode(androidx.compose.ui.test.hasContentDescription("Next month")).performClick(); settle(1_000)
            check(saysAny("Night Reel S1:E")) { "what comes round next month" }
        }) { dev.raven.mobile.ui.ComingUpScreen(it) }
    }
    /** A group's playlist: the break counts from when the last of them finished, and marked watched it's passed for all of them. */
    @Test fun playlistGroupBreak() {
        val server = dev.raven.testing.PlaylistsServer().apply {
            breakAfter("booth-timeline", "saga10")
            groupOn("booth-timeline", listOf("saga12", "saga11", "saga10"), dev.raven.core.partners.GroupFinish(System.currentTimeMillis() - 86_400_000L))
        }
        shoot("phone-playlist-group-break", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }, act = {
            check(saysAny("Break: 6 days left")) { "from when Will finished, with nothing in the user's own record" }
            compose.onAllNodesWithText("Break: 6 days left").onFirst().performClick(); settle(600)
            check(saysAny("Marks it for everyone in the group: you and Will")) { "says who it's for" }
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "booth-timeline", group = "g1") }
        compose.onAllNodesWithText("Mark as watched").onFirst().performClick(); settle(1_000)
        check(server.passed == listOf("g1 saga10 true")) { "for the group: ${server.passed}" }
        check(saysAny("Continue: Booth 9") || saysAny("Booth 9")) { "and what follows is next" }
        check(!saysAny("days left")) { "passed" }
    }
    /** What's watched is one line: the page begins with what's next, and a tap shows the rest. */
    @Test fun playlistHideWatched() {
        shoot("phone-playlist-hide-watched", server = dev.raven.testing.PlaylistsServer(), setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = {
            check(saysAny("3 of 8 watched") && saysAny("Show") && !saysAny("Booth 12") && saysAny("Booth 9")) { "watched ones folded away" }
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "booth-timeline") }
        compose.onAllNodesWithText("Show").onFirst().performClick(); settle(1_000)
        check(saysAny("Booth 12")) { "and back" }
    }
    /** More → Reset watched status asks first, then the playlist starts from the beginning. */
    @Test fun playlistReset() {
        shoot("phone-playlist-reset", server = dev.raven.testing.PlaylistsServer(), setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }, act = {
            check(saysAny("3 of 8 watched")) { "under way" }
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More")).onFirst().performClick(); settle(600)
            compose.onAllNodesWithText("Reset watched status").onFirst().performClick(); settle(600)
            check(saysAny("Reset watched status?") && saysAny("Your own watched marks elsewhere stay as they are.")) { "asks first" }
        }) { dev.raven.mobile.ui.PlaylistScreen(it, "booth-timeline") }
        compose.onAllNodesWithText("Reset").onFirst().performClick(); settle(1_000)
        check(!saysAny("of 8 watched") && saysAny("Play from the start") && !saysAny("Continue")) { "from the beginning" }
    }
    /** On the Playlists page a playlist on a break says how long is left where Continue was. */
    @Test fun playlistsOnABreak() {
        val server = dev.raven.testing.PlaylistsServer().apply { breakAfter("booth-timeline", "saga10") }
        shoot("phone-playlists-break", server = server, setup = { c ->
            c.playlists.markUpTo("booth-timeline", "saga11", true)
            c.playlists.stoppedOffline("booth-timeline", "saga10", 7_200_000, 7_200_000, played = true)
        }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-playlists") }
        check(saysAny("Break: 7 days left") && saysAny("Recommended")) { "how long is left, and the pill" }
    }
    @Test fun playlistStacks() = playlists("phone-playlists") .also {
        check(saysAny("3 versions") && saysAny("You are watching: Sacred Timeline") && saysAny("3 of 8 watched")) { "what carries on, and the stacks" }
        check(!saysAny("Release Order")) { "versions aren't tiles of their own" }
        check(saysAny("3 missing")) { "an admin sees that a version in the stack lacks titles" }
    }
    @Test fun playlistsUnderWayRow() = playlists("phone-playlists-under-way", several = true).also {
        check(saysAny("Continue your playlists") && saysAny("All playlists") && saysAny("You are watching: Sacred Timeline")) { "every playlist being watched, in a row first" }
        compose.onAllNodesWithText("Continue your playlists").onFirst().assertIsDisplayed()
        check(compose.onAllNodesWithText("Rainy day").fetchSemanticsNodes().size >= 2) { "the next one shows at the edge" }
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-night-xhdpi") fun playlistStacksTablet() = playlists("tablet-playlists", several = true)
    @Test fun playlistVersions() = playlists("phone-playlist-versions") { dev.raven.mobile.ui.PlaylistVersionsScreen(it, "lib-playlists", "booth-release") }.also {
        check(saysAny("Leaves out 4 films. In the order the story happens.") && saysAny("Not started")) { "how each differs and how far through it is" }
        check(saysAny("Recommended") && compose.onAllNodesWithText("missing", substring = true).fetchSemanticsNodes().size == 1) { "only the version that lacks some says so" }
    }
    @Test fun playlistsProgressHidden() = playlists("phone-playlists-no-progress", dev.raven.core.rows.PlaylistLibraryView(progress = dev.raven.core.rows.PlaylistProgress.NONE)).also {
        check(saysAny("Continue") && !saysAny("watched")) { "Continue stays; no progress anywhere" }
    }
    @Test fun playlistsOptions() = playlists("phone-playlists-options", wholeScreen = true, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("View options")).onFirst().performClick(); settle(600)
        compose.onAllNodesWithText("Progress").onLast().performClick(); settle(800)
        compose.onAllNodesWithText("Hidden").onLast().performClick(); settle(800)
        check(!saysAny("3 of 8 watched")) { "Hidden takes effect at once" }
    })

    @Test fun videoPlaylist() {
        shoot("phone-playlist") { actions -> dev.raven.mobile.ui.PlaylistScreen(actions, "p1") }
        compose.onAllNodesWithText("Rainy day", substring = true).onFirst().assertExists()
        check(!saysAny("of 6 watched")) { "no progress before anything is watched" }
        compose.onAllNodesWithText("NEXT").onFirst().assertExists()
        // Each video entry's ⋮ opens what a long press does (mark watched up to here…).
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More for", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Mark watched up to here").onFirst().assertExists()
    }

    /** Opened from a "Continue your playlists" card: scrolled to that title's entry, the one before it above. */
    @Test
    @Config(qualifiers = "w411dp-h560dp-night-xxhdpi")
    fun videoPlaylistOpenedAtAnEntry() {
        shoot("phone-playlist-at-entry") { actions -> dev.raven.mobile.ui.PlaylistScreen(actions, "p1", at = "s2e1") }
        settle(500)
        // Scrolled down to it: the last entry is on screen on a short phone.
        compose.onAllNodesWithText("S2:E1", substring = true).onFirst().assertIsDisplayed()
    }

    /** Search finds what people say too. */
    /** A misspelled title: nothing by that name, and what was probably meant. */
    @Test fun searchCloseMatches() = shoot("phone-search-close", act = {
        compose.onNodeWithText("Close matches").assertExists()
        compose.onNodeWithText("People with similar names").assertExists()
    }) { SearchScreen(it, initialQuery = dev.raven.testing.MISSPELLED, autoFocus = false) }

    @Test fun saidIn() = shoot("phone-search-said-in", setup = { c -> c.refreshCompanionForTests() }) { actions -> dev.raven.mobile.ui.SearchScreen(actions, initialQuery = "need a bigger boat", autoFocus = false) }

    /** Easy mode: bigger everything, and only Home, Search, Library and Settings in the navigation. */
    @Test fun easyMode() = shoot("phone-easy-mode", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(easyMode = true)) }) { actions ->
        dev.raven.mobile.ui.MainScreen(actions, startOnLibrary = true, onSignedOut = {})
    }

    /** "Your year": totals, month by month, top shows, genres, rewatches and artists. */
    @Test
    @Config(qualifiers = "w411dp-h1600dp-night-xxhdpi")
    fun stats() = shoot("phone-stats") { actions -> dev.raven.mobile.ui.StatsScreen(actions) }

    private suspend fun listeningTo(c: AppContainer, playing: Boolean = true) = dev.raven.testing.FakeListening(
        dev.raven.core.music.ListenState(c.server.albumTracks("al1"), index = 1, playing = playing, durationMs = 197_000, shuffle = true, repeat = dev.raven.core.music.Repeat.ALL),
        position = 72_000,
    )

    /** The song playing, above the nav pill: cover, title, artist, play/pause, next and how far through. */
    @Test
    fun miniPlayer() {
        lateinit var player: dev.raven.testing.FakeListening
        shoot("phone-mini-player", setup = { player = listeningTo(it) }) { actions ->
            Box(Modifier.fillMaxSize()) {
                dev.raven.mobile.ui.MiniPlayer(actions, Modifier.align(Alignment.BottomCenter).padding(12.dp), player = player)
            }
        }
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.waitForIdle()
        check("toggle" in player.asked) { player.asked.toString() }
    }

    /** Casting: the device, what it plays and where, with jumps, pause and stop casting. */
    @Test
    fun castBar() {
        val status = dev.raven.core.cast.CastStatus("m1", "Raven", positionMs = 754_000, durationMs = 6_960_000, paused = false)
        val cast = FakeCast(status = status, atMs = Long.MAX_VALUE)
        shoot("phone-cast-bar") { actions ->
            Box(Modifier.fillMaxSize()) {
                dev.raven.mobile.ui.CastBar(actions, cast, Modifier.align(Alignment.BottomCenter).padding(12.dp))
            }
        }
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithText("+10").performClick()
        compose.waitForIdle()
        check(cast.sent.first() == "pause" && cast.sent[1].startsWith("seek ")) { cast.sent.toString() }
        compose.onNodeWithContentDescription("Stop casting").performClick()
        compose.waitForIdle()
        check(cast.state.value.connected == null)
    }

    /** Now Playing: the cover, the song, a seek bar, the controls and what's up next. */
    @Test
    fun nowPlaying() {
        lateinit var player: dev.raven.testing.FakeListening
        shoot("phone-now-playing", setup = { player = listeningTo(it) }) { actions ->
            dev.raven.mobile.ui.NowPlayingScreen(actions, onBack = {}, player = player)
        }
        compose.onNodeWithContentDescription("Next song").performClick()
        compose.onNodeWithText("Lamp House").performClick()
        compose.waitForIdle()
        check(player.asked.containsAll(listOf("next", "skip 2"))) { player.asked.toString() }
    }

    /** Now Playing for an audiobook: skips, chapters, speed and the sleep timer instead of shuffle and up next. */
    @Test
    fun nowPlayingBook() {
        val book = MediaItem(
            "ab1", "The Long Reel", ItemKind.AUDIOBOOK, runtimeMs = 9_000_000, artists = listOf("Ada Lumen"),
            chapters = listOf("Prologue", "The Booth", "Changeover", "House Lights").mapIndexed { i, n -> dev.raven.core.model.Chapter(i * 1_800_000L, n) },
        )
        val player = dev.raven.testing.FakeListening(dev.raven.core.music.ListenState(listOf(book), 0, playing = true, durationMs = 9_000_000, speed = 1.25f), position = 2_400_000)
        val marks = dev.raven.testing.FakeBookmarks(mapOf("ab1" to listOf(dev.raven.core.music.Bookmark("m1", 4_300_000, "The projectionist's confession"))))
        shoot("phone-now-playing-book") { actions -> dev.raven.mobile.ui.NowPlayingScreen(actions, onBack = {}, player = player, bookmarkStore = marks) }
        // One tap marks where it's playing.
        compose.onNodeWithText("Bookmark").performScrollTo().performClick()
        compose.waitForIdle()
        check(marks.all.value["ab1"]!!.map { it.positionMs } == listOf(2_400_000L, 4_300_000L)) { marks.all.value.toString() }
        compose.onNodeWithText("+30 s").performScrollTo().performClick()
        compose.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToNode(androidx.compose.ui.test.hasText("Changeover"))
        compose.onNodeWithText("Changeover").performClick()
        compose.waitForIdle()
        check(player.asked.containsAll(listOf("skip by 30000", "seek 3600000"))) { player.asked.toString() }
    }

    /** Timed lyrics over a song's cover, the line being sung bright. */
    @Test
    fun lyrics() = shoot("phone-lyrics") { actions ->
        val lyrics = dev.raven.core.music.Lyrics(
            listOf("Lights go down", "The reel begins to turn", "Silver on the screen", "We hold our breath", "", "And the city fades to grain", "Frame by frame").mapIndexed { i, t ->
                dev.raven.core.music.LyricLine(t, i * 4_000L)
            },
            synced = true,
        )
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(actions.server.backdropUrl(MediaItem("series-1", "", ItemKind.SERIES)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            dev.raven.mobile.ui.LyricsView(lyrics, positionMs = 9_000, onSeek = {})
        }
    }

    /** The player's More: what plays now, and the downloads' sizes that are smaller than the file, 720p chosen. */
    @Test
    fun playerMoreQuality() = shoot("phone-player-more-quality", act = {
        settleUntil("the quality line") { compose.onAllNodes(androidx.compose.ui.test.hasText("720p · 4 Mbps")).fetchSemanticsNodes().isNotEmpty() }
    }, server = FakeServer().apply {
        playbackPlanFor = { id, _, _ ->
            dev.raven.core.model.PlaybackPlan(
                itemId = id, url = "http://127.0.0.1:9/master.m3u8?VideoBitrate=4000000", method = dev.raven.core.model.PlayMethod.TRANSCODE, playSessionId = "p1",
                source = kotlinx.coroutines.runBlocking { mediaSource(id) }, isHls = true, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(),
                transcodeReasons = listOf("ContainerBitrateExceedsLimit"),
            )
        }
    }) { actions ->
        val context = androidx.compose.ui.platform.LocalContext.current
        val c = actions.container
        val session = androidx.compose.runtime.remember {
            c.playersOpen.value = 1
            c.choosePlayerQuality(dev.raven.core.downloads.DownloadQuality.MEDIUM)
            dev.raven.android.playback.PlaybackSession(context, c.server, c.playbackSettings, deviceNoun = "This device", onEnded = {}, trackMemory = c.trackMemory).also { it.load("m1", fromStart = true) }
        }
        dev.raven.mobile.ui.PlayerMoreSheet(actions, session, sleepAt = null, sleepAtEnd = false, onSleep = { _, _ -> }, onPictureInPicture = {}, onPlayedElsewhere = {}, onDismiss = {})
    }

    /** The player's More sheet: speed, sleep timer, night mode, subtitle timing. */
    @Test
    fun playerMore() = shoot("phone-player-more") { actions ->
        val context = androidx.compose.ui.platform.LocalContext.current
        val session = androidx.compose.runtime.remember {
            dev.raven.android.playback.PlaybackSession(context, actions.server, actions.container.playbackSettings, deviceNoun = "This device", onEnded = {}, trackMemory = actions.container.trackMemory)
        }
        dev.raven.mobile.ui.PlayerMoreSheet(actions, session, sleepAt = null, sleepAtEnd = true, onSleep = { _, _ -> }, onPictureInPicture = {}, onPlayedElsewhere = {}, onDismiss = {}, tools = { dev.raven.mobile.ui.PlayerTools(onInfo = {}, onWrite = {}, onReport = {}) })
    }

    /** "Will started a Live Group Session", joined late: Join at where the group is, or from the beginning. */
    /** A part watched live is over: the group's titles by their covers, and how long there is to choose. */
    @Test fun sessionContinue() = shoot("phone-session-continue") { actions ->
        dev.raven.mobile.ui.ContinueDialog(actions, dev.raven.core.partners.SessionChoosing(System.currentTimeMillis() + 45_000, (actions.server as dev.raven.testing.FakeServer).sampleOptions()), onEnd = {}, onChoose = {})
    }

    /** The page of a title the next live session doesn't play can have it play this one. */
    @Test fun groupPagePlayInSession() {
        val server = dev.raven.testing.PlaylistsServer().apply {
        starts = 14
        groupOnBothWays()
        val at = System.currentTimeMillis() + 3 * 3_600_000L
        val party = dev.raven.core.partners.WatchParty("g1", at, at, partId = "reel4", partLabel = "Reel 4", runId = "g1~reel-all", playsTitle = "Night Reel Complete")
        base.partnerInfo = base.partnerInfo.copy(groups = base.partnerInfo.groups.map { it.copy(party = party, schedule = it.schedule!!.copy(party = dev.raven.core.partners.PartyTime(listOf(4)))) })
        base.companionFeatures += dev.raven.core.partners.SessionTitles.FEATURE
    }
        shoot("phone-group-page-session", server = server, setup = { c -> c.refreshCompanionForTests(); c.refreshPartners() }) { dev.raven.mobile.ui.GroupScreen(it, "g1~reel-films") }
        check(saysAny("Play this in the live session")) { "it can be chosen" }
    }

    /** With several titles, the sessions are shared out: here each has its own days and time. */
    @Test fun sessionForEachTitle() = shoot("phone-party-each") { _ ->
        val titles = listOf(dev.raven.core.partners.GroupTitle("s1", "The Night Reel"), dev.raven.core.partners.GroupTitle("m1", "Raven"))
        val party = dev.raven.core.partners.PartyTime(listOf(4)).sharing(dev.raven.core.partners.PartyTime.EACH, titles)
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(16.dp)) { dev.raven.mobile.ui.PartyTimePicker(dev.raven.core.partners.GroupSchedule(party = party), titles) {} }
    }

    @Test fun sessionJoinPrompt() = shoot("phone-session-join") { actions ->
        val s = (actions.server as dev.raven.testing.FakeServer).sampleSession(positionMs = 120_000)
        val prompt = dev.raven.core.partners.SessionPrompt.of(s, s.serverTimeMs)!!
        check(prompt.choices.map { it.label.en() } == listOf("Join at 2:00", "Start from the beginning", "Not now")) { prompt.choices.toString() }
        dev.raven.mobile.ui.SessionJoinDialog(prompt, onDismiss = {}, onChoose = {})
    }

    /** Whether to be there: a live session planned is bright, an episode coming out (or out, to watch any time) plain. */
    @Test fun togetherRowScheduled() {
        // Will's group watches live tonight; Frank's only lets an episode out (and has the one before it out).
        val now = System.currentTimeMillis()
        fun ep(n: Int, group: String?) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, watchGroupId = group)
        val weekly = dev.raven.core.partners.GroupSchedule(dev.raven.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19)
        fun group(id: String, name: String, locked: String, party: dev.raven.core.partners.WatchParty? = null) = dev.raven.core.partners.WatchGroup(
            id, "series-1", "The Night Reel", listOf(dev.raven.core.writing.UserRef("u-$id", name)), 0, weekly, lockedFromId = locked, opensAtMs = now + 1, opensDay = 4, party = party)
        val info = dev.raven.core.partners.PartnersInfo(listOf(
            group("g1", "Will", "s1e4", dev.raven.core.partners.WatchParty("g1", now + 3 * 86_400_000L, now + 3 * 86_400_000L)), group("g2", "Frank", "s1e3"), group("g3", "Jane", "s1e4"),
        ), emptyList(), emptyList())
        val eps = (1..6).map { ep(it, null) }
        val seen = mapOf("g1" to 3, "g2" to 2, "g3" to 2)
        val keep = dev.raven.core.partners.KeepUp.of("series-1", eps, info.groups.map { g -> dev.raven.core.partners.PartnerProgress(g.id, "u-${g.id}", g.others.first().name, (1..seen.getValue(g.id)).map { "s1e$it" }.toSet(), null, null) })
            .copy(own = seen.mapValues { (_, n) -> (1..n).map { "s1e$it" }.toSet() })
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE, listOf(ep(4, "g1"), ep(3, "g2"), ep(3, "g3")), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        shoot("phone-together-scheduled") { a ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalPartnersInfo provides info, dev.raven.mobile.ui.LocalGroupStandings provides mapOf("series-1" to keep)) {
                androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                    listOf(dev.raven.core.rows.RowStyle.WIDE, dev.raven.core.rows.RowStyle.POSTER).forEach { style ->
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                            items(row.items.size) { i ->
                                val item = row.items[i]
                                val wide = style == dev.raven.core.rows.RowStyle.WIDE
                                dev.raven.mobile.ui.MediaCard(item, a.server.imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY, 400), if (wide) dev.raven.mobile.ui.CardShape.WIDE else dev.raven.mobile.ui.CardShape.POSTER, onClick = {},
                                    width = if (wide) 160.dp else 108.dp, title = "The Night Reel", subtitle = dev.raven.core.partners.TogetherRow.line(item, info, mapOf("series-1" to keep))?.short?.text(), subtitleLines = 2)
                            }
                        }
                    }
                }
            }
        }
        compose.onAllNodesWithText("Watch live").assertCountEquals(2)
        compose.onAllNodesWithText("New episode").assertCountEquals(4)
        compose.onAllNodesWithText("Watch any time", substring = true).assertCountEquals(2)
    }

    /** Several groups: their names above the row, who is in the one shown, and its cards alone; a tap on a name shows that group's. */
    @Test fun togetherGroups() {
        val groups = dev.raven.testing.SampleGroups(invited = true)
        val held = mutableListOf<String>()
        val opened = mutableListOf<String?>()
        shoot("phone-together-groups") { a ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalPartnersInfo provides groups.info, dev.raven.mobile.ui.LocalGroupStandings provides groups.standings) {
                dev.raven.mobile.ui.TogetherHost(a, true) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp)) {
                        val cards = dev.raven.mobile.ui.LocalTogetherCards.current!!
                        val watched = androidx.compose.runtime.remember(cards) { dev.raven.mobile.ui.TogetherCards(cards.select, cards.hold, cards.shares, cards.choice, { opened += it.opens }, { held += it.id }) }
                        androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalTogetherCards provides watched) { dev.raven.mobile.ui.CinematicRow(groups.row(), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), a) }
                    }
                }
            }
        }
        compose.onNodeWithText("Jane invited you").assertExists()
        compose.onAllNodesWithText("Paper Moons", substring = true).onFirst().assertExists()
        compose.onNodeWithText("Sunday Night Movies").performClick(); settle(800)
        compose.onAllNodesWithText("Second Feature", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Paper Moons", substring = true).assertCountEquals(0)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-together-groups-chosen.png")
        // Held: the whole group's own choices.
        compose.onNodeWithText("Sunday Night Movies").performTouchInput { longClick() }; settle(800)
        check(held == listOf("movies")) { "held: $held" }
        compose.onNodeWithText("Sunday Night Movies").performClick(); settle(400)
        check(opened == listOf("movies~series-1")) { "a tap on the one shown opens its page: $opened" }
    }

    /** Two watchlists: the show from its third episode on one, a film and the show from its start on the other; Home on the first. */
    private suspend fun twoWatchlists(c: AppContainer) {
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel")
        val mornings = c.watchlists.create("Saturday mornings")!!
        c.watchlists.add(mornings.id, show, "s1e3")
        val evenings = c.watchlists.create("Evenings")!!
        c.watchlists.add(evenings.id, dev.raven.core.playlists.WatchlistTitle("m1", dev.raven.core.model.ItemKind.MOVIE, c.server.getItem("m1").name))
        c.watchlists.add(evenings.id, show)
        c.watchlists.choose(mornings.id)
    }

    /** Continue Watching and Next Up with watchlists: their names above it, on the one last used; a tap on a name shows its own cards. */
    @Test fun homeWatchlists() = shoot("phone-home-watchlists", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS)); twoWatchlists(c)
    }, act = {
        settleUntil("the names are there") { shows("Saturday mornings") && shows("Evenings") && shows("Individual") }
        val first = compose.onAllNodes(androidx.compose.ui.test.hasText("Saturday mornings") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().size
        check(first == 1) { "on the list last used" }
        tapText("Evenings")
        settleUntil("its own cards") { compose.onAllNodes(androidx.compose.ui.test.hasText("Evenings") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().size == 1 }
    }) { MainScreen(it) {} }

    /** A list's name held: all it offers, and its place among the lists changed from there. */
    @Test fun watchlistNameHeld() {
        lateinit var used: AppContainer
        shoot("phone-watchlist-name-held", wholeScreen = true, setup = { c ->
            used = c
            c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS)); twoWatchlists(c)
        }, act = {
            settleUntil("the names are there") { shows("Saturday mornings") && shows("Evenings") }
            compose.onAllNodesWithText("Evenings").onFirst().performTouchInput { longClick() }
            settleUntil("the list's choices") { listOf("Open watchlist", "Add titles", "Reorder watchlists", "Rename", "New watchlist", "Delete watchlist").all { shows(it) } && !shows("Customize this row") }
        }) { MainScreen(it) {} }
        tapInSheet("Reorder watchlists")
        settleUntil("each list") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Move Evenings up")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Move Evenings up")).performClick()
        settleUntil("the first now") { used.watchlists.lists.value.map { it.name } == listOf("Evenings", "Saturday mornings") }
    }

    @Test fun reorderWatchlists() = shoot("phone-watchlists-reorder", wholeScreen = true, setup = { c -> twoWatchlists(c); c.watchlists.create("With Kim") }, act = {
        settleUntil("each list") { shows("1. Saturday mornings") && shows("2. Evenings") && shows("3. With Kim") }
    }) { a -> dev.raven.mobile.ui.ReorderWatchlistsSheet(a) {} }

    /** Titles picked for a list, from the search. */
    @Test fun addTitlesToWatchlist() {
        lateinit var used: AppContainer
        var left: List<dev.raven.core.playlists.WatchlistTitle>? = null
        shoot("phone-watchlist-add-titles", setup = { c -> used = c; c.watchlists.create("With Kim") }, act = { settleUntil("the picker") { shows("Add titles to With Kim") } }) { a ->
            val lists by a.container.watchlists.lists.collectAsState()
            lists.firstOrNull()?.let { dev.raven.mobile.ui.AddTitlesToWatchlistPage(a, it, {}) { l -> left = l } }
        }
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Night")
        val poster = androidx.compose.ui.test.hasClickAction() and (androidx.compose.ui.test.hasText("The Night Reel", substring = true) or androidx.compose.ui.test.hasContentDescription("The Night Reel", substring = true))
        settleUntil("found") { compose.onAllNodes(poster).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(poster).onFirst().performScrollTo().performClick(); settle(300)
        compose.onNode(androidx.compose.ui.test.hasText("Add") and androidx.compose.ui.test.hasClickAction()).performClick()
        settleUntil("part way through it on their own: asked about") { left?.map { it.id } == listOf("series-1") }
        check(used.watchlists.lists.value.single().titles.isEmpty()) { "not on it before it's answered" }
    }

    /** A show the user is part way through, put on a list: where it starts is asked, then said. */
    @Test fun addToWatchlist() {
        lateinit var used: AppContainer
        shoot("phone-watchlist-where", wholeScreen = true, setup = { c -> used = c; c.watchlists.create("With Kim") }, act = {
            settleUntil("the lists") { shows("With Kim") }
            tapInSheet("With Kim")
            settleUntil("asked where it starts") { shows("From where I am") && shows("Choose an episode") }
        }) { a ->
            val show by androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = a.server.getItem("series-1") }
            show?.let { dev.raven.mobile.ui.WatchlistActionSheet(a, dev.raven.core.playlists.Watchlists.shownOn(it, null, false)!!, dev.raven.core.playlists.WatchlistAction.ADD) {} }
        }
        tapInSheet("From the beginning")
        settleUntil("done, and said") { shows("Done") }
        val list = used.watchlists.lists.value.single()
        check(used.playlists.recordsNow.value.values.single { it.playlistId == list.run(list.titles.single()) }.lastId == "s1e1")
    }

    @Test fun watchlistPage() = shoot("phone-watchlist", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("where each is") { shows("Season 1, episode 1") && shows("Not started") }
    }) { a -> dev.raven.mobile.ui.WatchlistScreen(a, a.container.watchlists.lists.collectAsState().value.lastOrNull()?.id.orEmpty()) }

    @Test fun watchlistsPage() = shoot("phone-watchlists", setup = { c -> twoWatchlists(c) }) { a -> dev.raven.mobile.ui.WatchlistsScreen(a) }

    /** A show's page from a list: the list's own place, its name in the pill. */
    @Test fun showOnAWatchlist() = shoot("phone-show-on-watchlist", setup = { c -> twoWatchlists(c) }, act = {
        settleUntil("its place on the list") { shows("Saturday mornings", part = true) && shows("S1:E3", part = true) }
    }) { a ->
        val lists by a.container.watchlists.lists.collectAsState()
        lists.firstOrNull { it.name == "Saturday mornings" }?.let { l -> dev.raven.mobile.ui.DetailsScreen(a, "series-1", null, playlist = l.run(l.titles.first())) }
    }

    /** A group on a break in a playlist: its card says so, how long is left and what follows. */
    @Test fun togetherBreak() {
        val groups = dev.raven.testing.SampleGroups()
        shoot("phone-together-break") { a ->
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalPartnersInfo provides groups.info, dev.raven.mobile.ui.LocalGroupStandings provides groups.standings) {
                dev.raven.mobile.ui.TogetherHost(a, true) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp)) {
                        dev.raven.mobile.ui.CinematicRow(groups.resting(), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), a)
                    }
                }
            }
        }
        compose.onNodeWithText("Sci-Fi Shows").performClick(); settle(800)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-together-break-chosen.png")
        compose.onAllNodesWithText("Break: 28 days left", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("28 days left · Next: Far Signal: The Return · Ahead · Will 2 behind", substring = true).onFirst().assertExists().also { n ->
            val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(laid)
            check(!laid.single().hasVisualOverflow) { "all of it shown, where everyone stands too" }
        }
    }

    /** Keeps the user's own marks as they're set, and which were. */
    private class MarksServer(private val inner: dev.raven.testing.FakeServer = dev.raven.testing.FakeServer()) : dev.raven.core.MediaServer by inner {
        val marks = java.util.concurrent.ConcurrentHashMap<String, dev.raven.core.model.UserState>()
        override suspend fun allEpisodes(seriesId: String) = inner.allEpisodes(seriesId).map { e -> e.copy(user = marks[e.id] ?: e.user) }
        override suspend fun userData(itemId: String) = dev.raven.core.model.RemoteUserData(false, 0, null)
        override suspend fun setPlayed(itemId: String, played: Boolean) { marks[itemId] = dev.raven.core.model.UserState(played = played) }
        override suspend fun saveUserData(itemId: String, positionMs: Long, played: Boolean, playedAtMs: Long) { marks[itemId] = dev.raven.core.model.UserState(played = played, positionMs = positionMs, lastPlayedMs = playedAtMs) }
    }

    /**
     * Moved from Individual to a list with the user's own place, watched on there, and back: both progresses are said with what each
     * does, the previous one touches nothing, the new one marks what the list has watched.
     */
    @Test fun moveWatchlist() {
        val server = MarksServer()
        lateinit var used: AppContainer
        var shown by androidx.compose.runtime.mutableStateOf<dev.raven.core.playlists.ShownTitle?>(null)
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel")
        fun list() = used.watchlists.lists.value.single()
        fun place() = used.playlists.recordsNow.value.values.singleOrNull { it.playlistId == list().run(show) }
        fun move(from: String?) { shown = null; settle(300); shown = dev.raven.core.playlists.ShownTitle(show, from) }
        shoot("phone-watchlist-move-back", wholeScreen = true, server = server, setup = { c -> used = c; c.watchlists.create("With Kim") }, act = {
            move(null)
            settleUntil("the lists, and not Individual from Individual") { shows("With Kim") && !shows("Individual") }
            tapInSheet("With Kim")
            settleUntil("moved, asking nothing") { shows("was moved to With Kim", part = true) }
            check(place()!!.let { it.lastId == "s2e4" && "s1e1" in it.watched && "s2e4" !in it.watched }) { "the user's own place: ${place()}" }
            check("series-1" in dev.raven.core.playlists.Watchlists.away(used.watchlists.lists.value)) { "out of Individual" }
            check(server.marks.isEmpty()) { "nothing of the user's own changed: ${server.marks}" }
            // Two more watched on the list, then back.
            kotlinx.coroutines.runBlocking { listOf(4, 5).forEach { n -> used.playlists.markIn(list().run(show), server.allEpisodes("series-1").first { it.id == "s2e$n" }, true) } }
            move(list().id)
            settleUntil("Individual is offered from a list") { shows("Individual") }
            tapInSheet("Individual")
            settleUntil("both progresses, and what each does") {
                shows("Previous progress: Season 2, episode 4") && shows("Your watched marks stay as they are.") && shows("New progress: Season 2, episode 6") && shows("Marks 2 episodes as watched.")
            }
        }) { a -> shown?.let { dev.raven.mobile.ui.WatchlistActionSheet(a, it, dev.raven.core.playlists.WatchlistAction.MOVE) { shown = null } } }
        check(server.marks.isEmpty()) { "nothing changes before a choice" }
        tapInSheet("Previous progress: Season 2, episode 4")
        settleUntil("back") { shows("was moved to Individual", part = true) }
        check(server.marks.isEmpty() && !list().holds("series-1") && place() == null) { "its own marks as they were: ${server.marks}" }

        // Again, taking the list's progress.
        kotlinx.coroutines.runBlocking { used.watchlists.add(list().id, show, "s2e6") }
        settleUntil("on the list again") { list().holds("series-1") }
        move(list().id)
        settleUntil("Individual again") { shows("Individual") }
        tapInSheet("Individual")
        settleUntil("asked again") { shows("New progress: Season 2, episode 6") }
        tapInSheet("New progress: Season 2, episode 6")
        settleUntil("back again") { shows("was moved to Individual", part = true) }
        check(server.marks.keys == setOf("s2e4", "s2e5") && server.marks.values.all { it.played }) { "only what differed: ${server.marks}" }
    }

    /** A card held in Continue Watching and Next Up: moved to a list it leaves Individual; watched on its own again, it's back. */
    @Test fun movedTitleLeavesIndividual() {
        lateinit var used: AppContainer
        val show = dev.raven.core.playlists.WatchlistTitle("series-1", dev.raven.core.model.ItemKind.SERIES, "The Night Reel")
        var playing: dev.raven.core.model.MediaItem? = null
        val fake = dev.raven.testing.FakeServer()
        val server = object : dev.raven.core.MediaServer by fake {
            override suspend fun controllableSessions() = fake.controllableSessions().map { it.copy(nowPlaying = playing) }
        }
        shoot("phone-watchlist-card-held", wholeScreen = true, server = server, setup = { c ->
            used = c; c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileHome = dev.raven.core.pages.MobileHome.ARTWORK_ROWS)); c.watchlists.create("Evenings")
        }, act = {
            settleUntil("Home") { shows("The Night Reel") }
            compose.onAllNodesWithText("The Night Reel").onFirst().performTouchInput { longClick() }
            settleUntil("what it can do") { shows("Add to watchlist") && shows("Move to watchlist") && !shows("Remove from watchlist") }
        }) { MainScreen(it) {} }
        val evenings = used.watchlists.lists.value.single()
        fun own(at: Long) = dev.raven.core.model.MediaItem("s2e4", "Four", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", user = dev.raven.core.model.UserState(positionMs = 5_000, lastPlayedMs = at))
        fun away() = dev.raven.core.playlists.Watchlists.away(used.watchlists.lists.value).keys
        kotlinx.coroutines.runBlocking { used.watchlists.move(show, null, evenings.id, dev.raven.core.playlists.PlaylistRecord(""), 50_000) }
        settleUntil("moved") { away() == setOf("series-1") }
        kotlinx.coroutines.runBlocking { used.watchlists.lookForReturns(listOf(own(50_000)), emptyMap()) }
        settle(300); check(away() == setOf("series-1")) { "not watched on its own since" }
        playing = own(90_000)
        kotlinx.coroutines.runBlocking { used.watchlists.lookForReturns(listOf(own(90_000)), emptyMap()) }
        settle(300); check(away() == setOf("series-1")) { "playing now, from its list perhaps: not yet" }
        playing = null
        kotlinx.coroutines.runBlocking { used.watchlists.lookForReturns(listOf(own(90_000)), emptyMap()) }
        settleUntil("watched on its own since: back, and still on its list") { away().isEmpty() && used.watchlists.lists.value.single().holds("series-1") }
    }

    /** One title at a time over its picture: the names and people at the top of it. */
    @Test fun togetherGroupsShowcase() = shoot("phone-together-groups-showcase") { a ->
        val groups = dev.raven.testing.SampleGroups()
        androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalPartnersInfo provides groups.info, dev.raven.mobile.ui.LocalGroupStandings provides groups.standings) {
            dev.raven.mobile.ui.TogetherHost(a, true) { dev.raven.mobile.ui.CinematicRow(groups.row(), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FULL_SHOWCASE), a) }
        }
    }

    @Test fun groupNameDialog() = shoot("phone-group-name", setup = { c -> c.refreshPartners() }) { a ->
        dev.raven.mobile.ui.GroupNameDialog(a, a.container.partners.collectAsState().value!!.groups.first()) {}
    }

    /** Will's group is watching now: its card comes first in Watching together, says so, and a tap asks before anything plays. */
    @Test fun togetherRowLive() {
        fun ep(n: Int, group: String?) = dev.raven.core.model.MediaItem("s1e$n", "Episode $n", dev.raven.core.model.ItemKind.EPISODE,
            seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = n, watchGroupId = group)
        val row = dev.raven.core.rows.MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE, listOf(ep(4, "g2"), ep(2, "g1")), dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE))
        val played = mutableListOf<String>()
        shoot("phone-together-live", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).let { it.watchSessionState = it.sampleSession(positionMs = 120_000) }
            c.groupSessions.refreshLive(); c.refreshPartners()
        }) { a ->
            val info = a.container.partners.collectAsState().value
            val here = AppActions(a.container, a.nav, a.scope, null, { item, _ -> played += item.id })
            androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalPartnersInfo provides info) {
                dev.raven.mobile.ui.TogetherHost(here, true) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp)) {
                        dev.raven.mobile.ui.CinematicRow(row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), here)
                        dev.raven.mobile.ui.CinematicRow(row, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.POSTER, showTitles = true), here)
                    }
                }
                dev.raven.mobile.ui.SessionJoinPrompt(here, inPlayer = false)
            }
        }
        compose.onAllNodesWithText("Will is watching · S1:E2").onFirst().performClick()
        settle(1_000)
        compose.onNodeWithText("Join at", substring = true).assertExists()
        check(played.isEmpty()) { "asked first" }
        compose.onNodeWithText("Watch on my own").performClick()
        settle(1_000)
        check(played == listOf("s1e2")) { "on their own: $played" }
    }

    /** Coming up while a watch group is watching: its line first today, Live now. */
    @Test fun comingUpLive() {
        shoot("phone-coming-up-live", setup = { c ->
            comingUpGroup(c)
            (c.server as dev.raven.testing.FakeServer).let { it.watchSessionState = it.sampleSession() }
            c.groupSessions.refreshLive(); c.refreshPartners()
        }) { dev.raven.mobile.ui.ComingUpScreen(it) }
        compose.onAllNodesWithText("Live now", substring = true).assertCountEquals(1)
    }

    /** The countdown over the video, and the starter's wait (with Start now) while the group gathers. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun sessionCountdown() = shoot("phone-session-countdown") {
        Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
            dev.raven.mobile.ui.SessionCountdown(3, null, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterStart).padding(24.dp).widthIn(max = 300.dp))
            dev.raven.mobile.ui.SessionCountdown(null, "Waiting for Will to join", onStartNow = {}, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd).padding(24.dp).widthIn(max = 360.dp))
        }
    }

    /** The others' pause and jump offered (Pause too, Jump too), and drifting behind: Catch up. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun sessionNotices() = shoot("phone-session-notices") {
        Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
            androidx.compose.foundation.layout.Column(Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                dev.raven.mobile.ui.SessionNoticeCard(dev.raven.core.partners.SessionNotice.Paused("Will", 61_000), onAct = {}, onDismiss = {})
                dev.raven.mobile.ui.SessionNoticeCard(dev.raven.core.partners.SessionNotice.Jumped("Will", 1_450_000), onAct = {}, onDismiss = {})
                dev.raven.mobile.ui.SessionNoticeCard(dev.raven.core.partners.SessionNotice.Drift("Will", 12_000, 130_000), onAct = {}, onDismiss = {})
            }
        }
    }

    // Family: the parent PIN, locked titles and a child's limits.
    private fun childState(goodnight: Boolean) = dev.raven.android.family.ChildTime.State(
        "user-1:kids", "Mia", dev.raven.core.family.ChildLimits(), dev.raven.core.family.ChildDay("2026-12-04", watchedMs = 55 * 60_000L),
        if (goodnight) dev.raven.core.family.TimeStatus(35, 0, stopped = true, reason = dev.raven.core.family.StopReason.BEDTIME)
        else dev.raven.core.family.TimeStatus(35, 8, stopped = false, reason = dev.raven.core.family.StopReason.BEDTIME),
        goodnight = goodnight, brightness = 1f,
    )

    @Test fun family() = shoot("phone-family", setup = { c ->
        c.family.setParentPin("2468")
        c.family.setSettings(dev.raven.core.family.TitleLockSettings(aboveAge = 12))
        c.displaySettings.createProfile("user-1", "Mia", "phone")
        c.displaySettings.profiles("user-1").first().first().let { c.childTime.setLimits("user-1:" + it.id, dev.raven.core.family.ChildLimits()) }
    }) { androidx.compose.foundation.layout.Column { dev.raven.mobile.ui.family.FamilySection(it.container, onLeave = {}, startOpen = true) } }

    @Test fun familyChildLimits() = shoot("phone-family-child-limits", wholeScreen = true) {
        dev.raven.mobile.ui.family.ChildLimitsDialog("Mia", dev.raven.core.family.ChildLimits(), onChange = {}, onDismiss = {})
    }

    @Test fun familyHomeCorner() = shoot("phone-family-home-corner") { dev.raven.mobile.ui.family.HomeCorner(childState(goodnight = false).copy(status = dev.raven.core.family.TimeStatus(35, 200, stopped = false, reason = dev.raven.core.family.StopReason.ALLOWANCE))) }

    @Test fun familyGoodnight() = shoot("phone-family-goodnight") { dev.raven.mobile.ui.family.Goodnight(childState(goodnight = true), onAsk = {}) }

    @Test fun familyWarn() = shoot("phone-family-warn") { dev.raven.mobile.ui.family.WarnNote(childState(goodnight = false)) }

    @Test fun familyOneMore() = shoot("phone-family-one-more", wholeScreen = true) { a ->
        val episode = dev.raven.core.model.MediaItem("e6", "Rock pools", dev.raven.core.model.ItemKind.EPISODE, seriesName = "Pebble Bay", seasonNumber = 1, indexNumber = 6, runtimeMs = 11 * 60_000L)
        dev.raven.mobile.ui.family.AskGrownUp(a.container.childTime, a.container.family, dev.raven.android.family.ChildTime.Ask(childState(goodnight = true), episode))
    }

    @Test fun profiles() = shoot("phone-profiles", setup = { c -> c.profiles.setPin("home|kids", null); c.profiles.setPin("home|sam", "1234") }) {
        dev.raven.mobile.ui.ProfilesScreen(it, onOpened = {}, onSignInAgain = {}, onAdd = {})
    }

    private val moviesLibrary = dev.raven.core.model.MediaItem("lib-movies", "Movies", dev.raven.core.model.ItemKind.LIBRARY, collection = dev.raven.core.model.CollectionKind.MOVIES)

    @Test fun browseGrid() = shoot("phone-browse-grid") { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }
    @Test fun browseGridPosterBoard() = shoot("phone-browse-grid-poster-board", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.POSTER_BOARD))
    }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun browseList() = shoot("phone-browse-list", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.LIST, watched = dev.raven.core.pages.WatchFilter.UNWATCHED, genres = listOf("Drama")))
    }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun addToList() = shoot("phone-add-to-list", setup = { c -> c.refreshAccount() }) { a ->
        val film = androidx.compose.runtime.produceState<dev.raven.core.model.MediaItem?>(null) { value = a.server.getItem("m1") }.value
        if (film != null) dev.raven.mobile.ui.AddToListDialog(a, film) {}
    }

    @Test fun album() = shoot("phone-album") { DetailsScreen(it, "al1", null) }

    @Test fun liveTv() = shoot("phone-live-tv") { dev.raven.mobile.ui.LiveTvScreen(it) }

    @Test fun libraryTab() = shoot("phone-library-tab") { MainScreen(it, onSignedOut = {}, startOnLibrary = true) }

    /** The Library page's own order (Shows before Movies) and the Arrange sheet that sets it, with a library hidden. */
    @Test fun libraryArrange() = shoot(
        "phone-library-arrange",
        setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(mobileLibraryOrder = listOf("lib-shows", "lib-movies"))) },
        act = {
            val shows = compose.onNodeWithText("Shows").fetchSemanticsNode().boundsInRoot
            val movies = compose.onNodeWithText("Movies").fetchSemanticsNode().boundsInRoot
            check(shows.top < movies.top || (shows.top == movies.top && shows.left < movies.left)) { "Shows comes first: $shows / $movies" }
            compose.onNodeWithContentDescription("Arrange").performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Show Movies").performClick()
            compose.waitForIdle()
            settle(600)
            val left = compose.onAllNodesWithText("Movies").fetchSemanticsNodes()
            check(left.size == 1) { "Movies is hidden from the page, still listed in the sheet: ${left.map { it.boundsInRoot to it.config }}" }
        },
        wholeScreen = true,
    ) { MainScreen(it, onSignedOut = {}, startOnLibrary = true) }

    @Test fun libraryRecommended() = shoot("phone-library-movies") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies") }

    /** A library's All tab with Home's look: tinted background, pill tabs, the compact bar; Fixed grid keeps them at the top. */
    @Test fun libraryAllFixed() = shoot("phone-library-all-fixed") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    /** Fixed grid, scrolled: the tabs and the bar stay while the posters go under them. */
    @Test fun libraryAllFixedScrolled() = shoot("phone-library-all-fixed-scrolled", act = ::scrollGrid) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    /** Scrolling grid, scrolled: the tabs and the bar have gone up with the posters (the back arrow and name stay). */
    @Test fun libraryAllScrollingScrolled() = shoot(
        "phone-library-all-scrolling-scrolled",
        setup = { c -> c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(gridLayout = dev.raven.core.pages.GridLayout.SCROLLING)) },
        act = ::scrollGrid,
    ) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    /** Scrolling grid at the top: it looks just like the fixed one until it moves. */
    @Test fun libraryAllScrolling() = shoot(
        "phone-library-all-scrolling",
        setup = { c -> c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(gridLayout = dev.raven.core.pages.GridLayout.SCROLLING)) },
    ) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    /** A library's All tab: the top bar's pencil opens Customize on the list, its View (Posters, Artwork, List) on This page. */
    @Test fun libraryAllCustomize() {
        shoot("phone-library-all-customize", act = ::openListCustomize, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        compose.onNodeWithText("View").assertExists()
        compose.onAllNodesWithText("Movies only").onFirst().assertExists()
        compose.onNodeWithText("Full list").performScrollTo().assertExists()
    }

    /** From a library's list, Back goes to the first page: every page's lines, then the list's own view under "Movies only". */
    @Test fun libraryAllCustomizeEveryPage() {
        shoot("phone-library-all-customize-every-page", act = { openListCustomize(); compose.onNodeWithContentDescription("Back").performClick(); settle(700) }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        listOf("Every page", "Style", "Colors").forEach { compose.onNodeWithText(it).assertExists() }
        inSheet("Atmosphere"); inSheet("Movies only"); inSheet("View")
    }

    /** View offers a few first; More views adds the rest, none lost. */
    @Test fun libraryAllCustomizeMoreViews() {
        shoot("phone-library-all-customize-more-views", act = {
            openListCustomize()
            check(compose.onAllNodesWithText("Vortex").fetchSemanticsNodes().isEmpty()) { "the recommended views first" }
            compose.onNodeWithText("More views", substring = true).performScrollTo().performClick()
            settle(400)
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        dev.raven.core.pages.BrowseView.entries.filterNot { it.tvOnly }.forEach { compose.onAllNodesWithText(it.label.let(dev.raven.testing.sayEnglish)).onFirst().assertExists() }
    }

    /** The Steady style's libraries: the first title large, its artwork fading into the page, the rest as posters under it. */
    private fun steadyLibrary(name: String) = shoot(name, setup = { c ->
        c.displaySettings.savePrefs("user-1", dev.raven.core.pages.Styles.pick(dev.raven.core.pages.DisplayPrefs(), dev.raven.core.pages.AppStyle.STEADY))
    }, wholeScreen = true, server = object : dev.raven.core.MediaServer by FakeServer() {
        // The list's first title has artwork, as nearly every title in a real library does.
        override fun backdropUrl(item: MediaItem): String? = FakeServer().let { fake -> fake.backdropUrl(item) ?: fake.backdropUrl(item.copy(id = "m2")) }
        override fun backdropUrl(item: MediaItem, maxWidth: Int): String? = backdropUrl(item)
    }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
    @Test fun librarySteady() = steadyLibrary("phone-library-steady")
    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi") fun librarySteadyLight() = steadyLibrary("phone-library-steady-light")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi") fun librarySteadyTablet() = steadyLibrary("tablet-library-steady")

    /** Artwork picked in Customize: the All tab shows wide artwork at once, saved under the library's own key. */
    @Test fun libraryAllCustomizeArtwork() {
        shoot("phone-library-all-artwork", act = {
            openListCustomize()
            compose.onNodeWithText("Artwork").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Done").performClick()
            compose.waitForIdle()
            settle(1_500)
            compose.waitForIdle()
        }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        compose.onNodeWithText("View").assertDoesNotExist()
        val saved = kotlinx.coroutines.runBlocking { shot!!.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
        check(saved.view == dev.raven.core.pages.BrowseView.ARTWORK) { "Artwork should be saved under browse/lib-movies, was ${saved.view}" }
    }

    /** Composition's pattern sits under the view on This page and is saved with this list's own view. */
    @Test fun libraryAllCustomizePattern() {
        shoot("phone-library-all-customize-pattern", setup = { c ->
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION))
        }, act = {
            openListCustomize()
            compose.onNodeWithText(dev.raven.core.pages.Composition.SPIRAL.label.let(dev.raven.testing.sayEnglish)).performScrollTo().performClick()
            compose.waitForIdle()
            settle(600)
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        compose.onNodeWithText("Pattern").assertExists()
        val saved = kotlinx.coroutines.runBlocking { shot!!.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
        check(saved.composition == dev.raven.core.pages.Composition.SPIRAL) { "the pattern should be saved with this list, was ${saved.composition}" }
    }

    /** The library's name opens its sections in a sheet; choosing All shows it and names it under the name. */
    @Test fun librarySectionsSheet() {
        shoot("phone-library-sections", act = {
            compose.onNodeWithContentDescription("Movies, Recommended").performClick()
            compose.waitForIdle(); settle(800); compose.waitForIdle()
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies") }
        compose.onNodeWithText("SECTIONS").assertExists()
        compose.onNodeWithText("Edit sections").assertExists()
        compose.onNodeWithText("All").performClick()
        compose.waitForIdle(); settle(800); compose.waitForIdle()
        compose.onNodeWithText("SECTIONS").assertDoesNotExist()
        compose.onNodeWithContentDescription("Movies, All").assertExists()
    }

    /** Edit sections: each shown or hidden, moved, renamed, and your own added (the same list the TV arranges). */
    @Test fun libraryEditSections() {
        shoot("phone-library-edit-sections", act = {
            compose.onNodeWithContentDescription("Movies, Recommended").performClick()
            compose.waitForIdle(); settle(800); compose.waitForIdle()
            compose.onNodeWithText("Edit sections").performClick()
            compose.waitForIdle(); settle(800); compose.waitForIdle()
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies") }
        compose.onNodeWithText("Add your own section").assertExists()
        compose.onNodeWithText("Genres").assertExists()
    }

    /** A library's Genres section on the phone: a row per genre, as on the TV. */
    @Test fun libraryGenresSection() = shoot("phone-library-genres") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "genres") }

    /** Home's pinned pages are its sections: "Home" opens them; choosing one shows its rows in Home's place. */
    @Test fun homeSections() {
        shoot("phone-home-sections", setup = { c ->
            c.displaySettings.saveCustomPages("user-1", listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true)))
        }, act = {
            // The title (the nav pill's Home is called "Home" too).
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Home") and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))[0].performClick()
            compose.waitForIdle(); settle(800); compose.waitForIdle()
        }, wholeScreen = true) { MainScreen(it, onSignedOut = {}) }
        compose.onNodeWithText("Kids").performClick()
        compose.waitForIdle(); settle(1_000); compose.waitForIdle()
        compose.onNodeWithContentDescription("Home, Kids").assertExists()
    }

    /** A tablet's library: its sections down the left instead of the sheet. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletLibrarySections() {
        shoot("tablet-library-sections") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies") }
        compose.onNodeWithText("All").assertExists()
        compose.onNodeWithText("Recommended").assertExists()
    }

    /** A tablet's main screen: a rail down the left instead of the floating pill, Home's sections under Home. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletRail() {
        shoot("tablet-rail", setup = { c ->
            c.displaySettings.saveCustomPages("user-1", listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true)))
        }) { MainScreen(it, onSignedOut = {}) }
        compose.onNodeWithText("Kids").assertExists()
        compose.onNodeWithText("Settings").assertExists()
    }

    // ---- Light mode: a phone or tablet set to light (the desktop is always dark). Words on the page take the
    // theme's ink, never fixed white; glass sheets and dialogs stay dark; pictures keep their dark fades. ----

    /** The tablet rail in light mode: its words dark on its pale panel (they were white on cream). */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-notnight-xhdpi")
    fun tabletRailLight() {
        shoot("tablet-rail-light", setup = { c ->
            c.displaySettings.saveCustomPages("user-1", listOf(dev.raven.core.pages.CustomPage("kids", "Kids", pinned = true)))
        }) { MainScreen(it, onSignedOut = {}) }
        compose.onNodeWithText("Kids").assertExists()
        compose.onNodeWithText("Settings").assertExists()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun homeLight() = shoot("phone-home-light") { MainScreen(it) {} }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun libraryLight() = shoot("phone-library-movies-light") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies") }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-notnight-xhdpi")
    fun tabletLibraryLight() = shoot("tablet-library-light") { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun searchLight() = shoot("phone-search-light") { SearchScreen(it, initialQuery = "re", autoFocus = false) }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-notnight-xhdpi")
    fun tabletSettingsLight() = shoot("tablet-settings-light") { SettingsTab(it, onSignedOut = {}) }

    /** A sheet in light mode is the same dark glass, its words light. */
    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun sheetLight() = shoot("phone-sheet-light", wholeScreen = true) {
        dev.raven.mobile.ui.SectionSheet(
            "Films", listOf(dev.raven.core.pages.PageSection("all", dev.raven.core.words.Words.plain("All")), dev.raven.core.pages.PageSection("recommended", dev.raven.core.words.Words.plain("Recommended"))),
            current = "all", onChoose = {}, onEdit = {}, onDismiss = {},
        )
    }

    /**
     * A mouse on a tablet: the pointer over a card shows its Play (read out "Play <title>"); touch
     * never shows it. The card says "Play" to screen readers whatever the pointer does.
     */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletCardHoverPlay() {
        val playable = androidx.compose.ui.test.SemanticsMatcher("has a Play action") { n ->
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { null }.orEmpty().any { it.label == "Play" }
        }
        shoot("tablet-card-hover-play", act = {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Play ", substring = true)).assertCountEquals(0)
            compose.onAllNodes(playable).onFirst().performMouseInput { moveTo(center) }
            compose.waitForIdle()
            settle(400)
        }) { MainScreen(it, onSignedOut = {}) }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Play ", substring = true)).onFirst().assertExists()
    }

    /**
     * A library's sliders (tinted while a filter is on, no count) open one sheet with the count, the filters that are on as chips, then the
     * parts with what each is set to; tapping one shows its choices in its place.
     */
    @Test fun librarySortAndFilter() {
        shoot("phone-library-sort-filter", setup = { c ->
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(watched = dev.raven.core.pages.WatchFilter.UNWATCHED))
        }, act = {
            compose.onNode(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription("Sort, filters and view")).or(androidx.compose.ui.test.hasContentDescription("Sort, filters and view")) and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Filters on")).assertExists()
            compose.onAllNodesWithText("Filters ·", substring = true).assertCountEquals(0)
            compose.onNodeWithContentDescription("Sort, filters and view").performClick()
            compose.waitForIdle(); settle(800); compose.waitForIdle()
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        compose.onNodeWithText("Sort by").assertExists()
        compose.onNodeWithText("Order").assertExists()
        compose.onNodeWithText("Clear filters").assertExists()
        compose.onNodeWithContentDescription("Remove Unwatched").assertExists()
    }

    /** A part of Sort & filter, tapped on a phone: its choices in the parts' place, Back (the arrow) to the parts again. */
    @Test fun librarySortAndFilterPart() {
        shoot("phone-library-sort-filter-part", act = {
            compose.onNodeWithContentDescription("Sort, filters and view").performClick()
            compose.waitForIdle(); settle(800)
            compose.onNodeWithText("Quality").performClick()
            compose.waitForIdle(); settle(300)
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        // Quality as decades: Any, then highest first.
        fun y(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        check(y("4K") < y("HD and up")) { "quality goes highest first" }
        compose.onAllNodesWithText("Sort by").assertCountEquals(0)
        compose.onNodeWithContentDescription("All sort and filter options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sort by").assertExists()
    }

    /** A tablet's Sort & filter: the parts on the left, the chosen part's choices beside them. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletSortAndFilter() {
        shoot("tablet-library-sort-filter", setup = { c ->
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(watched = dev.raven.core.pages.WatchFilter.UNWATCHED, genres = listOf("Drama")))
        }, act = {
            compose.onNodeWithContentDescription("Sort, filters and view").performClick()
            compose.waitForIdle(); settle(800)
            compose.onNodeWithText("Watched").performClick()
            compose.waitForIdle(); settle(300)
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        compose.onNodeWithText("In progress").assertExists()
        compose.onNodeWithText("Sort by").assertExists()
    }

    /** Sorted by rating: the jump strip's few stops ("9+" to "<5") in bigger type, inside the same slim strip. */
    @Test fun libraryRatingJumpStrip() {
        shoot("phone-library-rating-jump-strip", setup = { c ->
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(sort = dev.raven.core.pages.QuerySort.RATING, descending = true))
        }, act = ::pointerAtEdge) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        val label = compose.onAllNodesWithText("9+", useUnmergedTree = true).fetchSemanticsNodes().first()
        val stop = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Rated 9 and up")).fetchSemanticsNodes().first()
        check(label.size.height >= 50 && label.boundsInRoot.width <= stop.boundsInRoot.width) { "bigger type, inside the strip: label ${label.boundsInRoot}, stop ${stop.boundsInRoot}" }
    }

    /** A mouse near the right edge keeps the jump strip there. */
    private fun pointerAtEdge() {
        compose.onRoot().performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(width - 20f, height / 2f)) }
        settle(600)
    }

    /** The letters over the posters: gone once the list has rested, back while it moves (or a mouse is near). */
    @Test fun libraryLetters() {
        val letter = androidx.compose.ui.test.hasContentDescription("Q")
        shoot("phone-library-letters", act = {
            compose.onAllNodes(letter).assertCountEquals(0)
            pointerAtEdge()
            compose.onNode(letter).assertExists()
        }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
    }

    private fun openListCustomize() {
        compose.onNodeWithContentDescription("Sort, filters and view").performClick()
        compose.waitForIdle()
        settle(1_000)
        compose.onNodeWithText("View").performScrollTo().performClick()
        compose.waitForIdle()
        settle(1_000)
        compose.waitForIdle()
    }

    private fun scrollGrid() {
        compose.onNode(androidx.compose.ui.test.hasScrollAction()).performTouchInput { swipeUp(startY = centerY + 300f, endY = centerY - 300f, durationMillis = 600) }
        settle(1_500)
    }

    /** The drawn views on the phone: Vortex, Volumes and Collage (genre lines), filling the page under the bar. */
    @Test fun browseVortex() = shoot("phone-browse-vortex", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.VORTEX))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun browseVolumes() = shoot("phone-browse-volumes", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.VOLUMES))
    }, act = { settle(1_800) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun browseCollage() = shoot("phone-browse-collage", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COLLAGE))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /**
     * A sliding pattern after a swipe: tapping the chosen title opens the one chosen now. (The tap used
     * to keep the title chosen when the view first appeared, so it opened the one before the swipe.)
     */
    @Test fun compositionTapOpensTheTitleChosenNow() {
        val opened = mutableListOf<String>()
        lateinit var titles: List<dev.raven.core.model.MediaItem>
        shoot("phone-composition-tap-after-swipe", setup = { c ->
            titles = c.server.queryPage(dev.raven.core.pages.ItemQuery(libraryId = "lib-movies"), 0, 20).first
        }, act = {
            settle(800)
            compose.onRoot().performTouchInput { swipeLeft(startX = centerX + 150f, endX = centerX - 150f, durationMillis = 400) }
            settle(1_200)
            // The chosen title fills the big square across the top.
            compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height * 0.22f)) }
            settle(400)
        }) { a ->
            val type = MaterialTheme.typography
            dev.raven.showviews.SharedShowView(
                dev.raven.core.pages.BrowseView.COMPOSITION,
                dev.raven.showviews.ShowSource(
                    titles, a.server, titleOf = { it.name }, overviewOf = { null },
                    onOpen = { opened += it.id }, onPlay = {}, onNeedMore = {}, complete = true,
                    composition = dev.raven.core.pages.Composition.SPIRAL,
                ),
                dev.raven.showviews.ShowStyle(type.headlineSmall, type.titleMedium, type.bodyMedium, type.labelMedium, Color(0xFFE8A33D)),
                dev.raven.showviews.ShowHost(backHandler = { _, _ -> }),
                Modifier.fillMaxSize(),
            )
        }
        check(opened.isNotEmpty() && opened.last() != titles[0].id) { "after the swipe the tap should open the title chosen now, not the first; opened $opened (first ${titles[0].id})" }
    }

    /**
     * Collage's lightbox held upright: the picture above its name, facts and buttons (not squeezed
     * beside it), and tapping the picture opens the title.
     */
    @Test fun collageLightboxUpright() {
        val opened = mutableListOf<String>()
        lateinit var titles: List<dev.raven.core.model.MediaItem>
        shoot("phone-collage-lightbox", setup = { c ->
            titles = c.server.queryPage(dev.raven.core.pages.ItemQuery(libraryId = "lib-movies"), 0, 20).first
        }, act = {
            settle(1_000)
            // The chosen picture sits in the middle: a tap on it opens the lightbox.
            compose.onRoot().performTouchInput { click(center) }
            settle(800)
            compose.onNodeWithText("Details").assertExists()
            // The lightbox's name is the lowest one: under the picture, from the left edge (not squeezed beside it).
            val words = compose.onAllNodesWithText(titles[0].name).fetchSemanticsNodes().maxBy { it.boundsInRoot.top }.boundsInRoot
            check(words.left < 200f && words.top > 1_000f) { "the name should sit under the picture, got $words" }
        }) { a ->
            val type = MaterialTheme.typography
            dev.raven.showviews.SharedShowView(
                dev.raven.core.pages.BrowseView.COLLAGE,
                dev.raven.showviews.ShowSource(
                    titles, a.server, titleOf = { it.name }, overviewOf = { null },
                    onOpen = { opened += it.id }, onPlay = {}, onNeedMore = {}, complete = true,
                ),
                dev.raven.showviews.ShowStyle(type.headlineSmall, type.titleMedium, type.bodyMedium, type.labelMedium, Color(0xFFE8A33D)),
                dev.raven.showviews.ShowHost(backHandler = { _, _ -> }),
                Modifier.fillMaxSize(),
            )
        }
        // The picture, upright, in the top part of the screen.
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height * 0.3f)) }
        compose.waitForIdle()
        check(opened == listOf(titles[0].id)) { "tapping the lightbox's picture should open its title, opened $opened" }
    }

    /** Collage's lines are chosen in the list's Customize, under the view: what they can join, and the one picked is saved for this list. */
    @Test fun collageLines() {
        shoot("phone-collage-lines", setup = { c ->
            c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COLLAGE))
        }, act = {
            settle(1_000)
            openListCustomize()
            compose.onNodeWithText("Shared director").performScrollTo().performClick()
            compose.waitForIdle()
            settle(800)
        }, wholeScreen = true) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }
        val saved = kotlinx.coroutines.runBlocking { shot!!.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
        compose.onAllNodes(androidx.compose.ui.test.hasText("Lines: Shared director"), useUnmergedTree = true).assertCountEquals(1)
        check(saved.collageLines == dev.raven.core.pages.CollageLines.DIRECTOR) { "the lines picked are saved for this list, was ${saved.collageLines}" }
    }

    /** Settings → Device backup → Saved backups: Save files "1_<date>" under This device, locked; Unlock turns into Delete, which asks first. */
    @Test fun savedBackups() {
        shoot("phone-saved-backups", act = {
            settle(800)
            compose.onNodeWithText("Save").performScrollTo().performClick()
            compose.waitForIdle(); settle(1_200); compose.waitForIdle()
            compose.onNodeWithText("This device · Phone or tablet").assertExists()
            compose.onNodeWithText("Locked", substring = true).assertExists()
            compose.onNodeWithText("Unlock").performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Delete").performScrollTo().performClick()
            compose.waitForIdle(); settle(400)
        }, wholeScreen = true) { a -> androidx.compose.foundation.lazy.LazyColumn { item { dev.raven.mobile.ui.DeviceBackupSection(a.container.backups) } } }
        compose.onNodeWithText("cannot be recovered", substring = true).assertExists()
        val saved = kotlinx.coroutines.runBlocking { shot!!.backups.savedBackups() }
        check(saved.size == 1 && saved[0].slot == 1) { "one saved backup in slot 1: $saved" }
    }

    /** A settings file that was damaged, with nothing to replace it: what became of it is said once. */
    @Test fun settingsRepaired() {
        val folder = java.io.File(compose.activity.cacheDir, "repair").apply { deleteRecursively(); mkdirs() }
        val stores = listOf("display", "playback", "session", "search", "plugins", "profiles", "backup").map { name ->
            val file = java.io.File(folder, "$name.preferences_pb")
            if (name == "profiles" || name == "session") file.writeBytes(ByteArray(64) { 0xFF.toByte() })
            dev.raven.android.storage.settingsFile(file.absolutePath)
        }
        val repairs = dev.raven.android.backup.SettingsRepairs(dev.raven.android.AppStores(stores[0], stores[1], stores[2], stores[3], stores[4], stores[5], stores[6]))
        shoot("phone-settings-repaired", act = {
            compose.onNodeWithText("Profile PINs", substring = true).assertExists()
        }, wholeScreen = true) { _ -> dev.raven.mobile.ui.SettingsRepairPrompt(repairs) }
    }

    /** Corridor, Panes and Pavement on the phone (held upright). */
    @Test fun browseCorridor() = shoot("phone-browse-corridor", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.CORRIDOR))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun browsePanes() = shoot("phone-browse-panes", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.PANES))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Hierarchical, upright: the large title across the top, two medium, eight small in two rows. */
    @Test fun browseComposition() = shoot("phone-browse-composition", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Rule of thirds, upright: nine posters three by three. */
    @Test fun browseCompositionThirds() = shoot("phone-browse-composition-thirds", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.THIRDS))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Dynamic symmetry, upright: the largest poster in the middle, four at the crossings, one above and one below. */
    @Test fun browseCompositionSymmetry() = shoot("phone-browse-composition-symmetry", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.DYNAMIC_SYMMETRY))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Diagonal phi, upright: the list down the diagonal, the chosen title largest in the middle. */
    @Test fun browseCompositionDiagonal() = shoot("phone-browse-composition-diagonal", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.DIAGONAL_PHI))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Golden triangle, upright: the chosen title low on the left, the next ones climbing the diagonal. */
    @Test fun browseCompositionTriangle() = shoot("phone-browse-composition-triangle", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.GOLDEN_TRIANGLE))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Phi grid, upright: the chosen poster in the middle, its neighbours in the corners above and below. */
    @Test fun browseCompositionPhi() = shoot("phone-browse-composition-phi", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.PHI_GRID))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Composition, Fibonacci spiral, upright: the chosen title in the square across the top, the next ones winding inward below. */
    @Test fun browseCompositionSpiral() = shoot("phone-browse-composition-spiral", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.COMPOSITION, composition = dev.raven.core.pages.Composition.SPIRAL))
    }, act = { settle(1_500) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    @Test fun browsePavement() = shoot("phone-browse-pavement", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.PAVEMENT))
    }, act = { settle(1_800) }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /** Sorted by release: the strip down the side is decades; the sliders' sheet names the view. */
    @Test fun browseJumpDecades() = shoot("phone-browse-decades", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.VORTEX, sort = dev.raven.core.pages.QuerySort.RELEASE_DATE, descending = true))
    }, act = {
        settle(1_500)
        assert(compose.onAllNodes(androidx.compose.ui.test.hasText("2010s"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "decades on the strip" }
        compose.onNodeWithContentDescription("Sort, filters and view").performClick()
        settle(1_000)
        assert(compose.onAllNodes(androidx.compose.ui.test.hasText("Vortex"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "the view, named" }
        androidx.test.espresso.Espresso.pressBack()
        settle(1_000)
    }) { dev.raven.mobile.ui.LibraryScreen(it, "lib-movies", startSection = "all") }

    /** A keyboard's ] moves to the next view (iPad, desktop). */
    @Test fun browseBracketChangesView() {
        shoot("phone-browse-bracket", act = {
            settle(800)
            compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.RightBracket) }
            settle(800)
        }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }
        val next = dev.raven.core.pages.BrowseView.entries.filterNot { it.tvOnly }.let { it[(it.indexOf(dev.raven.core.pages.BrowseView.GRID) + 1) % it.size] }
        val saved = kotlinx.coroutines.runBlocking { shot!!.displaySettings.view("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions()).first() }
        check(saved.view == next) { "now ${saved.view}, not $next" }
    }

    @Test fun browseArtwork() = shoot("phone-browse-artwork", setup = { c ->
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.ARTWORK))
    }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    /**
     * The Watching together row shows as soon as it's loaded, before the app has heard from the
     * Companion this run (it only exists where the server has watch groups): it used to wait for that.
     */
    @Test fun togetherRowBeforeTheCompanionAnswers() = shoot("phone-together-row-early") { a ->
        check(a.container.companion.value == null) { "the Companion hasn't answered yet" }
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = a.server.homeRows() }.value
        val cw = rows.firstOrNull { it.key == dev.raven.core.rows.ContinueAndNext.KEY } ?: return@shoot
        val together = cw.copy(key = dev.raven.core.partners.TogetherRow.KEY, title = dev.raven.core.partners.TogetherRow.TITLE)
        dev.raven.mobile.ui.TogetherHost(a, dev.raven.mobile.ui.togetherRowOn(a)) {
            androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp)) {
                dev.raven.mobile.ui.CinematicRow(together, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), a)
            }
        }
    }

    /** A Home row drawn in [style], under Continue Watching as on the real Home. */
    @Composable
    private fun StyledRow(a: AppActions, style: dev.raven.core.rows.RowStyle) {
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = a.server.homeRows() }.value
        androidx.compose.foundation.layout.Column(Modifier.padding(top = 24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(28.dp)) {
            rows.firstOrNull { it.key == dev.raven.core.rows.ContinueAndNext.KEY }?.let { dev.raven.mobile.ui.CinematicRow(it, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, showTitles = true), a, onDisplay = {}) }
            rows.firstOrNull { it.key.startsWith("home/latest/") }?.let { dev.raven.mobile.ui.CinematicRow(it, dev.raven.core.rows.RowDisplay(style), a, onDisplay = {}) }
        }
    }

    /** Artwork with its cards hidden as the top row of Home: the whole screen is the first title. */
    @Composable
    private fun CardsHidden(a: AppActions, display: dev.raven.core.rows.RowDisplay = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.WIDE, cards = false)) {
        val rows = androidx.compose.runtime.produceState<List<dev.raven.core.rows.MediaRow>>(emptyList()) { value = a.server.homeRows() }.value
        rows.firstOrNull { it.key.startsWith("home/latest/") }?.let { dev.raven.mobile.ui.CinematicRow(it, display, a, onDisplay = {}) }
    }

    /** A cards-hidden row keeps its place across opening a title and coming Back (the page leaves and returns as the back stack does). */
    @Test fun cardsHiddenKeepsPlaceAfterBack() {
        val shown = androidx.compose.runtime.mutableStateOf(true)
        shoot("phone-cards-hidden-back", act = {
            settle(800)
            compose.onRoot().performTouchInput { swipeLeft(startX = width * 0.9f, endX = width * 0.1f, durationMillis = 300) }
            settle(1_000)
            compose.onNodeWithText("2 / ", substring = true).assertExists()
            compose.runOnIdle { shown.value = false }
            settle(400)
            compose.runOnIdle { shown.value = true }
            settle(1_200)
            compose.onNodeWithText("2 / ", substring = true).assertExists()
        }) { a ->
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (shown.value) holder.SaveableStateProvider("home") { CardsHidden(a) }
        }
    }

    @Test fun cardsHiddenRow() = shoot("phone-row-cards-hidden") { CardsHidden(it) }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun cardsHiddenRowLandscape() = shoot("phone-row-cards-hidden-land") { CardsHidden(it) }

    /** A row saved as Full Showcase before it was retired shows as Artwork with its cards hidden. */
    @Test fun savedFullShowcaseRow() = shoot("phone-row-saved-full-showcase") { CardsHidden(it, dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FULL_SHOWCASE)) }

    @Test @Config(qualifiers = "w411dp-h1000dp-night-xxhdpi")
    fun filmStripRow() = shoot("phone-row-film-strip") { StyledRow(it, dev.raven.core.rows.RowStyle.FILM_STRIP) }

    @Test @Config(qualifiers = "w411dp-h1100dp-night-xxhdpi")
    fun lightningRow() = shoot("phone-row-lightning") { StyledRow(it, dev.raven.core.rows.RowStyle.LIGHTNING) }

    @Test @Config(qualifiers = "w411dp-h1050dp-night-xxhdpi")
    fun cressidaRow() = shoot("phone-row-cressida") { StyledRow(it, dev.raven.core.rows.RowStyle.CRESSIDA) }

    @Test fun speedCheck() = shoot("phone-speed-check") { a -> dev.raven.mobile.ui.SpeedCheckDialog(a) {} }

    /** The watched marks log: read, copied or saved, and taken along by a problem report. */
    @Test fun watchLog() {
        lateinit var container: dev.raven.android.AppContainer
        shoot("phone-watch-log", setup = { c ->
            container = c
            val server = c.server as dev.raven.testing.FakeServer
            server.companionFeatures += dev.raven.core.diagnostics.WatchLog.FEATURE
            c.refreshCompanionForTests()
            server.watchLogLines = listOf(
                dev.raven.core.diagnostics.WatchLogEntry(1_798_405_200_000, "said", "i", "The Night Reel S1:E4", groups = listOf("Movie Night"), before = dev.raven.core.model.UserState(played = false, positionMs = 0)),
                dev.raven.core.diagnostics.WatchLogEntry(1_798_408_800_000, "stopped", "i", "The Night Reel S1:E4", "Living Room", "Raven", positionMs = 3_000_000, completed = true, flag = "aftergroup"),
            )
        }) { a -> dev.raven.mobile.ui.WatchLogDialog(a.container) {} }
        compose.onNodeWithText("Copy").assertExists()
        compose.onNodeWithText("Save to a file").assertExists()
        val report = kotlinx.coroutines.runBlocking { container.problemReport(note = "", crash = false) }
        check("for Movie Night" in container.problemReportText(report)) { "the report takes the log along" }
    }

    /** The off-site backup set up: nothing is sent until everything is filled in and the passphrases match. */
    @Test fun offsiteSetUp() {
        lateinit var server: dev.raven.testing.FakeServer
        shoot("phone-offsite-set-up", setup = { c -> server = c.server as dev.raven.testing.FakeServer }) { dev.raven.mobile.ui.OffsiteScreen(it) }
        fun type(field: String, text: String) { compose.onNodeWithText(field).performScrollTo().performTextReplacement(text); settle(200) }
        type("Repository (owner/name)", "sam/raven-backup")
        type("Token", "github_pat_1")
        type("Passphrase", "correct horse battery")
        type("Repeat the passphrase", "correct horse")
        compose.onNodeWithText("The passphrases do not match.").assertExists()
        compose.onNodeWithText("Start backing up").assertIsNotEnabled()
        type("Repeat the passphrase", "correct horse battery")
        server.offsiteAnswer = { dev.raven.core.admin.OffsiteStatus("sam/raven-backup", failedAtMs = 1_798_510_000_000, problem = dev.raven.core.words.Words.plain("This repository is public.")) }
        compose.onNodeWithText("Start backing up").performScrollTo().performClick()
        settle(500)
        check(server.offsiteAsked == listOf("connect sam/raven-backup github_pat_1 correct horse battery")) { server.offsiteAsked }
        compose.onNodeWithText("This repository is public.").assertExists()
    }

    /** A backup restored: opened with its passphrase, what's in it shown, then restored and the server restarted. */
    @Test fun offsiteRestore() {
        lateinit var server: dev.raven.testing.FakeServer
        val file = dev.raven.core.admin.OffsiteFile(4, 1_798_510_000_000, 3_400_000)
        val on = dev.raven.core.admin.OffsiteStatus("sam/raven-backup", last = file, nextAtMs = 1_799_110_000_000)
        shoot("phone-offsite-opened", setup = { c ->
            server = c.server as dev.raven.testing.FakeServer
            server.offsiteStatus = on
            server.offsiteOnGitHub = listOf(file)
            server.offsiteAnswer = { what ->
                when {
                    what.startsWith("open") -> on.copy(opened = dev.raven.core.admin.OpenedBackup(file.atMs, listOf(
                        dev.raven.core.admin.BackedUpPerson("Sam", dev.raven.core.admin.BackedUpPerson.Here.RENAMED),
                        dev.raven.core.admin.BackedUpPerson("Kim", dev.raven.core.admin.BackedUpPerson.Here.MISSING),
                    )))
                    what.startsWith("restore") -> on.copy(restartNeeded = true)
                    else -> on
                }
            }
        }, act = {
            compose.onNode(androidx.compose.ui.test.isRoot()).captureRoboImage("build/outputs/roborazzi/phone-offsite.png")
            compose.onNodeWithText("Restore…").performScrollTo().performClick()
            settle(500)
            compose.onNodeWithText("Passphrase").performTextReplacement("correct horse battery")
            settle(200)
            compose.onNodeWithText("Open").performClick()
            settle(500)
        }) { dev.raven.mobile.ui.OffsiteScreen(it) }
        compose.onNodeWithText("New accounts of the same name, which take over the data: Sam").assertExists()
        compose.onNodeWithText("Restore").performScrollTo().performClick()
        settle(500)
        compose.onNodeWithText("Restart now").performScrollTo().performClick()
        settle(500)
        compose.onNodeWithText("The server is restarting. This takes a minute or two.").assertExists()
        // Accounts are new here: watchlists and settings come along unless switched off.
        check(server.offsiteAsked == listOf("open 4 correct horse battery", "restore true", "restart")) { server.offsiteAsked }
    }

    /** Restore my marks: the copies, then what one would change, then restored. */
    @Test fun restoreMarks() {
        lateinit var server: dev.raven.testing.FakeServer
        shoot("phone-restore-marks", setup = { c ->
            server = c.server as dev.raven.testing.FakeServer
            server.marks = dev.raven.core.diagnostics.MarksCopies(
                listOf(
                    dev.raven.core.diagnostics.MarksCopy("2", 1_798_600_000_000, true, 1_640, 3, 31),
                    dev.raven.core.diagnostics.MarksCopy("1", 1_798_510_000_000, false, 1_204, 12, 30),
                ),
                left = listOf(dev.raven.core.diagnostics.MarksLeft("old", "Sam", 1_798_400_000_000)),
            )
            server.marksWork = { job ->
                if (job.stage == dev.raven.core.diagnostics.MarksJob.Stage.LOOKING) job.copy(stage = dev.raven.core.diagnostics.MarksJob.Stage.READY, total = 440, changes = dev.raven.core.diagnostics.MarksChanges(watched = 2, unwatched = 436, resume = 2, played = 3))
                else job.copy(stage = dev.raven.core.diagnostics.MarksJob.Stage.DONE, total = 440, done = 440)
            }
        }) { a -> dev.raven.mobile.ui.RestoreMarksDialog(a.container) {} }
        compose.onNodeWithText("Restore").assertDoesNotExist()
        compose.onNodeWithText("1204 watched · 12 part-way · 30 favorites").performClick()
        settle(500)
        compose.onNodeWithText("Marked unwatched again: 436").assertExists()
        compose.onNodeWithText("Left as they are, played since: 3").assertExists()
        compose.onNodeWithText("Restore").performClick()
        settle(500)
        compose.onNodeWithText("Your marks are restored.").assertExists()
        check(server.marks.job?.copyId == "1")
    }

    /** "Why is Watched slow?": the plugin that holds every save up, named. */
    @Test fun watchTiming() {
        shoot("phone-watch-timing", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).watchTiming = dev.raven.core.diagnostics.WatchTimingReport(
                supported = true, running = false, endsAtMs = 0,
                presses = listOf(1900.0, 2100.0, 2000.0).map { dev.raven.core.diagnostics.TimedPress(0, true, it) },
                saves = List(3) { dev.raven.core.diagnostics.TimedSave(0, "Raven", "TogglePlayed", 1810.0, emptyList()) },
                listeners = listOf(dev.raven.core.diagnostics.ListenerSummary("Trakt (ServerEntryPoint)", 3, 1800.0, 2000.0), dev.raven.core.diagnostics.ListenerSummary("Jellyfin (UserDataChangeNotifier)", 3, 0.2, 0.3)),
            )
        }) { a -> dev.raven.mobile.ui.WatchTimingDialog(a) {} }
        compose.onAllNodesWithText("Trakt (ServerEntryPoint) takes about 1.8 s", substring = true).onFirst().assertExists()
    }
    @Test fun queryAnalyzer() = shoot("phone-query-analyzer") { a -> dev.raven.mobile.ui.QueryAnalyzerScreen(a) }

    @Test fun addToLists() = shoot("phone-add-to-lists") { a ->
        dev.raven.mobile.ui.AddToListDialog(a, dev.raven.core.model.MediaItem("m1", "Raven", dev.raven.core.model.ItemKind.MOVIE)) {}
    }

    /** The figurative inks large, to judge their detail. */
    @Test @Config(qualifiers = "w411dp-h1850dp-night-xxhdpi")
    fun cressidaFigures() = shoot("phone-cressida-figures") { a ->
        val films = androidx.compose.runtime.produceState<List<dev.raven.core.model.MediaItem>>(emptyList()) { value = a.server.homeRows().first { it.key.startsWith("home/latest/") }.items }.value
        if (films.isEmpty()) return@shoot
        val inks = listOf(dev.raven.core.rows.CressidaInk.WESTERN_DRAGON, dev.raven.core.rows.CressidaInk.DRAGON, dev.raven.core.rows.CressidaInk.PHOENIX, dev.raven.core.rows.CressidaInk.FLAMES, dev.raven.core.rows.CressidaInk.SONGBIRD, dev.raven.core.rows.CressidaInk.CONSTELLATION)
        androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            inks.chunked(2).forEachIndexed { r, pair ->
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    pair.forEachIndexed { i, ink ->
                        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                            Text(dev.raven.testing.sayEnglish(ink.label), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
                            dev.raven.mobile.ui.CressidaCard(films[(r * 2 + i) % films.size], a, "fig-${ink.name}", dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, ink = ink), Modifier.fillMaxWidth().height(420.dp))
                        }
                    }
                    if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    /** Every Cressida ink, two to a row, on real cards. */
    @Test @Config(qualifiers = "w411dp-h2700dp-night-xxhdpi")
    fun cressidaInks() = shoot("phone-cressida-inks") { a ->
        val films = androidx.compose.runtime.produceState<List<dev.raven.core.model.MediaItem>>(emptyList()) { value = a.server.homeRows().first { it.key.startsWith("home/latest/") }.items }.value
        if (films.isEmpty()) return@shoot
        androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            dev.raven.core.rows.CressidaInk.entries.chunked(2).forEachIndexed { r, pair ->
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    pair.forEachIndexed { i, ink ->
                        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                            Text(dev.raven.testing.sayEnglish(ink.label), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
                            dev.raven.mobile.ui.CressidaCard(films[(r * 2 + i) % films.size], a, "ink-${ink.name}", dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, ink = ink), Modifier.fillMaxWidth().height(300.dp))
                        }
                    }
                }
            }
        }
    }

    @Test fun inkColourDialog() = shoot("phone-ink-colour") {
        dev.raven.mobile.ui.InkColourDialog(dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, inkTint = dev.raven.core.rows.InkTint.CUSTOM, inkArgb = 0xFF3FC6A0L), onSave = {}, onDismiss = {})
    }

    /** A dialog in Poster board: square, with the theme's thick outline round the dark glass. */
    @Test fun inkColourDialogPosterBoard() = shoot("phone-ink-colour-poster-board", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.POSTER_BOARD))
    }) {
        dev.raven.mobile.ui.InkColourDialog(dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.CRESSIDA, inkTint = dev.raven.core.rows.InkTint.CUSTOM, inkArgb = 0xFF3FC6A0L), onSave = {}, onDismiss = {})
    }

    @Test fun remote() = shoot("phone-remote") { dev.raven.mobile.ui.RemoteScreen(it, "s1") }

    /**
     * Raven on a TV: Choose for it and Type at the top; with the arrows (or nothing playing) Go to
     * Home, Search or a library. Each sends its command to that TV.
     */
    @Test
    fun remoteChoosesForTheTv() {
        lateinit var server: FakeServer
        shoot("phone-remote-choose") { a -> server = a.server as FakeServer; dev.raven.mobile.ui.RemoteScreen(a, "s1") }
        compose.onNodeWithText("Choose for Living room TV").assertExists()
        compose.onNodeWithText("Arrows").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-remote-goto.png")
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()
        settle(500)
        check("s1:GoToSearch" in server.commandsSent) { server.commandsSent.toString() }
        compose.onNodeWithText("Choose for Living room TV").performClick()
        compose.waitForIdle()
        check(dev.raven.mobile.ui.ChooseForTv.target.value?.sessionId == "s1")
        dev.raven.mobile.ui.ChooseForTv.done()
    }

    /** The remote's Live Group Session card with none going: Start one hosted on the TV, who first (then what, by choosing). */
    @Test fun remoteSessionStart() = shoot("phone-remote-session-start", setup = { c ->
        (c.server as FakeServer).companionFeatures += "sessions"
        c.refreshCompanionForTests()
    }, act = {
        compose.onNodeWithText("Start a Live Group Session").performClick()
        compose.waitForIdle()
    }) { a -> androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) { dev.raven.mobile.ui.RemoteSessionCard(a, "s1", "Living room TV") } }

    /** The remote's Chat card while the TV plays something with group chat: which conversation (with Turn off), the last messages, the quick lines, emoji button and message box. Sent through the TV. */
    @Test fun remoteChat() {
        val sent = mutableListOf<dev.raven.core.remote.RemoteChatDo>()
        val state = dev.raven.core.remote.RemoteChatState(
            "tv1", "s1e2", on = true, line = "Chat · Will",
            recent = listOf(
                dev.raven.core.remote.RemoteChatState.Line("Will", "0:04", "The opening shot!"),
                dev.raven.core.remote.RemoteChatState.Line("Will", "0:06", "😱", reaction = true),
                dev.raven.core.remote.RemoteChatState.Line("Me", "0:09", "I called it.", userId = "user-1"),
                dev.raven.core.remote.RemoteChatState.Line("Suzy", "0:12", "You always say that", userId = "user-3"),
            ),
            emojis = listOf("👻") + dev.raven.core.companion.QUICK_REACTIONS, replies = listOf(dev.raven.core.remote.RemoteChatState.Replies("For this", listOf("Iris!", "The Projectionist!")), dev.raven.core.remote.RemoteChatState.Replies("Reactions", listOf("No way!", "Called it", "So good"))),
        )
        shoot("phone-remote-chat") { a -> androidx.compose.runtime.CompositionLocalProvider(dev.raven.mobile.ui.LocalAppContainer provides a.container) { androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) { dev.raven.mobile.ui.RemoteChatCard(state, "Living room TV") { sent += it } } } }
        compose.onNodeWithText("You · 0:09").assertExists()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Quick replies")).performClick()
        settle(400)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-remote-chat-replies.png")
        compose.onNodeWithText("Iris!").performClick()
        compose.onNodeWithText("Turn off").performClick()
        check(sent == listOf(dev.raven.core.remote.RemoteChatDo(dev.raven.core.remote.RemoteChatDo.Kind.TEXT, text = "Iris!"), dev.raven.core.remote.RemoteChatDo(dev.raven.core.remote.RemoteChatDo.Kind.TURN, on = false))) { sent.toString() }
    }

    /** A session of a dozen on a phone held upright: everyone fits, on two lines; once some react, only they show. */
    @Test fun sessionPeopleDozen() {
        val names = listOf("Will", "Suzy", "Frank", "Tommy", "Jane", "Alexandria", "Kim", "Marcus", "Priya", "Oliver", "Beatriz", "Sam")
        val dozen = names.mapIndexed { i, n -> dev.raven.core.partners.SessionPerson("person-$i", n) }
        val scene = dev.raven.showviews.SessionScene().apply { people = dozen }
        shoot("phone-session-people-dozen") { a ->
            Box(Modifier.fillMaxSize().background(Color(0xFF203040))) { SessionScenePeople(scene, "s", a.container, { true }) }
        }
        names.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.runOnUiThread { dozen.take(9).forEach { scene.react(it, "😂", 1_000) }; scene.react(dozen[9], "😮", 1_000) }
        settle(1_200)
        compose.onNodeWithText("Will, Suzy and 7 others").assertIsDisplayed()
        compose.onNodeWithText("Sam").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-session-reactions.png")
    }

    /** In a Live Group Session the card has reactions to send with one press, and those that fill the screen. */
    @Test fun remoteChatInSession() {
        val sent = mutableListOf<dev.raven.core.remote.RemoteChatDo>()
        val state = dev.raven.core.remote.RemoteChatState("tv1", "s1e2", on = true, line = "Chat · Will", emojis = dev.raven.core.companion.QUICK_REACTIONS, session = true)
        shoot("phone-remote-chat-session") { androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) { dev.raven.mobile.ui.RemoteChatCard(state, "Living room TV") { sent += it } } }
        compose.onNodeWithText("Fill the screen").assertExists()
        compose.onNodeWithText("❤️").performClick()
        compose.onNodeWithText("😮").performClick()
        check(sent.map { it.text } == listOf("❤️❤️", "😮")) { sent.toString() }
    }

    /** One the TV hosts, gathering: who it waits for, and the starter's Start now and End for everyone. */
    @Test fun remoteSessionGathering() {
        lateinit var server: FakeServer
        shoot("phone-remote-session", setup = { c ->
            server = c.server as FakeServer
            server.companionFeatures += "sessions"
            server.watchSessionState = server.sampleSession(state = dev.raven.core.partners.GroupWatchSession.WAITING, startedByMe = true)
            c.refreshCompanionForTests()
        }) { a -> androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) { dev.raven.mobile.ui.RemoteSessionCard(a, "s1", "Living room TV") } }
        compose.onNodeWithText("Start now").assertExists()
        compose.onNodeWithText("End for everyone").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("End it for everyone?").assertExists()
    }

    /** Someone's ask to watch together, for later: who, what, when, and "Start it at …" (this user hosts it). */
    @Test fun watchAskQuestion() = shoot("phone-watch-ask", wholeScreen = true) {
        dev.raven.mobile.ui.WatchAskDialog(dev.raven.core.partners.WatchAsk("a1", "g1", "s1e2", "S1:E2", "The Night Reel", "Will", false, 1_000_000L + 30 * 60_000L, dev.raven.core.partners.WatchAsk.OPEN, null, false, emptyList(), 1_000_000L), onStart = {}, onNotNow = {})
    }

    /** "Ask Will to watch together": when (now, or the postpone steps). */
    @Test fun watchAskWhen() = shoot("phone-watch-ask-when") {
        val episode = dev.raven.core.model.MediaItem("s1e2", "Episode 2", dev.raven.core.model.ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonNumber = 1, indexNumber = 2)
        dev.raven.mobile.ui.AskWhenList(dev.raven.core.partners.TogetherChoice.AskToWatch(episode, "g1", dev.raven.core.words.Words.plain("Will")), onBack = {}, onWhen = {})
    }

    /** Type on the TV: what's typed here goes into the TV's box in use (else its search). */
    @Test
    fun typeOnTheTv() {
        var typed: String? = null
        shoot("phone-type-on-tv", act = {
            compose.onNodeWithText("Type").performClick()
            compose.waitForIdle()
            compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("arrival")
            compose.waitForIdle()
        }) { dev.raven.mobile.ui.ChooseActions("Living room TV", onChoose = {}, onType = { typed = it }) }
        compose.onNodeWithText("Send").performClick()
        compose.waitForIdle()
        check(typed == "arrival") { typed.toString() }
    }

    /** Choosing for a TV: over every page, whom for, Show on <device> on a title's page, and Done. */
    @Test
    fun choosingBanner() {
        dev.raven.mobile.ui.ChooseForTv.start("s1", "Living room TV")
        try {
            shoot("phone-choosing-banner") { a -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) { dev.raven.mobile.ui.ChoosingBanner(a, "m1") } }
            compose.onNodeWithText("Show on Living room TV").assertExists()
            compose.onNodeWithText("Done").performClick()
            compose.waitForIdle()
            check(dev.raven.mobile.ui.ChooseForTv.target.value == null)
        } finally {
            dev.raven.mobile.ui.ChooseForTv.done()
        }
    }

    /** A TV playing an episode asks "Still watching?": answered from the phone; then its arrow pad. */
    @Test
    fun remoteAnswersAndSteers() {
        val target = FakeRemote()
        shoot("phone-remote-episode") { dev.raven.mobile.ui.RemoteScreen(it, "s1", target = target) }
        compose.onNodeWithText("Keep watching").performClick()
        compose.waitForIdle()
        check("answer keep" in target.asked) { target.asked.toString() }
        compose.onNodeWithText("Still watching?").assertDoesNotExist()
        // Further down: the chapters and the season's episodes.
        compose.onNode(androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasScrollToNodeAction().not())
            .performScrollToNode(androidx.compose.ui.test.hasText("Episodes"))
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-remote-lists.png")
        compose.onNodeWithText("Reel change").performClick()
        compose.waitForIdle()
        check("seek 1260000" in target.asked) { target.asked.toString() }
        compose.onNode(androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasScrollToNodeAction().not())
            .performScrollToNode(androidx.compose.ui.test.hasText("Arrows"))
        compose.onNodeWithText("Arrows").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-remote-arrows.png")
        compose.onNodeWithContentDescription("Up").performClick()
        compose.onNodeWithText("OK").performClick()
        compose.waitForIdle()
        check(target.asked.containsAll(listOf("MoveUp", "Select"))) { target.asked.toString() }
    }

    @Test
    fun transfer() = shoot("phone-writing-transfer") {
        TransferDialog(dev.raven.mobile.platform.TransferState(running = true, address = "http://192.168.1.42:8765", pin = "482913"), onToggle = {}, onDismiss = {})
    }

    /** A Home the user has edited: a renamed row, a hidden one, and a row of their own. */
    private suspend fun customizeHome(c: AppContainer) {
        val horror = RowEntry("h1", RowSource.Query(ItemQuery(genres = listOf("Horror"), watched = WatchFilter.UNWATCHED, sort = QuerySort.RANDOM)), title = "Unwatched horror")
        c.displaySettings.saveLayout(
            "user-1", PageKeys.HOME,
            PageLayout(
                listOf(
                    RowEntry.builtIn("home/latest/lib-shows"),
                    horror,
                    RowEntry.builtIn(dev.raven.core.rows.ContinueAndNext.KEY).copy(title = "Pick up where you left off"),
                    RowEntry.builtIn("home/latest/lib-movies").copy(hidden = true),
                ),
            ),
        )
        c.displaySettings.saveCustomPages("user-1", listOf(CustomPage("pg1", "Friday night"), CustomPage("pg2", "Kids", pinned = false)))
    }

    @Test fun homeEdited() = shoot("phone-home-edited", setup = ::customizeHome) { MainScreen(it) {} }

    @Test fun pageEditor() = shoot("phone-page-editor", setup = ::customizeHome) {
        val c = it.container
        val vm = androidx.lifecycle.viewmodel.compose.viewModel { RowsViewModel(PageKeys.HOME, c.server::homeRows, c.displaySettings, c.server) }
        PageEditor("Home", vm, it, null) {}
    }

    @Test fun rowBuilder() = shoot("phone-row-builder") { RowBuilderDialog(it, null, initial = null, initialTitle = null, onSave = { _, _ -> }, onDismiss = {}) }

    /** One of the row's filters opened from its line. */
    @Test fun rowBuilderLines() = shoot("phone-row-builder-lines", wholeScreen = true, act = {
        compose.onAllNodesWithText("Watched").onFirst().performScrollTo().performClick(); settle(800)
    }) { RowBuilderDialog(it, null, initial = null, initialTitle = null, onSave = { _, _ -> }, onDismiss = {}) }

    /** Display settings in the Archive theme: the Theme choice at the top, the page in the theme's colours and type. */
    @Test fun displaySettingsArchive() = shoot("phone-display-settings-archive", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.ARCHIVE))
    }) { SettingsPageScreen(it, SettingsPage.DISPLAY) }

    /** Paper, the light theme: light even where the phone is dark, in its paper, ink and red, with all ten themes offered. */
    @Test fun displaySettingsPaper() = shoot("phone-display-settings-paper", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.PAPER))
    }) { SettingsPageScreen(it, SettingsPage.DISPLAY) }

    /** Display's card on Marquee with one change since (the season page); the TV's own menu isn't counted. */
    private fun openGuide() { openCustomize(); tapInSheet("Help me choose"); settle(1_500) }

    /** Taps the picture called [name] in Help me choose, swiping it into reach first. */
    private fun pick(name: String) {
        val it = androidx.compose.ui.test.hasContentDescription("$name. ", substring = true) and androidx.compose.ui.test.hasClickAction()
        repeat(16) { n ->
            if (compose.onAllNodes(it).fetchSemanticsNodes().isNotEmpty()) return@repeat
            compose.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performTouchInput { if (n < 4) swipeRight() else swipeLeft() }
            settle(700)
        }
        compose.onAllNodes(it).onFirst().performClick()
        compose.waitForIdle(); settle(1_500); compose.waitForIdle()
    }

    /** Help me choose: the styles as pictures of the user's own Home, the one in use marked. */
    @Test fun customizeGuide() {
        shoot("phone-guide-style", act = ::openGuide) { MainScreen(it) {} }
        compose.onNodeWithText("Which look do you like?").assertExists()
        compose.onNodeWithContentDescription("Question 1 of 5").assertExists()
        compose.onNodeWithContentDescription("Glass. ", substring = true).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "In use"))
        // Back on the first question is Customize again, and nothing changed.
        compose.onNodeWithText("Back").performClick()
        compose.waitForIdle(); settle(800)
        compose.onNodeWithText("Every page").assertExists()
        org.junit.Assert.assertEquals(DisplayPrefs(), prefsNow().copy(style = null))
    }

    @Test fun customizeGuideHome() {
        shoot("phone-guide-home", act = { openGuide(); pick("Marquee") }) { MainScreen(it) {} }
        compose.onNodeWithText("How should Home open?").assertExists()
        // Back asks the one before again, with the answer given.
        compose.onNodeWithText("Back").performClick()
        compose.waitForIdle(); settle(1_000)
        compose.onNodeWithContentDescription("Marquee. ", substring = true).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "In use"))
    }

    @Test fun customizeGuideRows() = shoot("phone-guide-rows", act = { openGuide(); pick("Glass"); pick("Artwork rows") }) { MainScreen(it) {} }

    @Test fun customizeGuideInformation() = shoot("phone-guide-information", act = { openGuide(); pick("Glass"); pick("Large title"); pick("Each its own") }) { MainScreen(it) {} }

    /** The result: the page with the answers, nothing saved until Use this look, a line asking its question again; Undo takes it all back. */
    @Test fun customizeGuideResult() {
        shoot("phone-guide-result", act = { openGuide(); pick("Marquee"); pick("Artwork rows"); compose.onNodeWithText("Finish now").performClick(); compose.waitForIdle(); settle(2_000) }) { MainScreen(it) {} }
        listOf("Nothing is saved until you use it.", "This is your page", "Marquee", "Artwork rows").forEach { compose.onNodeWithText(it).assertExists() }
        val before = prefsNow()
        org.junit.Assert.assertTrue("saved too soon", before.style != dev.raven.core.pages.AppStyle.MARQUEE)
        tapInSheet("Information"); settle(1_000)
        pick("Minimal")
        compose.onNodeWithText("This is your page").assertExists()
        tapInSheet("Use this look")
        settleUntil("the look wasn't saved") { prefsNow().let { it.style == dev.raven.core.pages.AppStyle.MARQUEE && it.mobileHome == dev.raven.core.pages.MobileHome.ARTWORK_ROWS && dev.raven.core.pages.InformationLevel.matching(it) == dev.raven.core.pages.InformationLevel.MINIMAL } }
        settleUntil("there's an Undo") { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        settleUntil("Undo wasn't saved") { prefsNow() == before }
    }

    @Test fun customizeGuideLeave() {
        shoot("phone-guide-left", act = { openGuide(); pick("Marquee"); compose.onNodeWithText("Finish now").performClick(); compose.waitForIdle(); settle(1_500); tapInSheet("Leave as it was") }) { MainScreen(it) {} }
        compose.onNodeWithText("Every page").assertExists()
        compose.onNodeWithText("Undo").assertDoesNotExist()
        org.junit.Assert.assertTrue(prefsNow().style != dev.raven.core.pages.AppStyle.MARQUEE)
    }

    /** Rows and libraries set up on their own are asked about before the look is saved, and Undo brings them back. */
    @Test fun customizeGuideKept() {
        val row = dev.raven.core.rows.MediaRow("home/latest/lib-movies", dev.raven.core.words.Words.plain("Latest movies"), emptyList(), dev.raven.core.rows.RowDisplay())
        val film = dev.raven.core.rows.RowDisplay(dev.raven.core.rows.RowStyle.FILM_STRIP)
        shoot("phone-guide-kept", setup = { c -> c.displaySettings.save("user-1", row, film) }, wholeScreen = true, act = { openGuide(); pick("Glass"); pick("Large title"); pick("Large posters"); compose.onNodeWithText("Finish now").performClick(); compose.waitForIdle(); settle(1_500); tapInSheet("Use this look") }) { MainScreen(it) {} }
        fun own() = kotlinx.coroutines.runBlocking { shot!!.displaySettings.rowLooks("user-1").first() }
        org.junit.Assert.assertEquals(film, own().single().display)
        compose.onNodeWithText("Use it everywhere").performClick()
        settleUntil("every row has it") { prefsNow().rowLook?.size == dev.raven.core.rows.RowSize.LARGE && own().isEmpty() }
        settleUntil("there's an Undo") { compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").performClick()
        settleUntil("the row's own look is back") { prefsNow().rowLook == null && own().singleOrNull()?.display == film }
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletCustomizeGuide() = shoot("tablet-guide", act = ::openGuide) { MainScreen(it) {} }

    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun customizeGuideSideways() = shoot("phone-guide-sideways", act = ::openGuide) { MainScreen(it) {} }

    @Test fun displayLookCard() {
        shoot("phone-display-look", setup = { c ->
            val marquee = dev.raven.core.pages.Styles.pick(DisplayPrefs(), dev.raven.core.pages.AppStyle.MARQUEE)
            c.displaySettings.savePrefs("user-1", marquee.copy(seasonLayout = dev.raven.core.pages.SeasonLayout.GRID, tvMenu = dev.raven.core.pages.TvMenuStyle.TOP))
        }) { SettingsPageScreen(it, SettingsPage.DISPLAY) }
        listOf("Marquee (Custom)", "1 change", "Customize", "Help me choose", "Easy mode").forEach { compose.onNodeWithText(it).assertExists() }
        // One home for each setting: the theme and the rest are in Customize.
        compose.onNodeWithText("Accent color").assertDoesNotExist()
    }

    @Test fun displaySettings() = shoot("phone-display-settings", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(accent = AccentMode.TEAL, hideSpoilers = true, criticRating = false))
    }) { SettingsPageScreen(it, SettingsPage.DISPLAY) }

    @Test fun pluginSettings() = shoot("phone-settings-plugins", setup = { c ->
        c.plugins.setEnabled(dev.raven.core.episodes.PreviousEpisodePlugin.id, true)
        c.refreshCompanionForTests()
    }) { SettingsPageScreen(it, SettingsPage.PLUGINS) }

    /** From a playlist, an episode ahead of where the user is: asked first, with something safe from that playlist. */
    @Test fun aheadInAPlaylist() {
        var ask: dev.raven.core.plugins.GuardDecision.Ask? = null
        val fake = object : dev.raven.core.MediaServer by FakeServer() {
            val base = FakeServer()
            override suspend fun playlistItems(playlistId: String) = base.allEpisodes("series-1").filter { it.id in setOf("s3e4", "s2e4") } + base.getItem("m2")
        }
        shoot("phone-ahead-in-playlist", server = fake, setup = { c ->
            val item = fake.playlistItems("p1").first { it.id == "s3e4" }.copy(playlistId = "p1")
            c.plugins.checkBeforePlay(item) { a -> ask = a; dev.raven.core.plugins.GuardAction.Cancel }
        }) { dev.raven.mobile.ui.GuardDialog(ask!!) {} }
        val instead = (ask!!.choices.first().action as dev.raven.core.plugins.GuardAction.PlayInstead).item
        // The show's own next, a sitting of the playlist.
        org.junit.Assert.assertEquals("s2e4" to "p1", instead.id to instead.playlistId)
    }

    /** Long-pressing a plot copies it; a tap still expands it. */
    @Test fun longPressCopiesThePlot() {
        shoot("phone-movie-copy") { DetailsScreen(it, "m2", null) }
        val plot = "A projectionist discovers a reel that shouldn't exist."
        compose.onNodeWithText(plot).performScrollTo().performTouchInput { longClick() }
        compose.waitForIdle()
        val clip = compose.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip
        org.junit.Assert.assertEquals(plot, clip?.getItemAt(0)?.text?.toString())
    }

    @Test fun settingsFolded() = shoot("phone-settings") { SettingsScreen(it, {}) }

    /** Your watching lists Watch group invites and privacy when the server's Companion has them (not only through search). */
    @Test fun settingsListWatchGroups() {
        shoot("phone-settings-your-watching", setup = { c -> c.refreshCompanionForTests() }) { SettingsScreen(it, {}) }
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Watch group invites and privacy"))
        compose.onAllNodesWithText("Watch group invites and privacy").onFirst().assertExists()
        // Things to look at are on the You page, not in Settings.
        check(compose.onAllNodesWithText("Your year").fetchSemanticsNodes().isEmpty()) { "Your year is on the You page" }
    }

    /** You (Home's avatar): Your year, the watch diary, trips, watch groups and downloads under the user's name. */
    @Test fun youPage() {
        shoot("phone-you", setup = { c ->
            (c.server as dev.raven.testing.FakeServer).companionFeatures += listOf(dev.raven.core.diary.Diary.FEATURE)
            c.refreshCompanionForTests()
        }) { dev.raven.mobile.ui.YouScreen(it) }
        listOf("Coming up", "Your year", "Watch diary", "Packing for a trip", "Watch groups", "Downloads").forEach { w ->
            compose.onAllNodesWithText(w).onFirst().assertExists()
        }
    }

    /** Settings search: settings found by the words around them, with where each lives. */
    @Test fun settingsSearch() {
        shoot("phone-settings-search") { SettingsScreen(it, {}, initialQuery = "night") }
        compose.onAllNodesWithText("Sound: Normal, Clearer dialogue, Fuller dialogue, Night").onFirst().assertExists()
    }

    /** Admins: the server's Raven Companion with a newer version waiting for a restart (Settings → Updates). */
    @Test fun companionUpdateWaiting() = shoot("phone-companion-update", setup = { c ->
        (c.server as dev.raven.testing.FakeServer).companionFeatures += "updates"
        c.refreshCompanionForTests()
        c.refreshAccount()
    }) { SettingsPageScreen(it, SettingsPage.UPDATES) }

    /** Waits (on real threads too) until [text] shows. */
    private fun waitFor(text: String, tries: Int = 80) {
        repeat(tries) { if (compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()) { Thread.sleep(25); settle(100) } }
    }

    private fun checkClip(id: String, title: String, kind: String, format: String) = dev.raven.core.playback.CheckClip(id, title, kind, format, "")

    /** What the phone saw of four clips: heard (the TV asks the rest), heard nothing, HDR measured, a camera too slow for film motion. */
    private fun watchedClips() = listOf(
        checkClip("dts_51", "DTS 5.1", "Sound", "dts") to dev.raven.core.playback.PhoneSeen("dts_51", dev.raven.core.playback.WatchKind.SOUND, heard = true),
        checkClip("dolby_truehd_51", "Dolby TrueHD 5.1", "Sound", "truehd") to dev.raven.core.playback.PhoneSeen("dolby_truehd_51", dev.raven.core.playback.WatchKind.SOUND, heard = false),
        checkClip("look_peaks_hdr10", "HDR highlights · HDR10", "Look", "peaks:HDR10") to dev.raven.core.playback.PhoneSeen("look_peaks_hdr10", dev.raven.core.playback.WatchKind.HDR_PEAKS, peakRatio = 3.1f),
        checkClip("look_cadence", "Film motion · 23.976", "Look", "cadence") to dev.raven.core.playback.PhoneWatch.see(
            "look_cadence", dev.raven.core.playback.WatchKind.CADENCE,
            frames = List(40) { i -> dev.raven.core.playback.LightFrame(i * 16_666_667L, 16, 9, List(144) { 100 }) }, cameraFps = 60f,
        ),
    ).map { (c, s) -> dev.raven.mobile.ui.WatchedClip(c, s) }

    private fun timedResult(format: String, output: String, late: Int, rate: String = "24") =
        dev.raven.core.playback.AvSync.Result(format, output, dev.raven.core.playback.AvMeasure(late, 15, 4), rate = rate)

    /** Audio sync measured for the output: stereo in sync, 5.1 and DTS corrected, 60 Hz and Dolby Vision, TrueHD not heard. */
    private fun syncResults() = listOf(
        timedResult("pcm", "pcm2", 6),
        timedResult("pcm6", "pcm6", 40),
        timedResult("dts", "dts", 80),
        timedResult("picture:60", "pcm2", 26, rate = "60"),
        timedResult("picture:dovi", "pcm2", 61),
        dev.raven.core.playback.AvSync.Result("truehd", "truehd", null, dev.raven.core.words.words("avsync_no_beeps"), "24"),
        timedResult("again:pcm", "pcm2", 14),
    )

    /**
     * Check with your phone: the account's Raven TVs to choose from (the one taking Raven's remote
     * commands first and chosen), Search again, both parts or one alone, the two parts in order with
     * what to point at, the flashing warning, Start on the chosen TV.
     */
    @Test fun phoneCheck() = shoot("phone-check", act = {
        waitFor("Start on Living room TV")
        compose.onNodeWithText("Check with your phone").assertExists()
        compose.onNodeWithText("Bedroom TV").assertExists()
        compose.onNodeWithText("Search again").assertExists()
        compose.onNodeWithText("Both").assertExists()
        compose.onNodeWithText("Only the TV & receiver check").assertExists()
        compose.onNodeWithText("Only audio sync").assertExists()
        compose.onNodeWithText("1 of 2 · TV & receiver check").assertExists()
        compose.onNodeWithText("2 of 2 · Audio sync").assertExists()
        compose.onNodeWithText("The camera at the TV from where you sit · about 2 min").assertExists()
        compose.onNodeWithText("Warning: flashing light and loud beeps").assertExists()
        compose.onNodeWithText("Start on Living room TV").assertExists()
    }) { a -> dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter) }

    /** Start, with audio sync in the sitting, warns first: flashing light and loud beeps, Start or Cancel. */
    @Test fun phoneCheckWarning() = shoot("phone-check-warning", wholeScreen = true, act = {
        waitFor("Start on Living room TV")
        compose.onNodeWithText("Start on Living room TV").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Flashing light and loud beeps").assertExists()
        compose.onNodeWithText("Cancel").assertExists()
    }) { a -> dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter) }

    /** Only the TV & receiver check: one part, so no "1 of 2" and no flashing warning. */
    @Test fun phoneCheckOnlyTvCheck() = shoot("phone-check-only-tv", act = {
        waitFor("Start on Living room TV")
        compose.onNodeWithText("Only the TV & receiver check").performClick()
        settle(200)
        compose.onNodeWithText("TV & receiver check").assertExists()
        compose.onNodeWithText("2 of 2 · Audio sync").assertDoesNotExist()
        compose.onNodeWithText("Warning: flashing light and loud beeps").assertDoesNotExist()
    }) { a -> dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter) }

    /** Opened from the Bedroom TV's Checkup: that TV chosen, and only the TV check's new clips (New ones only, on). */
    @Test fun phoneCheckAsked() = shoot("phone-check-asked", act = {
        waitFor("Start on Bedroom TV")
        compose.onNodeWithText("On Bedroom TV").assertExists()
        compose.onNodeWithText("New ones only").assertExists()
        compose.onNodeWithText("1 of 2 · TV & receiver check · new ones only").assertExists()
        compose.onNodeWithText("2 of 2 · Audio sync").assertExists()
    }) { a -> dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter, tvDevice = "d3", ask = dev.raven.core.setup.PhoneCheckPlan(onlyNew = true)) }

    /**
     * Part 1 running: where the sitting is, the clip on the TV now, where to hold the phone, the
     * watcher's own words, what comes next by itself, Stop; and what it saw of the clips before,
     * marked ✓ yes, ⚠ no and ? not sure (then the TV asks).
     */
    @Test fun phoneCheckPart1() = shoot("phone-check-part1", act = {
        waitFor("Stop")
        compose.onNodeWithText("1 of 2 · TV & receiver check").assertExists()
        compose.onNodeWithText("Black steps").assertExists()
        compose.onNodeWithText("Point the phone at the TV").assertExists()
        compose.onNodeWithText("Camera held · 30 pictures a second").assertExists()
        compose.onNodeWithText("Next: Audio sync · it starts by itself").assertExists()
        compose.onNodeWithText("Start on Living room TV").assertDoesNotExist()
        compose.onNodeWithText("? Heard it: the TV asks what the receiver shows").performScrollTo().assertExists()
        compose.onNodeWithText("⚠ No: The phone heard nothing").performScrollTo().assertExists()
        compose.onNodeWithText("✓ Yes: One gray measured 3.1 times the other: HDR").performScrollTo().assertExists()
        compose.onNodeWithText("? The phone's camera ran at 60 pictures a second: too slow to time the TV's (it needs 100)").performScrollTo().assertExists()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(
                dev.raven.core.setup.PhoneCheckPlan(), at = dev.raven.core.setup.PhonePart.TV_CHECK, seen = watchedClips(),
                now = dev.raven.mobile.ui.LookingAt(checkClip("look_black_steps", "Black steps", "Look", "blacksteps"), dev.raven.core.playback.WatchKind.BLACK_STEPS),
                live = dev.raven.mobile.platform.WatchReading.Held(30),
            ),
        )
    }

    /** Part 2 running straight after part 1, with no second start: where it is, what to point at, the light and beeps, Stop; part 1's answers below. */
    @Test fun phoneCheckPart2() = shoot("phone-check-part2", act = {
        waitFor("Stop")
        compose.onNodeWithText("2 of 2 · Audio sync").assertExists()
        compose.onNodeWithText("Point the camera at Living room TV from where you sit").assertExists()
        compose.onNodeWithText("Starting…").assertExists()
        compose.onNodeWithText("Next: Audio sync · it starts by itself").assertDoesNotExist()
        compose.onNodeWithText("TV & receiver check").performScrollTo().assertExists()
        compose.onNodeWithText("✓ Yes: One gray measured 3.1 times the other: HDR").performScrollTo().assertExists()
        compose.onNodeWithText("Summary").assertDoesNotExist()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(dev.raven.core.setup.PhoneCheckPlan(), at = dev.raven.core.setup.PhonePart.AUDIO_SYNC, seen = watchedClips(), ended = "Done"),
        )
    }

    /**
     * The sitting done: one summary of both parts. The TV check's answers; audio sync for the sound
     * output measured: sound by way out (stereo in sync, 5.1 and DTS corrected), picture (60 Hz and
     * Dolby Vision against 24 Hz), a clip that wasn't heard, the lossless format no clip can time that
     * the library holds, and Save on the TV.
     */
    @Test fun phoneCheckSummary() = shoot("phone-check-summary", act = {
        waitFor("Summary")
        compose.onNodeWithText("TV & receiver check").assertExists()
        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithText("⚠ No: The phone heard nothing").performScrollTo().assertExists()
        compose.onNodeWithText("Audio sync").performScrollTo().assertExists()
        compose.onNodeWithText("On DENON-AVR (HDMI)").performScrollTo().assertExists()
        compose.onNodeWithText("Decoded here · 5.1").performScrollTo().assertExists()
        compose.onNodeWithText("−80 ms (audio earlier)").performScrollTo().assertExists()
        compose.onNodeWithText("Dolby Vision").performScrollTo().assertExists()
        // The TV sends both untouched, but the library holds only DTS-HD MA (no Atmos in E-AC-3), so only it is named.
        compose.onNodeWithText("Not timed: DTS-HD MA / DTS:X. No test clip can be made for these, so they get no correction.").performScrollTo().assertExists()
        compose.onNodeWithText("Checked: the first clip timed again within 8 ms").performScrollTo().assertExists()
        compose.onNodeWithText("Save on Living room TV").performScrollTo().assertExists()
        // Then the way to run it again.
        compose.onNodeWithText("Run again on Living room TV").performScrollTo().assertExists()
        compose.onNodeWithText("Summary").performScrollTo()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(
                dev.raven.core.setup.PhoneCheckPlan(), seen = watchedClips(), ended = "Done",
                results = syncResults(), untimed = listOf("dtshd", "eac3joc"), device = "DENON-AVR (HDMI)",
            ),
        )
    }

    /** Audio sync alone, done: what was only listened for (the speaker walk, a library title, a format heard as noise), decoding offered for those. */
    @Test fun phoneCheckHeard() = shoot("phone-check-heard", act = {
        waitFor("Summary")
        compose.onNodeWithText("Heard").performScrollTo().assertExists()
        compose.onNodeWithText("Center: not heard · Surround right: -14 dB").performScrollTo().assertExists()
        compose.onNodeWithText("DTS-HD MA / DTS:X · from your library").performScrollTo().assertExists()
        compose.onNodeWithText("Heard sound, but not the beeps").performScrollTo().assertExists()
        compose.onNodeWithText("Decode Dolby TrueHD, DTS on Living room TV").performScrollTo().assertExists()
    }) { a ->
        val speakers = listOf(
            dev.raven.core.playback.HeardSpeaker(dev.raven.core.words.Words.plain("Front left"), 0), dev.raven.core.playback.HeardSpeaker(dev.raven.core.words.Words.plain("Front right"), -1),
            dev.raven.core.playback.HeardSpeaker(dev.raven.core.words.Words.plain("Center"), null), dev.raven.core.playback.HeardSpeaker(dev.raven.core.words.Words.plain("Surround left"), -2),
            dev.raven.core.playback.HeardSpeaker(dev.raven.core.words.Words.plain("Surround right"), -14),
        )
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(
                dev.raven.core.setup.PhoneCheckPlan(tvCheck = false),
                results = listOf(
                    timedResult("pcm", "pcm2", 6),
                    dev.raven.core.playback.AvSync.Result("walk6", "pcm6", null, dev.raven.core.playback.AvSync.speakerSummary(speakers), "24", speakers = speakers),
                    dev.raven.core.playback.AvSync.Result("truehd", "truehd", null, dev.raven.core.playback.AvSync.HEARD_NOISE, "24"),
                    dev.raven.core.playback.AvSync.Result("library:dtshd", "dtshd", null, dev.raven.core.playback.AvSync.HEARD_NOTHING, "24"),
                    timedResult("again:pcm", "pcm2", 10),
                ),
                device = "DENON-AVR (HDMI)",
            ),
        )
    }

    /** Results whose repeat disagrees aren't offered for saving. */
    @Test fun phoneCheckUnreliable() = shoot("phone-check-unreliable", act = {
        waitFor("Summary")
        compose.onNodeWithText("Not reliable: the first clip timed again 185 ms apart. Hold the phone still and check again.").performScrollTo().assertExists()
        compose.onNodeWithText("Save on Living room TV").assertDoesNotExist()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(
                dev.raven.core.setup.PhoneCheckPlan(tvCheck = false),
                results = listOf(timedResult("pcm", "pcm2", 35), timedResult("pcm6", "pcm6", -165), timedResult("again:pcm", "pcm2", -150)), device = "AFTKRT (HDMI)",
            ),
        )
    }

    /** Start refused the camera and microphone for good: said plainly, with the app's system settings to allow them. */
    @Test fun phoneCheckRefused() = shoot("phone-check-refused", act = {
        waitFor("Start on Living room TV")
        compose.onNodeWithText("Warning: camera and microphone not allowed · allow them in the phone's settings for Raven").performScrollTo().assertExists()
        compose.onNodeWithText("Open settings").performScrollTo().assertExists()
        compose.onNodeWithText("Ask again").assertDoesNotExist()
        // Nothing ran: no summary, still Start.
        compose.onNodeWithText("Summary").assertDoesNotExist()
        compose.onNodeWithText("Start on Living room TV").performScrollTo().assertExists()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter, shown = dev.raven.mobile.ui.PhoneCheckShown(dev.raven.core.setup.PhoneCheckPlan(), refused = false))
    }

    /** Refused once, where the system will ask again: Ask again. */
    @Test fun phoneCheckRefusedAskAgain() = shoot("phone-check-refused-ask", act = {
        waitFor("Start on Living room TV")
        compose.onNodeWithText("Warning: camera and microphone not allowed").performScrollTo().assertExists()
        compose.onNodeWithText("Ask again").performScrollTo().assertExists()
        compose.onNodeWithText("Open settings").assertDoesNotExist()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(a, NoWatcher, NoMeter, shown = dev.raven.mobile.ui.PhoneCheckShown(dev.raven.core.setup.PhoneCheckPlan(), refused = true))
    }

    /** Audio sync stopped part way: its part of the summary says so, as the TV check's does. */
    @Test fun phoneCheckSyncStopped() = shoot("phone-check-sync-stopped", act = {
        waitFor("Summary")
        compose.onNodeWithText("TV & receiver check").assertExists()
        compose.onNodeWithText("Audio sync").performScrollTo().assertExists()
        compose.onNodeWithText("Stopped · nothing timed or saved").performScrollTo().assertExists()
        compose.onNodeWithText("Summary").performScrollTo()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckScreen(
            a, NoWatcher, NoMeter,
            shown = dev.raven.mobile.ui.PhoneCheckShown(dev.raven.core.setup.PhoneCheckPlan(), seen = watchedClips(), ended = "Done", results = emptyList()),
        )
    }

    /** Where there's no camera and microphone (Windows): said, and nothing to start. */
    @Test fun phoneCheckNotHere() = shoot("phone-check-not-here", act = {
        compose.onNodeWithText("Not available on this device: it requires a phone's camera and microphone").assertExists()
        compose.onNodeWithText("Open it in Raven on your phone · Settings › Tools").assertExists()
        compose.onNodeWithText("Start on Living room TV").assertDoesNotExist()
    }) { a -> dev.raven.mobile.ui.PhoneCheckScreen(a, null, null) }

    /** A TV's Checkup asking: over any page, which TV and what it would run, Open it or Not now. */
    @Test fun phoneCheckPrompt() = shoot("phone-check-prompt", wholeScreen = true, act = {
        compose.onNodeWithText("Check with your phone").assertExists()
        compose.onNodeWithText("Living room TV · TV & receiver check (new ones only), then audio sync").assertExists()
        compose.onNodeWithText("Open it").assertExists()
        compose.onNodeWithText("Not now").assertExists()
    }) { a ->
        dev.raven.mobile.ui.PhoneCheckPrompt(
            a, hidden = false,
            shown = dev.raven.core.setup.PhoneCheck.prompt("phonecheck-1", "d1", "Living room TV", dev.raven.core.setup.PhoneCheckPlan(onlyNew = true)),
        )
    }

    /** A watcher that sees nothing (the page's layout only). */
    private object NoWatcher : dev.raven.mobile.platform.CheckWatcher {
        override suspend fun watch(kind: dev.raven.core.playback.WatchKind, durationMs: Long, live: (dev.raven.mobile.platform.WatchReading) -> Unit) = dev.raven.mobile.platform.WatchCapture()
    }

    /** A meter that records nothing (the screen's layout only). */
    private object NoMeter : dev.raven.mobile.platform.SyncMeter {
        override suspend fun record(durationMs: Long, live: (Float, Float) -> Unit) = dev.raven.mobile.platform.SyncRecording(emptyList(), emptyList())
    }

    @Test fun yourEquipment() = shoot("phone-your-equipment") { SettingsPageScreen(it, SettingsPage.EQUIPMENT) }

    /** Sound chosen from its line. */
    @Test fun soundLine() = shoot("phone-sound-line", wholeScreen = true, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Music loudness"))
        compose.onAllNodesWithText("Music loudness").onFirst().performClick(); settle(800)
    }) { SettingsPageScreen(it, SettingsPage.SOUND) }

    @Test fun pictureAndSound() = shoot("phone-picture-and-sound") { SettingsPageScreen(it, SettingsPage.SOUND) }

    /** Formats: each sound format's choice and who set it. The test phone reports no sound decoders, so every line reads "The server converts it" (the TV test shows a real device's lines). */
    @Test fun formatsAudio() = shoot("phone-formats-audio", setup = { c ->
        // Stored settings outlive a test: start from none set, then the user's DTS and the test's Dolby Digital Plus.
        c.playbackSettings.update { dev.raven.core.playback.PlaybackSettings(decodeHere = setOf("dts")) }
        c.playbackSettings.updateBy(dev.raven.core.playback.SetBySource.PLAYBACK_TEST) { it.copy(ravenDecoder = setOf("eac3")) }
    }, act = {
        scrollTo("formats-summary")
        settle(300)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction()).onFirst().performScrollToKey("eac3")
        settle(300)
        compose.onNodeWithText("Set by the playback test", substring = true).assertExists()
        compose.onNodeWithText("Decoded to PCM").assertExists()
    }) { SettingsPageScreen(it, SettingsPage.ADVANCED) }

    /** Suggestions from real plays head the Sound page, each with its fix and Not now. */
    @Test fun soundSuggestions() = shoot("phone-sound-suggestions", setup = { c ->
        c.playbackSettings.update {
            it.copy(troubles = mapOf(
                dev.raven.core.playback.PlayTrouble.pictureKey("hevc", 10, "hdr10", 2160, false) to
                    dev.raven.core.playback.TroubleTally(dev.raven.core.words.Words.plain("Picture · HEVC 10-bit HDR10 4K"), plays = 4, jerky = 3, lastMs = 2),
            ))
        }
    }, act = {
        compose.onNodeWithText("Suggestions").assertExists()
        compose.onNodeWithText("Warning: HEVC 10-bit HDR10 4K stuttered in 3 of 4 plays").assertExists()
        compose.onNodeWithText("Convert above 1080p").performClick()
        settleUntil("the suggestion goes once its fix is saved") {
            compose.onAllNodesWithText("Warning: HEVC 10-bit HDR10 4K stuttered in 3 of 4 plays").fetchSemanticsNodes().isEmpty()
        }
    }) { SettingsPageScreen(it, SettingsPage.SOUND) }

    /** Receiver brand found from the HDMI name or chosen; the model typed in. */
    @Test fun receiverModelPicker() = shoot("phone-receiver-model", wholeScreen = true, act = {
        compose.onNodeWithText("Denon · detected automatically").assertExists()
        compose.onNodeWithText("Receiver model").performClick()
        compose.waitForIdle()
        settle(300)
        compose.onNodeWithText("Enter the model").performTextInput("avr-x3800h")
        compose.waitForIdle()
        compose.onNodeWithText("Use \u201cavr-x3800h\u201d").performClick()
        compose.waitForIdle()
        settle(300)
        compose.onNodeWithText("avr-x3800h").assertExists()
        compose.onNodeWithText("Receiver brand").performClick()
        compose.waitForIdle()
        settle(300)
        compose.onNodeWithText("Automatic · Denon").assertExists()
        compose.onNodeWithText("Marantz").assertExists()
    }) { a ->
        val c = a.container
        val playback by c.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        dev.raven.mobile.ui.ReceiverModelLine(playback, dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.HDMI, "DENON-AVR", 8), { f -> scope.launch { c.playbackSettings.update(f) } })
    }

    @Test fun whileWatching() = shoot("phone-while-watching", setup = { c -> c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true)) }) { SettingsPageScreen(it, SettingsPage.WATCHING) }

    @Test fun spoilerFree() = shoot("phone-series-spoilers", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true, communityRating = false, overview = false))
    }) { DetailsScreen(it, "series-1", "season-2") }

    /** Opening the app with a saved sign-in asks who's signed in and what the Companion offers: without it every Companion page (Reports) stayed hidden. */
    @Test fun appStartKnowsTheCompanion() {
        lateinit var c: AppContainer
        // The app's own start turns WorkManager on; Robolectric doesn't run it.
        androidx.work.WorkManager.initialize(compose.activity, androidx.work.Configuration.Builder().build())
        shoot("phone-app-start", setup = { c = it }) { dev.raven.mobile.ui.MobileApp(it.container) }
        check(c.companion.value != null) { "the Companion's features are known after a start" }
        check(c.account.value?.isAdmin == true) { "the account is known after a start" }
    }

    /** Settings for an admin whose first asks failed: they're asked again as it opens, and Tools has Reports. */
    @Test fun settingsReports() = shoot("phone-settings-reports", setup = { c ->
        (c.server as FakeServer).companionFeatures += dev.raven.core.diagnostics.ProblemReport.FEATURE
    }, act = {
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Reports"))
        compose.onNodeWithText("Reports").assertExists()
    }) { SettingsScreen(it, onSignedOut = {}) }

    /** An unwatched movie with spoilers hidden, as an admin: the description waits, and every action (How it plays too) fits. */
    @Test fun movieSpoilerFree() = shoot("phone-movie-spoilers", setup = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true))
        c.refreshAccount()
    }) { DetailsScreen(it, "m2", null) }

    // Hide spoilers and Plot overviews both on: nothing unseen gives its plot away, on any page.
    private val spoilerOverviews: suspend (dev.raven.android.AppContainer) -> Unit = { c ->
        c.displaySettings.savePrefs("user-1", DisplayPrefs(hideSpoilers = true, overview = true))
    }
    @Test fun spoilerOverviewShow() {
        shoot("phone-spoiler-overview-show", setup = spoilerOverviews) { DetailsScreen(it, "series-1", null) }
        compose.onAllNodesWithText("Three seasons inside", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Description hidden").onFirst().assertExists()
    }
    @Test fun spoilerOverviewSeason() {
        shoot("phone-spoiler-overview-season", setup = spoilerOverviews) { DetailsScreen(it, "series-1", "season-2") }
        compose.onAllNodesWithText("Three seasons inside", substring = true).assertCountEquals(0)
    }
    @Test fun spoilerOverviewEpisode() = shoot("phone-spoiler-overview-episode", setup = spoilerOverviews) { DetailsScreen(it, "s1e3", null) }
    @Test fun spoilerOverviewLibrary() = shoot("phone-spoiler-overview-library", setup = spoilerOverviews) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }

    // Plot overviews on, with descriptions as long as a real library's: every page still lays out.
    private val longOverviews: suspend (dev.raven.android.AppContainer) -> Unit = { c ->
        (c.server as dev.raven.testing.FakeServer).longOverviews = true
        c.displaySettings.savePrefs("user-1", DisplayPrefs(overview = true))
    }
    @Test fun longOverviewShow() = shoot("phone-long-overview-show", setup = longOverviews) { DetailsScreen(it, "series-1", null) }
    @Test fun longOverviewSeason() = shoot("phone-long-overview-season", setup = longOverviews) { DetailsScreen(it, "series-1", "season-2") }
    @Test fun longOverviewEpisode() = shoot("phone-long-overview-episode", setup = longOverviews) { DetailsScreen(it, "s1e3", null) }
    @Test fun longOverviewMovie() = shoot("phone-long-overview-movie", setup = longOverviews) { DetailsScreen(it, "m2", null) }
    @Test fun longOverviewHome() = shoot("phone-long-overview-home", setup = longOverviews) { MainScreen(it) {} }
    @Test fun longOverviewLibrary() = shoot("phone-long-overview-library", setup = { c ->
        longOverviews(c)
        c.displaySettings.saveView("user-1", "browse/lib-movies", dev.raven.core.pages.BrowseOptions(view = dev.raven.core.pages.BrowseView.LIST))
    }) { dev.raven.mobile.ui.BrowseLibrary(it, moviesLibrary) }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun longOverviewTablet() = shoot("tablet-long-overview-show", setup = longOverviews) { DetailsScreen(it, "series-1", null) }

    @Test fun manageDetails() = shoot("phone-manage-details") { ManageItemScreen(it, "m1") }

    /** A show's Manage → Details: its status, the order its episodes are numbered in, and the metadata language and country of its own. */
    @Test fun manageDetailsShow() = shoot("phone-manage-details-show", act = {
        fun choose(line: String, choice: String) {
            compose.onNodeWithText(line).performScrollTo().performClick()
            settle(300)
            compose.onNodeWithText(choice).performClick()
            settle(300)
        }
        choose("Metadata language", "Japanese")
        choose("Metadata country", "Japan")
        choose("Status", "Ended")
        choose("Episode order", "Absolute")
        for (chosen in listOf("Japanese", "Japan", "Ended", "Absolute")) compose.onNodeWithText(chosen).assertExists()
        // A new order replaces hand edits, so it asks once.
        compose.onNodeWithText("Save changes").performClick()
        settle(300)
        compose.onNodeWithText("Change the episode order?").assertExists()
        compose.onNodeWithText("Change").performClick()
        settle(500)
        compose.onNodeWithText("Save changes").performClick()
        settle(300)
        compose.onNodeWithText("Change the episode order?").assertDoesNotExist()
    }) { ManageItemScreen(it, "series-1") }

    /** The Episode order list with the Raven Metadata DB: the show's versions with their episodes per season, a fan's among them. */
    @Test fun manageDetailsVersions() {
        var server: FakeServer? = null
        shoot("phone-manage-versions", wholeScreen = true, setup = { c -> server = (c.server as FakeServer).also { it.metadataDbMatched = true; it.episodeVersions = it.recutVersions } }, act = {
            fun open() { compose.onNodeWithText("Episode order").performScrollTo().performClick(); settle(400) }
            open()
            compose.onNodeWithText("Episodes per season: 13, 9, 8, 8, 10").assertExists()
            compose.onNodeWithText("The heist as one film").performClick()
            settle(400)
            compose.onNodeWithText("The heist as one film").assertExists()
            compose.onNodeWithText("Save changes").performClick()
            settle(300)
            compose.onNodeWithText("Change").performClick()
            settle(500)
            val saved = server!!.savedMetadata.last()
            org.junit.Assert.assertEquals(null to "fan-film", saved.displayOrder to saved.providerIds["RavenDbOrder"])
            // Jellyfin's own setting didn't change, so the app asks it to fetch the show again.
            org.junit.Assert.assertEquals(1, server!!.refreshedItems.size)
            settle(5_000) // "Saved" goes from over the button
            open()
            compose.onNodeWithText("Netflix version (re-cut)").performClick()
            settle(400)
            compose.onNodeWithText("Save changes").performClick()
            settle(300)
            compose.onNodeWithText("Change").performClick()
            settle(500)
            org.junit.Assert.assertEquals("digital" to null, server!!.savedMetadata.last().let { it.displayOrder to it.providerIds["RavenDbOrder"] })
            org.junit.Assert.assertEquals(1, server!!.refreshedItems.size)
            open()
        }) { ManageItemScreen(it, "series-1") }
    }

    /** Manage → Details with the Raven Metadata DB plugin: values that are the database's marked with their source, others with the database's and Use. */
    @Test fun manageDetailsDatabase() = shoot("phone-manage-details-database", setup = { c -> (c.server as FakeServer).metadataDbMatched = true }, act = {
        compose.onAllNodesWithText("From Raven Metadata DB: Wikidata").onFirst().assertExists()
        // The original title is the first that differs: Use takes the database's.
        compose.onAllNodesWithText("Raven Metadata DB has: Raven").onFirst().assertExists()
        compose.onAllNodesWithText("Use").onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("From Raven Metadata DB: Wikipedia (en), written by an AI").onFirst().assertExists()
        compose.onAllNodesWithText("Raven Metadata DB has: 2023-10-20").onFirst().performScrollTo().assertExists()
        // The original language is named, not coded, and chosen from the server's list.
        compose.onNodeWithText("Raven Metadata DB has: Japanese").assertExists()
        compose.onNodeWithText("Original language").performScrollTo().performClick()
        settle(300)
        compose.onNodeWithText("Japanese").performClick()
        settle(300)
        compose.onNodeWithText("Japanese").assertExists()
        compose.onNodeWithText("Raven Metadata DB has: Japanese").assertDoesNotExist()
    }) { ManageItemScreen(it, "m1") }

    /** A library's metadata settings: how often it refreshes, from its line. */
    @Test fun libraryRefresh() = shoot("phone-library-refresh", wholeScreen = true, act = {
        compose.onAllNodesWithText("Libraries").onFirst().performScrollTo().performClick(); settle(800)
        compose.onAllNodesWithText("Movies").onFirst().performClick(); settle(800)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onLast().performScrollToNode(androidx.compose.ui.test.hasText("Refresh metadata automatically"))
        compose.onAllNodesWithText("Refresh metadata automatically").onFirst().performClick(); settle(800)
    }) { ServerAdminScreen(it) }

    @Test fun serverAdmin() = shoot("phone-server-admin") { ServerAdminScreen(it) }

    /** Manage → Refresh for an admin whose Companion has the credits report: the Credits check in a few words, and Copy report. */
    @Test fun manageCreditsCheck() = shoot("phone-manage-credits-check", setup = { c ->
        (c.server as FakeServer).companionFeatures += dev.raven.core.playback.CreditsReport.FEATURE
        c.refreshCompanionForTests()
        c.refreshAccount()
    }, act = {
        compose.onNodeWithText("Refresh").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Check now").performScrollTo().performClick()
        compose.waitForIdle()
        settle(500)
        compose.onNodeWithText("Copy report").performScrollTo().assertExists()
        compose.onAllNodesWithText("Credits start at 1:50:00.", substring = true).onFirst().assertExists()
    }) { ManageItemScreen(it, "m1") }

    /** Signs the test account in as a metadata editor (Companion feature `metadata`) in the Movies library. */
    private suspend fun asEditor(c: AppContainer) {
        (c.server as FakeServer).signInAsEditor()
        c.refreshCompanionForTests()
        c.refreshAccount()
    }

    /** An admin on a server whose Companion offers metadata editors. */
    private suspend fun withEditors(c: AppContainer) {
        (c.server as FakeServer).companionFeatures += dev.raven.core.admin.MetadataEditors.FEATURE
        c.refreshCompanionForTests()
        c.refreshAccount()
    }

    /** A metadata editor's More on a film in their library: Manage is there (and not on an episode outside it). */
    @Test fun editorDetailsMore() {
        var canManageEpisode = true
        shoot("phone-editor-details", setup = { c -> asEditor(c); canManageEpisode = c.canManageMetadata("s1e2") }, act = {
            compose.onNodeWithContentDescription("More").performClick()
            compose.waitForIdle()
            settle(1_000)
        }, wholeScreen = true) { DetailsScreen(it, "m1", null) }
        compose.onAllNodesWithText("Manage").onFirst().assertExists()
        check(!canManageEpisode) { "an episode outside the editor's libraries offered Manage" }
    }

    /** An editor's Manage: the note that admins see their changes, and a refused save saying why. */
    @Test fun editorManageRefused() = shoot("phone-editor-manage-refused", setup = { c ->
        asEditor(c)
        (c.server as FakeServer).metadataRefusal = "You cannot edit this title"
    }, act = {
        compose.onNodeWithText("Save changes").performClick()
        compose.waitForIdle()
        settle(500)
        compose.onAllNodesWithText("Could not save: You cannot edit this title").onFirst().assertExists()
    }) { ManageItemScreen(it, "m1") }

    /** Users with the Companion's metadata editors: Sam's "Metadata editor" switch and the libraries it covers. */
    @Test fun serverAdminEditors() = shoot("phone-server-admin-editors", setup = { c -> withEditors(c) }, act = {
        compose.onNodeWithText("Users").performClick()
        compose.waitForIdle()
        settle(500)
        compose.onAllNodesWithText("Sam").onFirst().performClick()
        compose.waitForIdle()
        settle(500)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Delete media")))
            .onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Libraries they may edit"))
        compose.waitForIdle()
        compose.onAllNodesWithText("Libraries they may edit").onFirst().performClick(); settle(800)
        check(saysAny("Done")) { "its choices" }
    }, wholeScreen = true) { ServerAdminScreen(it) }

    /** Manage server → Metadata edits: newest first, Undo where it can be undone. */
    @Test fun metadataEdits() = shoot("phone-metadata-edits", setup = { c -> withEditors(c) }, act = {
        compose.onNodeWithText("Metadata edits").performScrollTo().performClick()
        compose.waitForIdle()
        settle(500)
        compose.onAllNodesWithText("Undo").assertCountEquals(2)
    }) { ServerAdminScreen(it) }

    private val lowWater = "Title: Low Water\n\nEXT. HARBOUR WALL - DAY\n\nNothing moves.\n\nINT. NET LOFT - NIGHT\n\nRain on the tin roof. MARA works a knot loose with her teeth.\n\nOWEN\nYou said you were done with boats.\n\nMARA\n(not looking up)\nI said I was done with yours, and I meant every word of it.\n\nOwen picks up the oar and"

    private fun writingBeside(name: String, split: dev.raven.core.playback.WritingSplit = dev.raven.core.playback.WritingSplit.AUTO, aspect: Float = 16f / 9f, next: Boolean = false) = shoot(name, wholeScreen = true, setup = { c ->
        c.writing.account = c.server.currentAccountKey
        c.writing.docs.value.forEach { c.writing.delete(it.id, backup = false) }
        c.writing.create(lowWater)
    }, act = {
        settle(1_500)
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsFocused()
    }) { WritingBesideStill(it, split, aspect, next) }

    /** Writing with a video playing: the script has focus and the screen, the picture small in the corner (sideways) or in a strip (upright). */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun writingBesideVideo() = writingBeside("phone-player-writing-wide")

    @Test
    fun writingBesideVideoUpright() = writingBeside("phone-player-writing-upright")

    /** The next episode counting down over the small picture, with the way to stop it. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun writingBesideVideoTablet() = writingBeside("tablet-player-writing", next = true)

    /** A tablet with the split set to video on top, for a wide film. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun writingStackedTablet() = writingBeside("tablet-player-writing-stacked", dev.raven.core.playback.WritingSplit.STACKED, 2.39f)

    @Composable
    private fun WritingBesideStill(actions: AppActions, split: dev.raven.core.playback.WritingSplit, aspect: Float, next: Boolean) {
        val playing = MediaItem("s1e2", "Night boats", ItemKind.EPISODE, seriesName = "Salt Harbour", seasonNumber = 2, indexNumber = 4, runtimeMs = 2_950_000)
        val controls = androidx.compose.runtime.remember {
            object : dev.raven.core.plugins.PlaybackControls {
                override val isPlaying = true
                override fun togglePlay() = Unit
                override fun seekBy(deltaMs: Long) = Unit
                override val item = playing
                override val positionMs = 1_122_000L
            }
        }
        val small = split == dev.raven.core.playback.WritingSplit.AUTO
        PlayerLayout(writing = true, split = split, videoAspect = aspect, modifier = Modifier, small = small, pane = { WritingScreen(actions, onBack = {}, pane = true, playback = controls, picture = it) }) {
            AsyncImage(actions.server.backdropUrl(MediaItem("m3", "", ItemKind.MOVIE)), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (small) {
                SmallPictureOverlay(controls, next = playing.copy(id = "s1e3").takeIf { next }, nextSeconds = 12, onPlayNext = {}, onHideNext = {}, onCountdownEnd = {}, skip = null, onSkip = {})
            }
        }
    }

    /** The first-time question after signing in, and what restoring would change. */
    @Test
    fun backupPrompt() = shoot("phone-backup-prompt") {
        dev.raven.mobile.ui.RestoreChooser("Set this device up like…", null,
            dev.raven.testing.SampleBackups.list, it.container.backups, "Not now", {}, {})
    }

    @Test
    fun backupDifferences() = shoot("phone-backup-differences") { dev.raven.mobile.ui.DifferencesDialog(dev.raven.testing.SampleBackups.preview, {}, {}) }

    /** The other device's TV and sound system come only once "Same TV and sound system" is turned on. */
    @Test
    fun backupSameRoom() = shoot("phone-backup-same-room", act = {
        val sample = dev.raven.testing.SampleBackups.preview
        compose.onNodeWithText("Apply ${sample.differences.size} changes").assertIsDisplayed()
        compose.onNodeWithText("Same TV and sound system").performClick()
        settle(400)
        compose.onNodeWithText("Apply ${sample.withRoom!!.differences.size} changes").assertIsDisplayed()
    }) { dev.raven.mobile.ui.DifferencesDialog(dev.raven.testing.SampleBackups.preview, {}, {}) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun tabletHome() = shoot("tablet-home") { MainScreen(it) {} }

    @Test
    @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun lightDetails() = shoot("phone-movie-light") { DetailsScreen(it, "m1", null) }

    /** The first-run setup, one step at a time (big text, "Step n of N"), its way on in view at the foot however tall the step. */
    private fun setupShot(name: String, step: dev.raven.core.setup.SetupStep, server: dev.raven.core.MediaServer = FakeServer()) = shoot(name, server = server, act = {
        val done = step == dev.raven.core.setup.SetupStep.DONE
        compose.onNode(androidx.compose.ui.test.hasText(if (done) "Start watching" else "Skip the rest")).assertIsDisplayed()
        if (step == dev.raven.core.setup.SetupStep.SUBTITLES) compose.onNode(androidx.compose.ui.test.hasText("Next")).assertIsDisplayed()
    }) { a ->
        val c = a.container
        val data = dev.raven.mobile.ui.PhoneSetupData(
            steps = dev.raven.core.setup.FirstRunSetup.steps(dev.raven.core.setup.SetupFacts(tv = false, profilesToAsk = true, backupsOffered = true, askSound = true, menuSuggestions = false, askLook = true, askSubtitles = true, askSpoilers = true)),
            accounts = listOf(
                dev.raven.core.model.SavedAccount(c.server.currentAccountKey ?: "me", "http://demo", "Home server", "user-1", "Alex", null),
                dev.raven.core.model.SavedAccount("other", "http://demo", "Home server", "user-2", "Sam", null),
            ),
            backups = dev.raven.testing.SampleBackups.list,
            output = dev.raven.core.playback.SoundOutput(dev.raven.core.playback.OutputKind.USB, "Desk speakers", 6),
        )
        dev.raven.mobile.ui.PhoneSetupFrame { dev.raven.mobile.ui.PhoneSetupSteps(a, data, startAt = step) }
    }

    @Test fun setupProfile() = setupShot("phone-setup-profile", dev.raven.core.setup.SetupStep.PROFILE)
    @Test fun setupCopy() = setupShot("phone-setup-copy", dev.raven.core.setup.SetupStep.COPY_SETTINGS)
    /** The look: Home in each style, the one tapped in use at once, then the rest of it question by question, and leaving with only the style. */
    @Test fun setupLook() {
        setupShot("phone-setup-look", dev.raven.core.setup.SetupStep.LOOK)
        listOf("Step 3 of 6", "Easy mode", "Keep this look", "Skip the rest").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        pick("Marquee")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-setup-look-chosen.png")
        check(prefsNow().style == dev.raven.core.pages.AppStyle.MARQUEE) { "in use at once" }
        listOf("Step 3 of 6", "Marquee", "Looks good", "Choose another style").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Help me choose the rest").performClick(); settle(1_200)
        compose.onNodeWithText("How should Home open?").assertIsDisplayed()
        compose.onNodeWithContentDescription("Question 1 of 4").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-setup-look-rest.png")
        compose.onNodeWithText("Back").performClick(); settle(800)
        compose.onNodeWithText("Help me choose the rest").performClick(); settle(1_200)
        pick("Artwork rows")
        compose.onNodeWithText("Finish now").performClick(); settle(1_200)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-setup-look-result.png")
        compose.onNodeWithText("Use this look").assertIsDisplayed()
        // The style again, from its line: only its own question, then back here.
        compose.onNodeWithText("Style").performClick(); settle(1_200)
        compose.onNodeWithText("Which look do you like?").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick(); settle(800)
        val before = prefsNow()
        compose.onNodeWithText("Just Marquee").performClick(); settle(1_000)
        compose.onNodeWithText("Step 4 of 6").assertIsDisplayed()
        check(prefsNow() == before) { "the answers are left out" }
    }
    /** The answers used, and on with the setup. */
    @Test fun setupLookUsed() {
        setupShot("phone-setup-look", dev.raven.core.setup.SetupStep.LOOK)
        pick("Marquee")
        compose.onNodeWithText("Help me choose the rest").performClick(); settle(1_200)
        pick("Artwork rows")
        compose.onNodeWithText("Finish now").performClick(); settle(1_200)
        compose.onNodeWithText("Use this look").performClick(); settle(1_000)
        compose.onNodeWithText("Step 4 of 6").assertIsDisplayed()
        check(prefsNow().let { it.style == dev.raven.core.pages.AppStyle.MARQUEE && it.mobileHome == dev.raven.core.pages.MobileHome.ARTWORK_ROWS }) { "${prefsNow().mobileHome}" }
    }
    /** An empty server: plain drawings in the same places, and no questions, which would have nothing to show. */
    @Test fun setupLookPlain() {
        setupShot("phone-setup-look-plain", dev.raven.core.setup.SetupStep.LOOK, server = object : dev.raven.core.MediaServer by FakeServer() {
            override suspend fun queryItems(query: dev.raven.core.pages.ItemQuery) = emptyList<dev.raven.core.model.MediaItem>()
        })
        pick("Steady")
        compose.onNodeWithText("Looks good").assertIsDisplayed()
        compose.onNodeWithText("Help me choose the rest").assertDoesNotExist()
    }
    @Test @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    fun setupLookSideways() {
        setupShot("phone-setup-look-sideways", dev.raven.core.setup.SetupStep.LOOK)
        pick("Steady")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-setup-look-chosen-sideways.png")
        compose.onNodeWithText("Looks good").assertIsDisplayed()
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletSetupLook() {
        setupShot("tablet-setup-look", dev.raven.core.setup.SetupStep.LOOK)
        pick("Marquee")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tablet-setup-look-chosen.png")
        compose.onNodeWithText("Help me choose the rest").performClick(); settle(1_200)
        compose.onNodeWithText("Finish now").performClick(); settle(1_200)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/tablet-setup-look-result.png")
        compose.onNodeWithText("Use this look").assertIsDisplayed()
    }

    private suspend fun weekend(c: AppContainer) {
        c.displaySettings.useProfile("user-1", "phone")
        c.displaySettings.createProfile("user-1", "Train", from = "phone")
        c.displaySettings.savePrefs("user-1", DisplayPrefs(tagline = false))
        c.startProfile("Weekend", c.displaySettings.activeProfile("user-1").first())
    }
    /** A new display profile: as it started, a style from pictures, or every question; Back returns to the three. */
    @Test fun newProfileLook() {
        shoot("phone-new-profile", setup = { weekend(it) }) { dev.raven.mobile.ui.NewProfileHost(it) }
        listOf("How should Weekend look?", "Same as Train", "Copies everything from the profile you used until now", "Choose a style", "Help me choose").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Choose a style").performClick(); settle(1_200)
        compose.onNodeWithText("Choose your look").assertIsDisplayed()
        compose.onNodeWithText("Skip the rest").assertDoesNotExist()
        compose.onNodeWithText("Back").performClick(); settle(800)
        compose.onNodeWithText("Help me choose").performClick(); settle(1_200)
        compose.onNodeWithContentDescription("Question 1 of 5").assertExists()
        pick("Marquee")
        compose.onNodeWithText("Finish now").performClick(); settle(1_200)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/phone-new-profile-result.png")
        compose.onNodeWithText("Use this look").performClick(); settle(1_000)
        compose.onNodeWithText("How should Weekend look?").assertDoesNotExist()
        check(shot!!.newProfile.value == null && prefsNow().style == dev.raven.core.pages.AppStyle.MARQUEE) { "answered, and the new profile has it" }
        kotlinx.coroutines.runBlocking {
            val c = shot!!
            c.displaySettings.useProfile("user-1", c.displaySettings.profiles("user-1").first().first { it.name == "Train" }.id)
        }
        check(prefsNow().let { it.style == null && !it.tagline }) { "the one it was copied from is as it was" }
    }
    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun newProfileLookSmallPhone() = shoot("phone-new-profile-small", setup = { weekend(it) }) { dev.raven.mobile.ui.NewProfileHost(it) }
    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun setupLookSmallPhone() = setupShot("phone-setup-look-small", dev.raven.core.setup.SetupStep.LOOK)
    @Test fun setupSubtitles() = setupShot("phone-setup-subtitles", dev.raven.core.setup.SetupStep.SUBTITLES)
    @Test fun setupSpoilers() = setupShot("phone-setup-spoilers", dev.raven.core.setup.SetupStep.SPOILERS)
    @Test fun setupSound() = setupShot("phone-setup-sound", dev.raven.core.setup.SetupStep.SOUND)
    @Test fun setupDone() = setupShot("phone-setup-done", dev.raven.core.setup.SetupStep.DONE)
}
