package dev.raven.core.pages

import dev.raven.core.details.DetailsLook
import dev.raven.core.look.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StylesTest {
    @Test fun `Glass is exactly the defaults, so nobody who never changed anything sees a difference`() {
        assertEquals(DisplayPrefs(), AppStyle.GLASS.settings)
        val picked = Styles.pick(DisplayPrefs(), AppStyle.GLASS)
        assertEquals(DisplayPrefs(style = AppStyle.GLASS), picked)
        assertTrue(Styles.state(picked, tv = true).changes.isEmpty())
    }

    @Test fun `every style is its own theme and differs from the others`() {
        AppStyle.entries.filter { it != AppStyle.STEADY }.forEach { assertEquals(it.theme, it.settings.appTheme) }
        assertEquals(AppTheme.entries.toSet(), AppStyle.entries.mapNotNull { it.theme }.toSet())
        val looks = AppStyle.entries.map { s -> StyleSetting.entries.map { it.read(s.settings) } }
        assertEquals(looks.size, looks.toSet().size)
    }

    @Test fun `a style sets its settings and leaves the rest alone`() {
        val mine = DisplayPrefs(genres = false, hideSpoilers = true, chatOn = false, easyMode = true, cast = false)
        val picked = Styles.pick(mine, AppStyle.ARCHIVE)
        assertEquals(PageArrangement.STACKED, picked.tvArrangement)
        assertEquals(DetailsLayout.CATALOGUE, picked.detailsLayout)
        assertTrue(picked.detailsStyle.classic)
        assertEquals(BrowseView.LIST, picked.libraryView)
        assertTrue(picked.tvRailStays)
        assertEquals(AppTheme.ARCHIVE, picked.appTheme)
        assertFalse(picked.genres); assertTrue(picked.hideSpoilers); assertFalse(picked.chatOn); assertTrue(picked.easyMode); assertFalse(picked.cast)
    }

    @Test fun `pages with their own layout are kept and listed as changes, and Back to the style clears them`() {
        val own = PageLook(arrangement = PageArrangement.STACKED)
        val picked = Styles.pick(DisplayPrefs(pageLooks = mapOf("home" to own)), AppStyle.MARQUEE)
        assertEquals(own, picked.pageLooks["home"])
        assertEquals(listOf<StyleChange>(StyleChange.Page("home")), Styles.state(picked, tv = true).changes)
        // The phone has no per-page layouts of the TV's kind.
        assertTrue(Styles.state(picked, tv = false).changes.isEmpty())
        val back = Styles.reset(picked)
        assertTrue(back.pageLooks.isEmpty())
        assertTrue(Styles.state(back, tv = true).changes.isEmpty())
    }

    @Test fun `a change shows against the style, one undo puts it back, and the TV's own settings count only on TV`() {
        val picked = Styles.pick(DisplayPrefs(), AppStyle.PAPER)
        val changed = picked.copy(tvMenu = TvMenuStyle.RADIAL, seasonLayout = SeasonLayout.GRID)
        assertEquals(
            listOf<StyleChange>(StyleChange.Setting(StyleSetting.MENU), StyleChange.Setting(StyleSetting.SEASON_LAYOUT)),
            Styles.state(changed, tv = true).changes,
        )
        assertEquals(listOf<StyleChange>(StyleChange.Setting(StyleSetting.SEASON_LAYOUT)), Styles.state(changed, tv = false).changes)
        val undone = Styles.undo(changed, StyleChange.Setting(StyleSetting.MENU))
        assertEquals(TvMenuStyle.LEFT, undone.tvMenu)
        assertEquals(SeasonLayout.GRID, undone.seasonLayout)
        assertEquals(AppStyle.PAPER, undone.style)
    }

    @Test fun `how Home opens is the phone's own, set by the styles made of artwork`() {
        assertEquals(MobileHome.LARGE_TITLE, DisplayPrefs().mobileHome)
        assertEquals(setOf(AppStyle.SIGNAL, AppStyle.DRENCH), AppStyle.entries.filter { it.settings.mobileHome == MobileHome.ARTWORK_ROWS }.toSet())
        val changed = Styles.pick(DisplayPrefs(), AppStyle.GLASS).copy(mobileHome = MobileHome.ARTWORK_ROWS)
        assertEquals(listOf<StyleChange>(StyleChange.Setting(StyleSetting.MOBILE_HOME)), Styles.state(changed, tv = false).changes)
        assertTrue(Styles.state(changed, tv = true).changes.isEmpty())
        val row = dev.raven.core.rows.MediaRow("home/latest/a", dev.raven.core.words.Words.plain("Latest"), emptyList(), dev.raven.core.rows.RowDisplay())
        assertEquals(dev.raven.core.rows.RowStyle.POSTER, MobileHome.LARGE_TITLE.display(row).style)
        assertEquals(dev.raven.core.rows.RowStyle.WIDE, MobileHome.ARTWORK_ROWS.display(row).style)
    }

    @Test fun `Steady sets Home, libraries and details pages, and keeps the theme and menu`() {
        val mine = DisplayPrefs(appTheme = AppTheme.PAPER, tvMenu = TvMenuStyle.LEFT, tvRailStays = true)
        val picked = Styles.pick(mine, AppStyle.STEADY)
        assertEquals(PageArrangement.STEADY, picked.tvArrangement)
        assertEquals(DetailsLook.STEADY.style, picked.detailsStyle)
        assertEquals(BrowseView.STEADY, picked.libraryView)
        assertEquals(AppTheme.PAPER, picked.appTheme)
        assertEquals(TvMenuStyle.LEFT, picked.tvMenu)
        assertTrue(picked.tvRailStays)
        // Another theme or menu later is no change against it, and its layout is the Look of the same name.
        assertTrue(Styles.state(picked.copy(appTheme = AppTheme.SOFT, tvMenu = TvMenuStyle.TOP), tv = true).changes.isEmpty())
        assertEquals(LayoutPreset.STEADY.look, PageLooks.defaults(picked, "home").shape)
    }

    @Test fun `a library shown in a view of its own is a change, on the TV`() {
        val picked = Styles.pick(DisplayPrefs(), AppStyle.STEADY)
        val views = mapOf("films" to setOf(BrowseView.GRID, BrowseView.STEADY), "shows" to setOf(BrowseView.STEADY))
        assertEquals(listOf<StyleChange>(StyleChange.Library("films")), Styles.state(picked, tv = true, views).changes)
    }

    @Test fun `any Classic details page is Classic, whatever parts it keeps for later`() {
        val picked = Styles.pick(DisplayPrefs(), AppStyle.ARCHIVE)
        val classicOther = picked.copy(detailsStyle = DetailsLook.CLASSIC.style.copy(touches = setOf(dev.raven.core.details.DetailsTouch.MOTION)))
        assertTrue(Styles.state(classicOther, tv = true).changes.isEmpty())
    }

    @Test fun `nothing picked is the user's own, with nothing to compare`() {
        val state = Styles.state(DisplayPrefs(tvMenu = TvMenuStyle.TOP), tv = true)
        assertNull(state.style)
        assertTrue(state.changes.isEmpty())
    }

    @Test fun `Easy mode suggests Soft once, and never switches by itself`() {
        val glass = Styles.pick(DisplayPrefs(), AppStyle.GLASS)
        val easy = glass.withEasyMode(true)
        assertTrue(StyleSuggestion.due(glass, easy))
        assertEquals(AppStyle.GLASS, easy.style)
        val declined = StyleSuggestion.answer(easy, take = false)
        assertEquals(AppStyle.GLASS, declined.style)
        assertFalse(StyleSuggestion.due(declined.withEasyMode(false), declined.withEasyMode(false).withEasyMode(true)))
        val taken = StyleSuggestion.answer(easy, take = true)
        assertEquals(AppStyle.SOFT, taken.style)
        assertEquals(AppTheme.SOFT, taken.appTheme)
        // Already on Soft: nothing to suggest.
        val soft = Styles.pick(DisplayPrefs(), AppStyle.SOFT)
        assertFalse(StyleSuggestion.due(soft, soft.withEasyMode(true)))
    }

    @Test fun `styles round-trip through the stored settings`() {
        val picked = Styles.pick(DisplayPrefs(), AppStyle.SIGNAL)
        val json = kotlinx.serialization.json.Json { encodeDefaults = false; ignoreUnknownKeys = true }
        assertEquals(picked, json.decodeFromString(DisplayPrefs.serializer(), json.encodeToString(DisplayPrefs.serializer(), picked)))
    }

    @Test fun `a style says what it would replace before it does, and then replaces all of it`() {
        val mine = Styles.pick(DisplayPrefs(), AppStyle.GLASS).copy(tvMenu = TvMenuStyle.TOP, pageLooks = mapOf("home" to PageLook(arrangement = PageArrangement.STACKED)))
        val views = mapOf("films" to setOf(BrowseView.LIST))
        val replaced = Styles.replaces(mine, AppStyle.SIGNAL, tv = true, views, listOf("home/next_up"))
        assertTrue(StyleChange.Page("home") in replaced && StyleChange.Library("films") in replaced && StyleChange.Row("home/next_up") in replaced)
        val parts = Styles.byPart(replaced)
        assertEquals(StylePart.COLORS, parts.first().part)
        assertEquals(StylePartChange(StylePart.MENU, StyleSetting.MENU, 0), parts.last())
        // Every setting listed is one that differs, and none differs once it's used.
        val used = Styles.whole(mine, AppStyle.SIGNAL)
        assertTrue(Styles.replaces(used, AppStyle.SIGNAL, tv = true).isEmpty() && used.pageLooks.isEmpty())
        // The phone lists the TV's pages, which go too, but not the TV's settings it doesn't have.
        val phone = Styles.replaces(mine, AppStyle.SIGNAL, tv = false)
        assertTrue(StyleChange.Page("home") in phone && StyleChange.Setting(StyleSetting.MENU) !in phone)
    }

    @Test fun `Steady never says it replaces the colors or the menu`() {
        val mine = Styles.pick(DisplayPrefs(), AppStyle.PAPER).copy(tvMenu = TvMenuStyle.RADIAL)
        val parts = Styles.byPart(Styles.replaces(mine, AppStyle.STEADY, tv = true)).map { it.part }
        assertTrue(StylePart.COLORS !in parts && StylePart.MENU !in parts && StylePart.LAYOUT in parts)
    }
}
