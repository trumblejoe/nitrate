package dev.nitrate.core.channels

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartLock
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.SharedShow
import dev.nitrate.core.partners.TogetherChoice
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.playlists.PlaylistRecord
import dev.nitrate.core.playlists.PlaylistRecords
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.WordsSerializer
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.words.words
import dev.nitrate.core.writing.UserRef
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Channels at broadcast pace: what the page says each day, and groups following one apart from its playlist. */
class BroadcastTest {
    private fun day(date: String) = LocalDate.parse(date).toEpochDay()
    private fun episode(s: Int, n: Int, show: String = "show") = MediaItem("$show-s${s}e$n", "Episode $n", ItemKind.EPISODE, seriesId = show, seriesName = "The Night Reel", seasonNumber = s, indexNumber = n)

    // Mondays in March 2027, then season 2 from September 2028.
    private val titles = (1..3).map { episode(1, it) } + (1..2).map { episode(2, it) }
    private val days = listOf("2027-03-08", "2027-03-15", "2027-03-22", "2028-09-26", "2028-10-03")
    private val channel = BroadcastChannel(
        HouseChannel("c", "The Night Reel, weekly", 4, listOf(ChannelSource(SourceKind.PLAYLIST, "p", "The playlist")), startYear = 2027),
        titles.mapIndexed { i, t -> BroadcastPart(t.id, day(days[i])) },
    )
    private fun pace(date: String, watched: Int = 0) =
        BroadcastPace(channel, PlaylistRecords.apply(titles, PlaylistRecord("c", titles.take(watched).map { it.id }.toSet())), day(date))

    @Test fun thePageSaysWhereYouAre() {
        assertEquals("Premieres Monday 8 March 2027", pace("2027-02-01").line)
        assertEquals("Due tonight", pace("2027-03-08").line)
        assertEquals("1 to catch up on", pace("2027-03-09").line)
        // Nothing is skipped: what was missed waits, with tonight's.
        assertEquals("2 to catch up on", pace("2027-03-15").line)
        assertEquals("Next: Monday 22 March 2027", pace("2027-03-15", watched = 2).line)
        assertEquals("Season 2 premieres Tuesday 26 September 2028", pace("2027-03-22", watched = 3).line)
        assertEquals("You have watched everything on this channel", pace("2027-03-22", watched = 5).line)
        assertNull(pace("2027-03-22", watched = 5).next)
    }

    @Test fun watchingAheadLeavesTheNextDateAsItIs() {
        val ahead = pace("2027-03-08", watched = 2)
        assertFalse(ahead.isDue)
        assertEquals("Next: Monday 22 March 2027", ahead.line)
    }

    @Test fun someoneJoiningLateCanStartFromWhatIsOnNow() {
        assertNull(pace("2027-03-08").joinAfter)
        assertEquals("show-s1e2", pace("2027-03-22").joinAfter?.id)
        assertNull(pace("2027-03-22", watched = 1).joinAfter)
    }

    @Test fun theComingWeeksAreShownAndBetweenSeasonsTheNextOne() {
        assertEquals(listOf(day("2027-03-15"), day("2027-03-22")), pace("2027-03-10").coming.map { it.day })
        assertEquals(listOf(day("2028-09-26")), pace("2027-06-01").coming.map { it.day })
    }

    @Test fun homeShowsItWhileFollowedAndDue() {
        // Just premiered: everyone it's for sees it; a week on, only whoever follows it.
        assertTrue(pace("2027-03-10").onHome(null))
        assertFalse(pace("2027-03-16").onHome(null))
        assertTrue(pace("2027-03-16", watched = 1).onHome(day("2027-03-08")))
        assertFalse(pace("2027-03-16", watched = 2).onHome(day("2027-03-15")))
        // Left alone for two months.
        assertFalse(pace("2027-06-01", watched = 1).onHome(day("2027-03-08")))
        // The first after a long gap comes back by itself.
        assertTrue(pace("2028-09-26", watched = 3).onHome(day("2027-03-22")))
    }

    @Test fun aDateIsKeptInStoredWords() {
        val w = words("broadcast_next", DayDate(20_000))
        assertEquals<Words>(w, WordsSerializer.fromJson(WordsSerializer.toJson(w)))
    }

    private val sam = UserRef("u2", "Sam")
    private fun group(id: String, title: String, schedule: GroupSchedule?, watched: Set<String> = emptySet(), locked: String? = null, opens: Long? = null) =
        WatchGroup(id, title, title, listOf(sam), 0, schedule, ownRecord = watched, titleList = listOf(GroupTitle(title, title, locked, opensOn = opens)))
    private val onChannel = group("g-channel", "c", GroupSchedule(cadence = GroupSchedule.BROADCAST), setOf("show-s1e1"), "show-s1e3", day("2027-03-22"))
    private val onPlaylist = group("g-playlist", "p", GroupSchedule(), setOf("show-s1e1", "show-s1e2"))
    private val groups = listOf(onChannel, onPlaylist)
    private val info = PartnersInfo(groups, emptyList(), emptyList())
    private val standings = listOf("c", "p").associateWith { KeepUp.of(it, titles, emptyList(), groups) }

    @Test fun aGroupOnTheChannelIsApartFromTheSamePeopleOnItsPlaylist() {
        assertEquals("c", TogetherRow.titleOf(titles[1].copy(playlistId = "c"), standings))
        assertEquals("p", TogetherRow.titleOf(titles[1], standings))
        val card = TogetherRow.cardsOf(SharedShow(null, titles, standings.getValue("c"))).single()
        assertEquals("show-s1e2", card.item.id)
        assertEquals("c", card.item.playlistId)
        assertEquals("show-s1e3", TogetherRow.cardsOf(SharedShow(null, titles, standings.getValue("p"))).single().item.id)
    }

    @Test fun itsPartsOpenOnTheirDatesOnTheGroupsCardOnly() {
        val part = titles[2].copy(playlistId = "c")
        assertEquals("Opens Monday 22 March 2027", PartLock.of(part.copy(watchGroupId = "g-channel"), info, standings)?.word)
        // On the user's own, anything can be watched ahead.
        assertNull(PartLock.of(part, info, standings))
        assertEquals("Broadcast pace", onChannel.schedule!!.label)
        val offered = TogetherRow.choices(part.copy(watchGroupId = "g-channel"), info, standings, titles, false, emptySet())
        assertTrue(offered.none { it is TogetherChoice.AddTitle })
    }
}
