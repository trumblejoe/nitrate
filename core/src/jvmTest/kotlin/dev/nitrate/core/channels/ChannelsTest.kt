package dev.nitrate.core.channels

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class ChannelsTest {
    private fun p(start: Long, end: Long, title: String) = ChannelProgram("i-$title", start, end, title, null, "Episode", null, true)

    @Test fun timeSlotsReadPlainly() {
        assertEquals("Weekends 8:00–10:30", Channels.describe(ChannelBlock("Cartoons", listOf(6, 0), 480, 630, emptyList())).english())
        assertEquals("Weekdays 18:00–20:00", Channels.describe(ChannelBlock("News", listOf(1, 2, 3, 4, 5), 1080, 1200, emptyList())).english())
        assertEquals("Every day 23:00–1:00", Channels.describe(ChannelBlock("Late", (0..6).toList(), 1380, 60, emptyList())).english())
        assertEquals("Mon, Wed 7:05–8:00", Channels.describe(ChannelBlock("x", listOf(3, 1), 425, 480, emptyList())).english())
    }

    @Test fun whatsOnIsTheCurrentProgramOrTheNext() {
        val programs = listOf(p(0, 100, "A"), p(120, 200, "B"))
        assertEquals("A", Channels.onNow(programs, 50)?.title)
        assertEquals("B", Channels.onNow(programs, 110)?.title)
        assertNull(Channels.onNow(programs, 300))
    }

    @Test fun automaticChannelsAreNamedByTheAppUntilRenamed() {
        assertEquals("1980s", HouseChannel(name = "x", word = "decade:1980").shownName.english())
        assertEquals("New to You", HouseChannel(name = "x", word = "new").shownName.english())
        assertEquals("From Your Playlists", HouseChannel(name = "x", word = "yours").shownName.english())
        assertEquals("Family", HouseChannel(name = "x", word = "family").shownName.english())
        assertEquals("Science Fiction", HouseChannel(name = "Science Fiction").shownName.english())
    }

    @Test fun lineupsAddOnceAndReorder() {
        val show = MediaItem("s1", "Show", ItemKind.SERIES)
        val movie = MediaItem("m1", "Movie", ItemKind.MOVIE)
        val lineup = Channels.add(Channels.add(Channels.add(emptyList(), show), movie), show)
        assertEquals(listOf(SourceKind.SERIES, SourceKind.ITEM), lineup.map { it.kind })
        assertEquals(listOf("m1", "s1"), Channels.move(lineup, 1, -1).map { it.id })
        assertEquals(listOf("s1", "m1"), Channels.move(lineup, 1, 5).map { it.id })
    }

    @Test fun problemsAreCaughtBeforeSaving() {
        val src = ChannelSource(SourceKind.SERIES, "s", "S")
        assertEquals("Give the channel a name.", Channels.problem(HouseChannel(sources = listOf(src)))?.english())
        assertEquals("Add something for the channel to play.", Channels.problem(HouseChannel(name = "A"))?.english())
        assertEquals("Choose who can watch it, or allow everyone.", Channels.problem(HouseChannel(name = "A", sources = listOf(src), everyone = false))?.english())
        assertNull(Channels.problem(HouseChannel(name = "A", sources = listOf(src))))
        assertEquals(4, Channels.nextNumber(listOf(HouseChannel(number = 3), HouseChannel(number = 1))))
    }
}
