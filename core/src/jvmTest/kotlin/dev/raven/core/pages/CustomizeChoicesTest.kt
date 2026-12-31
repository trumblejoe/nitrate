package dev.raven.core.pages

import dev.raven.core.words.joinedAll
import dev.raven.core.words.words
import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import dev.raven.core.rows.RowSize
import dev.raven.core.rows.RowStyle
import dev.raven.core.themes.TitleThemes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Customize's questions set: a layout, an atmosphere, how much is written, a rows' look, and how far each reaches. */
class CustomizeChoicesTest {
    private val movies = PageKeys.library("films")
    private val glass = Styles.pick(DisplayPrefs(), AppStyle.GLASS)

    @Test fun `a layout for every page reaches this page too, and leaves other pages' own choices`() {
        val own = PageLooks.choose(PageLooks.choose(glass, movies, PageLook(captionSize = CaptionSize.COMPACT), false), PageKeys.HOME, LayoutPreset.STEADY.look, false)
        val after = PageLooks.choose(own, PageKeys.HOME, LayoutPreset.STACKED.look, true)
        assertEquals(LayoutPreset.STACKED.look, PageLooks.defaults(after, PageKeys.HOME).shape)
        assertFalse(PageLooks.hasOwn(after, PageKeys.HOME))
        assertEquals(LayoutPreset.STACKED.look.copy(captionSize = CaptionSize.COMPACT), PageLooks.resolved(after, movies).shape)
    }

    @Test fun `one choice for every page leaves the page's other choices its own`() {
        val own = PageLooks.choose(glass, PageKeys.HOME, PageLook(arrangement = PageArrangement.STACKED, cardSpacing = CardSpacing.ROOMY), false)
        val after = PageLooks.choose(own, PageKeys.HOME, PageLook(cardSpacing = CardSpacing.TIGHT), true)
        assertEquals(CardSpacing.TIGHT, after.tvCardSpacing)
        assertEquals(PageLook(arrangement = PageArrangement.STACKED), after.pageLooks[PageKeys.HOME])
        assertEquals(PageArrangement.FULL_ART, after.tvArrangement)
    }

    @Test fun `a page alone changes only that page`() {
        val after = PageLooks.choose(glass, PageKeys.HOME, LayoutPreset.STEADY.look, false)
        assertEquals(LayoutPreset.STEADY.look, PageLooks.resolved(after, PageKeys.HOME).shape)
        assertEquals(PageLooks.defaults(glass, movies), PageLooks.resolved(after, movies))
    }

    @Test fun `information levels set the facts and nothing else`() {
        val marks = DisplayPrefs(watchedMarks = false, logos = false, cast = false)
        assertEquals(InformationLevel.EVERYTHING, InformationLevel.matching(marks))
        InformationLevel.entries.forEach { assertEquals(it, InformationLevel.matching(it.apply(marks))) }
        assertEquals(marks, InformationLevel.EVERYTHING.apply(InformationLevel.MINIMAL.apply(marks)))
        assertNull(InformationLevel.matching(DisplayPrefs(genres = false)))
    }

    @Test fun `a theme for every page, one page having its own or none`() {
        val every = Atmosphere.withTheme(DisplayPrefs(), PageKeys.HOME, PageTheme.UNDERWATER, everyPage = true)
        assertEquals(PageTheme.UNDERWATER, Atmosphere.theme(every, movies))
        val plain = Atmosphere.withTheme(every, movies, PageTheme.NONE, everyPage = false)
        assertEquals(PageTheme.NONE, Atmosphere.theme(plain, movies))
        assertEquals(PageTheme.UNDERWATER, Atmosphere.theme(plain, PageKeys.HOME))
        assertTrue(Atmosphere.hasOwn(plain, movies) && !Atmosphere.hasOwn(plain, PageKeys.HOME))
        // The same as every page's is no longer its own, and none anywhere leaves nothing stored.
        assertEquals(every, Atmosphere.withTheme(plain, movies, null, everyPage = false))
        // One chosen for the page is its own, though every page has it too.
        assertTrue(Atmosphere.hasOwn(Atmosphere.withTheme(every, movies, PageTheme.UNDERWATER, everyPage = false), movies))
        assertEquals(DisplayPrefs(), Atmosphere.withTheme(every, PageKeys.HOME, PageTheme.NONE, everyPage = true))
    }

    @Test fun `choosing a theme with effects off turns them on, None doesn't`() {
        val off = DisplayPrefs(effects = dev.raven.core.effects.EffectsPrefs(on = false))
        assertTrue(Atmosphere.withTheme(off, PageKeys.HOME, PageTheme.FLOWERS, everyPage = false).effects.on)
        assertFalse(Atmosphere.withTheme(off, PageKeys.HOME, PageTheme.NONE, everyPage = false).effects.on)
    }

    @Test fun `a background for every page, and a page's own`() {
        val every = Atmosphere.withBackdrop(DisplayPrefs(), PageKeys.HOME, PageBackdrop.OCEAN, everyPage = true)
        assertEquals(PageBackdrop.OCEAN, Atmosphere.backdrop(every, movies))
        val own = Atmosphere.withBackdrop(every, movies, PageBackdrop.BLACK, everyPage = false)
        assertEquals(PageBackdrop.BLACK, Atmosphere.backdrop(own, movies))
        assertEquals(PageBackdrop.OCEAN, Atmosphere.backdrop(own, PageKeys.HOME))
        assertEquals(every, Atmosphere.withBackdrop(own, movies, null, everyPage = false))
        assertEquals(DisplayPrefs(), Atmosphere.withBackdrop(every, PageKeys.HOME, null, everyPage = true))
    }

    @Test fun `title themes on every page leave details pages, playlists and collections alone`() {
        val every = Atmosphere.withTitleThemes(DisplayPrefs(), PageKeys.HOME, on = true, everyPage = true)
        assertTrue(TitleThemes.on(every, PageKeys.HOME) && TitleThemes.on(every, movies))
        listOf(PageKeys.DETAILS, PageKeys.PLAYLISTS, PageKeys.COLLECTIONS).forEach { assertFalse(TitleThemes.on(every, it), it) }
        assertFalse(TitleThemes.on(Atmosphere.withTitleThemes(every, movies, on = false, everyPage = false), movies))
    }

    @Test fun `a row's look is the pick it was given, and others are none of them`() {
        val row = RowDisplay(RowStyle.FILM_STRIP, wrapRound = true)
        RowPick.entries.forEach { assertEquals(it, RowPick.matching(it.apply(row))); assertTrue(it.apply(row).wrapRound) }
        assertNull(RowPick.matching(row))
        assertNull(RowPick.matching(RowDisplay(size = RowSize.SMALL)))
    }

    @Test fun `layouts and cards are apart, for every page and for one`() {
        val square = PageLooks.choose(glass, PageKeys.HOME, PageLook(cardCorners = CardCorners.SQUARE), false)
        assertTrue(PageLooks.hasOwnCards(square, PageKeys.HOME) && !PageLooks.hasOwn(square, PageKeys.HOME))
        // Home follows every page's layout, its cards its own; and a layout chosen for it leaves them, as going back does.
        val every = PageLooks.chooseForEvery(square, LayoutPreset.STACKED.look)
        assertEquals(LayoutPreset.STACKED.look.copy(cardCorners = CardCorners.SQUARE), PageLooks.resolved(every, PageKeys.HOME).copy(focusStyle = null, cardSpacing = null))
        val steady = PageLooks.choose(every, PageKeys.HOME, LayoutPreset.STEADY.look, false)
        assertEquals(CardCorners.SQUARE, PageLooks.resolved(steady, PageKeys.HOME).cardCorners)
        assertEquals(every, PageLooks.reset(steady, PageKeys.HOME))
        assertEquals(LayoutPreset.STEADY, LayoutPreset.matching(PageLooks.resolved(PageLooks.resetCards(steady, PageKeys.HOME), PageKeys.HOME)))
        // Cards for every page reach a page with only a layout of its own.
        val roomy = PageLooks.chooseForEvery(PageLooks.resetCards(steady, PageKeys.HOME), PageLook(cardSpacing = CardSpacing.ROOMY))
        assertEquals(CardSpacing.ROOMY, PageLooks.resolved(roomy, PageKeys.HOME).cardSpacing)
        assertEquals(LayoutPreset.STEADY, LayoutPreset.matching(PageLooks.resolved(roomy, PageKeys.HOME)))
    }

    @Test fun `there is one layout for each arrangement`() {
        assertEquals(PageArrangement.entries.toSet(), LayoutPreset.entries.map { it.look.arrangement }.toSet())
        assertEquals(PageArrangement.entries.size, LayoutPreset.entries.size)
    }

    @Test fun `every page's layout changes while a page keeps the whole of its own`() {
        val own = PageLooks.choose(glass.copy(tvArrangement = PageArrangement.STACKED), PageKeys.HOME, PageLook(captionSize = CaptionSize.MINIMAL), false)
        val looked = PageLooks.resolved(own, PageKeys.HOME)
        val after = PageLooks.chooseForEvery(own, LayoutPreset.ONE_TITLE.look)
        assertEquals(LayoutPreset.ONE_TITLE.look, PageLooks.defaults(after, PageKeys.HOME).shape)
        assertEquals(looked, PageLooks.resolved(after, PageKeys.HOME))
        // The same as every page's now: no longer its own.
        assertFalse(PageLooks.hasOwn(PageLooks.chooseForEvery(after, looked), PageKeys.HOME))
    }

    @Test fun `a page can be automatic where every page has a background`() {
        val every = Atmosphere.withBackdrop(DisplayPrefs(), PageKeys.HOME, PageBackdrop.OCEAN, everyPage = true)
        val own = Atmosphere.withBackdrop(every, movies, PageBackdrop.AUTOMATIC, everyPage = false)
        assertTrue(Atmosphere.hasOwn(own, movies))
        assertEquals(null, Atmosphere.backdrop(own, movies))
        assertEquals(PageBackdrop.OCEAN, Atmosphere.backdrop(own, PageKeys.HOME))
        assertEquals(DisplayPrefs(), Atmosphere.withBackdrop(every, PageKeys.HOME, PageBackdrop.AUTOMATIC, everyPage = true))
    }

    @Test fun `the atmosphere names everything that's on`() {
        fun called(p: DisplayPrefs) = Atmosphere.called(p, PageKeys.HOME)
        assertEquals(PageBackdrop.AUTOMATIC.label, called(DisplayPrefs()))
        val both = Atmosphere.withTheme(Atmosphere.withBackdrop(DisplayPrefs(), PageKeys.HOME, PageBackdrop.MIDNIGHT, true), PageKeys.HOME, PageTheme.DEEP_SPACE, true)
        assertEquals(listOf(PageBackdrop.MIDNIGHT.label, PageTheme.DEEP_SPACE.label).joinedAll(words("words_comma")), called(both))
        // With effects off no scene shows; holiday effects need them on.
        assertEquals(PageBackdrop.MIDNIGHT.label, called(both.copy(effects = both.effects.copy(on = false))))
        assertTrue(Atmosphere.withHolidays(both.copy(effects = both.effects.copy(on = false)), true).effects.on)
        assertFalse(Atmosphere.holidays(Atmosphere.withHolidays(both, false)))
    }

    @Test fun `a page follows every page's atmosphere again`() {
        val own = Atmosphere.withTitleThemes(Atmosphere.withBackdrop(Atmosphere.withTheme(DisplayPrefs(), movies, PageTheme.FLOWERS, false), movies, PageBackdrop.BLACK, false), movies, true, false)
        assertTrue(Atmosphere.hasOwn(own, movies))
        val back = Atmosphere.withTitleThemes(Atmosphere.withBackdrop(Atmosphere.withTheme(own, movies, null, false), movies, null, false), movies, null, false)
        assertFalse(Atmosphere.hasOwn(back, movies))
        // Given what every page has, title themes are no longer its own; a kind of page with its own switch keeps its answer.
        assertFalse(Atmosphere.hasOwn(Atmosphere.switchTitleThemes(DisplayPrefs(titleThemes = mapOf(movies to true)), movies, false), movies))
    }

    @Test fun `a page's own information is all of it, and stays when every page's changes`() {
        val base = InformationLevel.EVERYTHING.apply(DisplayPrefs(cast = false))
        val own = PageInformation.change(base, movies, InformationLevel.MINIMAL::apply)
        assertEquals(InformationLevel.EVERYTHING, InformationLevel.matching(own))
        assertEquals(InformationLevel.MINIMAL, PageInformation.level(own, movies))
        // The page reads it in the usual fields, a section of it too; another page doesn't.
        assertFalse(PageLooks.forPage(own, movies).genres)
        assertFalse(PageLooks.forPage(own, "$movies/genres").genres)
        assertTrue(PageLooks.forPage(own, PageKeys.HOME).genres)
        val single = PageInformation.changeEvery(own) { it.copy(year = false) }
        assertTrue(!single.year && PageInformation.forPage(single, movies).year)
        // The same as every page's, by either's change: no longer its own.
        assertFalse(PageInformation.hasOwn(PageInformation.changeEvery(own, InformationLevel.MINIMAL::apply), movies))
        assertEquals(base, PageInformation.change(own, movies, InformationLevel.EVERYTHING::apply))
        assertEquals(base, PageInformation.likeEveryPage(own, movies))
    }
}
