package dev.nitrate.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.ui.pressable
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.graphics.toAwtImage
import dev.nitrate.android.AppContainer
import dev.nitrate.core.downloads.MemoryDownloadStore
import dev.nitrate.core.update.UpdateChannel
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals

/**
 * The desktop window as people first see it, against [FakeServer]: Home, then Settings (two panes
 * in a wide window), drawn offscreen. Pictures land in build/outputs/desktop for a look.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopWindowTest {
    private fun container(server: dev.nitrate.core.MediaServer = FakeServer()): AppContainer {
        val home = kotlin.io.path.createTempDirectory("nitrate-desktop-test").toFile()
        val platform = DesktopPlatform(
            DesktopVersion("0.1.0", 1, UpdateChannel.NONE),
            DesktopFolders(File(home, "data"), File(home, "cache"), File(home, "downloads")),
        )
        return AppContainer(platform, "test", "0", serverOverride = server, downloadStoreOverride = MemoryDownloadStore())
            // The sample server's waiting invite would open its question over every page.
            .apply { partnerInviteSeen("rq1") }
    }

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val out = File("build/outputs/desktop").apply { mkdirs() }
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    private fun SemanticsNodeInteractionsProvider.assertSpeaks(name: String) {
        val silent = dev.nitrate.testing.A11y.silent(this)
        check(silent.isEmpty()) { "$name: a screen reader would say nothing for:\n" + silent.joinToString("\n") }
    }

    private val railStops = setOf("Home", "Search", "Remote", "Library", "Downloads", "Settings")

    private val settingsTab = hasText("Settings") or hasContentDescription("Settings")

    @Test
    fun opensHome() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        // Home's rows from the fake library.
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Nitrate", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        save("desktop-home")
        assertTrue(onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty(), "the Settings tab is there")
        assertSpeaks("desktop-home")
    }

    /**
     * The phone's remote steers the PC as it does a TV: the PC says it takes the arrow pad and the
     * choosing commands, Show on opens the title's page, and Type searches for the words.
     */
    @Test
    fun thePhoneRemoteSteersIt() = runDesktopComposeUiTest(1280, 800) {
        val server = FakeServer()
        val c = container(server)
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        for (command in listOf("MoveUp", "Select", "Back", "GoHome", "GoToSearch", "DisplayContent", "SendString")) {
            assertTrue(command in server.acceptedCommands, "the PC reports $command")
        }
        // Show on SG2: the show's page.
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("DisplayContent", mapOf("ItemId" to server.series.id, "ItemType" to "Series")))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Seasons", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        save("desktop-remote-details")
        // Type on SG2: back to the main screen, searching for the words.
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("SendString", mapOf("String" to "Night Reel")))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Night Reel")).fetchSemanticsNodes().any { n -> n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.EditableText) } }
        waitForIdle()
        save("desktop-remote-search")
        // Go to Home.
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("GoHome", emptyMap()))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Night Reel")).fetchSemanticsNodes().none { n -> n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.EditableText) } }
    }

    /**
     * The phone remote's arrows move focus round the page on the PC (a desktop's own arrow keys
     * don't; only Tab does): down the rail, right into a row, along it, left back to the rail, with
     * the focus ring showing where it is.
     */
    @Test
    fun thePhoneRemotesArrowsMoveFocus() = runDesktopComposeUiTest(1280, 800) {
        val server = FakeServer()
        val c = container(server)
        // Continue Watching and Next Up as two rows, so there is a next row to go down to.
        kotlinx.coroutines.runBlocking { c.displaySettings.savePrefs(server.userId, dev.nitrate.core.pages.DisplayPrefs(combineContinueNextUp = false)) }
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        fun focused(): String = onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { n ->
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString().orEmpty()
        }
        fun press(command: String): String {
            server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General(command, emptyMap()))
            waitForIdle()
            return focused()
        }
        assertEquals("Home", press("MoveDown"), "the first arrow focuses the first thing on the page")
        assertEquals("Search", press("MoveDown"))
        assertEquals("Remote", press("MoveDown"))
        // The large title's own buttons (it isn't a card in its row as well), then the row beside it.
        val large = press("MoveRight")
        assertTrue(large.startsWith("Resume"), "right from the rail reaches the large title's Resume ($large)")
        press("MoveRight")
        assertTrue(onAllNodes(hasContentDescription("Details of Nitrate") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty(), "then its Details")
        val card = press("MoveRight")
        assertTrue(card.isNotEmpty() && !card.startsWith("Resume"), "then the rows ($card)")
        repeat(4) { if (!focused().contains("S2:E4")) press("MoveUp") }
        assertTrue(focused().contains("S2:E4"), "up to the first row (${focused()})")
        val top = onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().first().let { it.positionInRoot.y to it.boundsInRoot.top }
        assertTrue(top.first >= 56f && top.second - top.first < 4f, "the card stands below Home's bar (at $top)")
        save("desktop-remote-focus")
        val down = press("MoveDown")
        assertTrue(down.contains("S2:E5"), "down to the next row ($down)")
        press("MoveLeft")
        var left = focused()
        repeat(3) { if (left !in railStops) left = press("MoveLeft") }
        assertTrue(left in railStops, "left, past the large title, back to the rail ($left)")
    }

    /**
     * A keyboard on the pages: the arrows move focus (a desktop's own arrows don't; `PageKeys`), M goes to the menu,
     * Enter opens the focused card, Ctrl+F searches from any page, Ctrl+, opens Settings
     * and F1 lists the keys.
     */
    @Test
    fun theKeyboardFindsItsWayAround() = runDesktopComposeUiTest(1280, 800) {
        try { keyboardFindsItsWayAround() } finally { dev.nitrate.mobile.ui.PageKeys.listShowing.value = false }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.keyboardFindsItsWayAround() {
        val server = FakeServer()
        val c = container(server)
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        fun focused(): String = onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { n ->
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString().orEmpty()
        }
        fun press(key: androidx.compose.ui.input.key.Key, held: List<androidx.compose.ui.input.key.Key> = emptyList()): String {
            // Nothing focused (back on a page): in the app the window's own onKeyEvent takes the key;
            // there's no window here, so one arrow (the phone remote's, the same move) focuses first.
            if (onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isEmpty()) {
                server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("MoveDown", emptyMap()))
                waitForIdle()
            }
            // On the app's own thread, as a real key is (a key that opens a page navigates there).
            val node = onAllNodes(androidx.compose.ui.test.isFocused()).onFirst()
            runOnUiThread {
                node.performKeyInput {
                    held.forEach { keyDown(it) }
                    pressKey(key)
                    held.reversed().forEach { keyUp(it) }
                }
            }
            waitForIdle()
            return focused()
        }
        val K = androidx.compose.ui.input.key.Key
        // Nothing has focus yet, so the window's own onKeyEvent takes the first arrow (no window here):
        // the same move as the phone remote's arrow.
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("MoveDown", emptyMap()))
        waitForIdle()
        assertEquals("Home", focused(), "the first arrow focuses the first thing on the page")
        assertEquals("Search", press(K.DirectionDown))
        assertEquals("Remote", press(K.DirectionDown))
        assertTrue(press(K.DirectionRight).startsWith("Resume"), "right from the rail reaches the large title's Resume")
        press(K.DirectionRight)
        press(K.DirectionRight)
        repeat(4) { if (!focused().contains("S2:E4")) press(K.DirectionUp) }
        assertTrue(focused().contains("S2:E4"), "past its Details, the rows (${focused()})")
        save("desktop-keys-focus")
        // Enter opens the focused card; coming back, it has focus again. (Esc goes back through the
        // window's own back, which a test has no window for: the phone remote's Go home comes back.)
        val opened = focused()
        press(K.Enter)
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isEmpty() }
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("GoHome", emptyMap()))
        waitUntil(timeoutMillis = 15_000) { focused() == opened }
        // Page Down: a few rows down the page; Home: back up to the top.
        val below = press(K.PageDown)
        assertTrue(below.isNotEmpty() && below != opened, "Page Down moves down the page ($below)")
        assertTrue(press(K.MoveHome) != below, "Home goes back up")
        // A title's page (the phone remote's Show on, as in thePhoneRemoteSteersIt).
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("DisplayContent", mapOf("ItemId" to server.series.id, "ItemType" to "Series")))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isEmpty() }
        // M from the title's page: back to the main screen, with the menu's chosen tab focused.
        press(K.M)
        waitUntil(timeoutMillis = 15_000) { focused() == "Home" }
        // Ctrl+F: Search, with the words box to type in.
        press(K.F, listOf(K.CtrlLeft))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        // Keys typed into it stay there: P, M and / with the box focused never play, go to the menu
        // or search (the box takes them first; the letters themselves come as Windows' typed
        // characters, which a test's key presses don't make, so focus staying put is the check).
        val box = onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst()
        box.performClick()
        waitForIdle()
        runOnUiThread { box.performKeyInput { pressKey(K.P); pressKey(K.M); pressKey(K.Slash) } }
        waitForIdle()
        assertTrue(onAllNodes(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty(), "the search box keeps focus while typing")
        // F1: every key, listed.
        press(K.F1)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Keyboard shortcuts")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        // The list is a dialog, a root of its own: its own picture.
        javax.imageio.ImageIO.write(onAllNodes(androidx.compose.ui.test.isRoot()).onLast().captureToImage().toAwtImage(), "png", File("build/outputs/desktop/desktop-keys-list.png"))
        assertSpeaks("desktop-keys-list")
        onAllNodes(hasText("Done")).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("In the player")).fetchSemanticsNodes().isEmpty() }
        // Ctrl+,: Settings (where Tools has the list too).
        press(K.Comma, listOf(K.CtrlLeft))
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Picture & Sound")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** A focused card: P plays it, as the mouse's round Play does. */
    @Test
    fun aFocusedCardPlaysWithP() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        val played = mutableListOf<dev.nitrate.core.model.MediaItem>()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.mobile.ui.LocalForcedDark provides true, dev.nitrate.mobile.ui.LocalAppContainer provides c) {
                dev.nitrate.mobile.ui.ProvideDisplayPrefs(c, "user-1") {
                    dev.nitrate.mobile.ui.NitrateTheme {
                        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                            val actions = dev.nitrate.mobile.ui.AppActions(c, androidx.navigation.compose.rememberNavController(), play = { item, _ -> played += item })
                            dev.nitrate.mobile.ui.MainScreen(actions, onSignedOut = {})
                        }
                    }
                }
            }
        }
        val playable = androidx.compose.ui.test.SemanticsMatcher("has a Play action") { n ->
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { null }.orEmpty().any { it.label == "Play" }
        }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(playable).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        onAllNodes(playable).onFirst().requestFocus()
        waitForIdle()
        onAllNodes(androidx.compose.ui.test.isFocused()).onFirst().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.P) }
        waitUntil(timeoutMillis = 5_000) { played.isNotEmpty() }
    }

    /**
     * How far apart the darkest and lightest parts of [text]'s first place on screen are (0–1): words
     * that read have a wide spread; white on cream (the light rail's old bug) a narrow one.
     */
    private fun androidx.compose.ui.test.ComposeUiTest.contrastOf(text: String): Float {
        val node = onAllNodes(hasText(text)).fetchSemanticsNodes().first()
        val image = onRoot().captureToImage().toAwtImage()
        val b = node.boundsInRoot
        var min = 1f
        var max = 0f
        for (x in b.left.toInt().coerceAtLeast(0) until b.right.toInt().coerceAtMost(image.width)) {
            for (y in b.top.toInt().coerceAtLeast(0) until b.bottom.toInt().coerceAtMost(image.height)) {
                val rgb = image.getRGB(x, y)
                val l = (0.2126f * ((rgb shr 16) and 255) + 0.7152f * ((rgb shr 8) and 255) + 0.0722f * (rgb and 255)) / 255f
                if (l < min) min = l
                if (l > max) max = l
            }
        }
        return max - min
    }

    /** The desktop is dark by default; light (a phone or tablet set to light) reads as well: the rail's words stand out in both. */
    @Test
    fun theRailReadsInDarkAndLight() {
        for (dark in listOf(true, false)) runDesktopComposeUiTest(1280, 800) {
            val c = container()
            setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir, dark = dark) }
            waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Settings")).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            val name = if (dark) "desktop-home" else "desktop-home-light"
            save(name)
            assertSpeaks(name)
            val spread = contrastOf("Settings")
            assertTrue(spread > 0.45f, "$name: the rail's \"Settings\" stands out from its panel (spread $spread)")
        }
    }

    /**
     * A mouse: the pointer over a card shows Play, and Play is the app's `actions.play` (in the app,
     * the guarded path: family checks, play guards, a show's episode through PlayTargets).
     */
    @Test
    fun aCardPlaysFromTheMouse() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        val played = mutableListOf<dev.nitrate.core.model.MediaItem>()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.mobile.ui.LocalForcedDark provides true, dev.nitrate.mobile.ui.LocalAppContainer provides c) {
                dev.nitrate.mobile.ui.ProvideDisplayPrefs(c, "user-1") {
                    dev.nitrate.mobile.ui.NitrateTheme {
                        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                            val actions = dev.nitrate.mobile.ui.AppActions(c, androidx.navigation.compose.rememberNavController(), play = { item, _ -> played += item })
                            dev.nitrate.mobile.ui.MainScreen(actions, onSignedOut = {})
                        }
                    }
                }
            }
        }
        val playable = androidx.compose.ui.test.SemanticsMatcher("has a Play action") { n ->
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { null }.orEmpty().any { it.label == "Play" }
        }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(playable).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(hasContentDescription("Play ", substring = true)).fetchSemanticsNodes().isEmpty(), "no Play until the pointer's there")
        onAllNodes(playable).onFirst().performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Play ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        save("desktop-card-hover-play")
        assertSpeaks("desktop-card-hover-play")
        val label = onAllNodes(hasContentDescription("Play ", substring = true)).fetchSemanticsNodes().first()
            .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].first()
        onAllNodes(hasContentDescription("Play ", substring = true)).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { played.isNotEmpty() }
        assertEquals("Play " + played.single().spokenTitle, label)
    }

    /** Home's large title with a mouse, which can't swipe: an arrow at each side while the pointer is over it, and a click on a dot. */
    /** A playlist everyone has their own of, which a group has a copy of: the pill goes from one page to the other, and back past both. */
    @Test
    fun thePillGoesFromTheUsersPlaylistToTheGroupsCopy() = runDesktopComposeUiTest(1280, 800) {
        val base = FakeServer()
        val server = dev.nitrate.testing.PlaylistsServer(base).apply { groupOnItsCopy() }
        val c = container(server)
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        fun says(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        base.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.General("DisplayContent", mapOf("ItemType" to "Playlist", "ItemId" to "reel-all")))
        // Their own: the seven they have left, and the group a press away.
        waitUntil(timeoutMillis = 10_000) { says("Individual") && says("7 items") }
        // On the window's own thread, as a press is: leaving a page checks for it.
        fun press(text: String) {
            val button = onAllNodes(hasText(text) or hasContentDescription(text)).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsActions.OnClick]
            runOnUiThread { button.action!!() }
        }
        press("Individual  ▾")
        waitUntil(timeoutMillis = 10_000) { says("4 of 10 watched") }
        waitForIdle()
        save("desktop-playlist-groups-copy")
        assertTrue(!says("Individual"), "one page took the other's place")
        press("Will  ▾")
        waitUntil(timeoutMillis = 10_000) { says("Individual") && says("7 items") && !says("of 10") }
        press("Back")
        waitUntil(timeoutMillis = 10_000) { !says("7 items") && !says("of 10") }
    }

    @Test
    fun theMouseTurnsTheLargeTitle() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        val next = hasContentDescription("Next title")
        val previous = hasContentDescription("Previous title")
        fun there(m: androidx.compose.ui.test.SemanticsMatcher) = onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
        /** The title in front: its Details button is the one on the picture (240 to 624 across). */
        fun front(name: String) = onAllNodes(hasContentDescription("Details of $name")).fetchSemanticsNodes().any { it.boundsInRoot.left in 240f..600f && it.boundsInRoot.width > 40f }
        waitUntil(timeoutMillis = 15_000) { front("Nitrate") }
        waitForIdle()
        assertTrue(!there(next) && !there(previous), "no arrows until the pointer's there")
        onRoot().performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(400f, 300f)) }
        waitUntil(timeoutMillis = 5_000) { there(next) }
        assertTrue(!there(previous), "nothing before the first")
        save("desktop-home-turn")
        assertSpeaks("desktop-home-turn")
        val at = onAllNodes(next).fetchSemanticsNodes().first().boundsInRoot.center
        onRoot().performMouseInput { click(at) }
        waitUntil(timeoutMillis = 5_000) { !front("Nitrate") && there(previous) }
        waitForIdle()
        save("desktop-home-turned")
        // The first dot: back to the first title.
        val foot = onAllNodes(hasText("Resume", substring = true)).fetchSemanticsNodes().map { it.boundsInRoot }.first { it.left in 240f..600f }.bottom
        onRoot().performMouseInput { click(androidx.compose.ui.geometry.Offset(420f, foot + 20f)) }
        waitUntil(timeoutMillis = 5_000) { front("Nitrate") }
    }

    /** A right-click does what holding does; a left click still taps, and the right never counts as a tap. */
    @Test
    fun rightClickIsTheLongPress() = runDesktopComposeUiTest(400, 300) {
        var taps = 0
        var holds = 0
        setContent {
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier.size(200.dp).testTag("card")
                    .pressable({ taps++ }, onLongClick = { holds++ }),
            )
        }
        onNodeWithTag("card").performMouseInput { rightClick(center) }
        waitForIdle()
        assertTrue(holds == 1 && taps == 0, "right-click: holds $holds, taps $taps")
        onNodeWithTag("card").performMouseInput { click(center) }
        waitForIdle()
        assertTrue(holds == 1 && taps == 1, "left click: holds $holds, taps $taps")
        // A keyboard: Shift+F10 (or the menu key) is the right-click.
        onNodeWithTag("card").requestFocus()
        onNodeWithTag("card").performKeyInput { keyDown(androidx.compose.ui.input.key.Key.ShiftLeft); pressKey(androidx.compose.ui.input.key.Key.F10); keyUp(androidx.compose.ui.input.key.Key.ShiftLeft) }
        waitForIdle()
        assertTrue(holds == 2 && taps == 1, "Shift+F10: holds $holds, taps $taps")
        onNodeWithTag("card").performKeyInput { keyDown(androidx.compose.ui.input.key.Key.ShiftLeft); pressKey(androidx.compose.ui.input.key.Key.M); keyUp(androidx.compose.ui.input.key.Key.ShiftLeft) }
        waitForIdle()
        assertTrue(holds == 3 && taps == 1, "Shift+M: holds $holds, taps $taps")
    }

    @Test
    fun opensSettingsInTwoPanes() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        setContent { DesktopContent(c, MutableStateFlow(null), c.platform.cacheDir) }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(settingsTab).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(settingsTab).onFirst().performClick()
        // Wide: the sections on the left and a page beside them.
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Display", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        save("desktop-settings")
        assertSpeaks("desktop-settings")
    }
}
