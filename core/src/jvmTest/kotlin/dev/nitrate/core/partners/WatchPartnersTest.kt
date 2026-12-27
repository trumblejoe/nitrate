package dev.nitrate.core.partners

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.DisplayPrefs
import org.junit.Assert.assertEquals
import dev.nitrate.core.words.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartnersTest {
    private fun ep(n: Int, played: Boolean = false, season: Int = 1) =
        MediaItem("e$season-$n", "Episode $n", ItemKind.EPISODE, seriesId = "bear", seasonNumber = season, indexNumber = n, user = UserState(played = played))

    private val sam = PartnerProgress("g1", "sam", "Sam", setOf("e1-1", "e1-2"), "S1 E2", "e1-3")
    private val kim = PartnerProgress("g2", "kim", "Kim", setOf("e1-1"), "S1 E1", "e1-2")

    /**
     * A show's episodes in another group's playlist: on the show's page (its standings), that group's
     * place is its own record, never the user's own Watched (episodes seen alone aren't the group's).
     */
    @Test fun aGroupHoldingAPlaylistOfTheShowGoesByItsRecordOnTheShow() {
        val playlistGroup = WatchGroup("gp", "marathon", "Marathon", listOf(dev.nitrate.core.writing.UserRef("kim", "Kim")), 0, ownRecord = setOf("e1-1"))
        val showGroup = WatchGroup("gs", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0, ownRecord = emptySet())
        val k = KeepUp.of("bear", listOf(ep(1, played = true), ep(2, played = true), ep(3)), emptyList(), listOf(playlistGroup, showGroup))
        assertEquals(setOf("e1-1", "e1-2"), k.mineIn(null))
        assertEquals(setOf("e1-1"), k.mineIn("gp"))
        assertEquals(emptySet<String>(), k.mineIn("gs"))
        // An episode from the playlist group's card: where the user stands with that group, by its record.
        assertEquals(1, k.nextIndexIn("gp"))
    }

    @Test fun whoIsBehindAndHowTheyAreNamed() {
        assertEquals(listOf("Kim"), WatchPartners.behind(ep(2), listOf(sam, kim)).map { it.userName })
        assertEquals("Sam and Kim", WatchPartners.names(listOf("Sam", "Kim"))?.english())
        assertEquals("A, B and C", WatchPartners.names(listOf("A", "B", "C")))
    }

    @Test fun spoilersGoByWhoeverIsFurthestBehind() {
        val prefs = DisplayPrefs(hideSpoilers = true)
        // I've seen it, Kim hasn't: still hidden.
        assertTrue(WatchPartners.hidesDescription(prefs, ep(2, played = true), listOf(sam, kim)))
        // Everyone's seen it.
        assertFalse(WatchPartners.hidesDescription(prefs, ep(1, played = true), listOf(sam, kim)))
        assertFalse(WatchPartners.hidesDescription(DisplayPrefs(), ep(2), listOf(kim)))
        // The user chose their own progress for this show: Kim being behind no longer hides it.
        assertFalse(WatchPartners.hidesDescription(prefs.copy(ownSpoilerShows = setOf("bear")), ep(2, played = true), listOf(sam, kim)))
        assertTrue(WatchPartners.hidesDescription(prefs.copy(ownSpoilerShows = setOf("bear")), ep(3), listOf(sam, kim)))
    }

    @Test fun upNextTogetherIsTheFirstEpisodeSomeoneHasntSeen() {
        val episodes = listOf(ep(0, season = 0), ep(1, true), ep(2, true), ep(3))
        assertEquals("e1-2", WatchPartners.nextTogether(episodes, listOf(sam, kim))?.id)
        assertEquals("e1-3", WatchPartners.nextTogether(episodes, listOf(sam))?.id)
        assertNull(WatchPartners.nextTogether(listOf(ep(1, true)), listOf(PartnerProgress("g", "x", "X", setOf("e1-1"), null, null))))
    }

    // ---- Where the user stands (cards on Home) ----

    private val eps = (1..4).map { ep(it) }

    @Test fun partnerAheadMeansCatchUp() {
        val k = KeepUp.of("bear", eps.mapIndexed { i, e -> if (i == 0) e.copy(user = UserState(played = true)) else e }, listOf(sam))
        val s = WatchPartners.standing(eps[1], k)!!
        assertEquals("Behind · Sam 1 ahead", s.short?.english())
        assertEquals("Behind", s.word)
        assertFalse(s.bright)
    }

    @Test fun nobodyHasSeenItMeansWatchTogether() {
        val k = KeepUp.of("bear", eps.map { if (it.id in setOf("e1-1", "e1-2")) it.copy(user = UserState(played = true)) else it }, listOf(sam))
        assertEquals("Level · Sam level", WatchPartners.standing(eps[2], k)!!.short?.english())
    }

    @Test fun aheadOfThePartner() {
        val k = KeepUp.of("bear", eps.map { if (it.id != "e1-4") it.copy(user = UserState(played = true)) else it }, listOf(kim))
        val s = WatchPartners.standing(eps[0].copy(kind = ItemKind.SERIES, id = "bear"), k)!!
        assertEquals("Ahead · Kim 2 behind", s.short?.english())
        assertEquals("Kim is on S1 E1, 2 episodes behind you", s.long)
    }

    @Test fun inStep() {
        val k = KeepUp.of("bear", eps.map { if (it.id in setOf("e1-1", "e1-2")) it.copy(user = UserState(played = true)) else it }, listOf(sam))
        assertEquals("Level · Sam level", WatchPartners.standing(eps[0].copy(kind = ItemKind.SERIES, id = "bear"), k)!!.short?.english())
    }

    // ---- Home's "Watching together" row ----

    private fun keep(mine: Set<String>, vararg partners: PartnerProgress) =
        KeepUp.of("bear", eps.map { if (it.id in mine) it.copy(user = UserState(played = true)) else it }, partners.toList())

    @Test fun whoseTurnItIs() {
        assertEquals(Turn.CATCH_UP, TogetherRow.turn(keep(setOf("e1-1"), sam)))
        assertEquals(Turn.WAITING, TogetherRow.turn(keep(setOf("e1-1", "e1-2"), kim)))
        assertEquals(Turn.YOURS, TogetherRow.turn(keep(setOf("e1-1", "e1-2"), sam)))
    }

    private fun show(id: String, mine: Set<String>, vararg partners: PartnerProgress): SharedShow {
        val episodes = eps.map { e -> e.copy(id = e.id.replace("e", id), seriesId = id, user = UserState(played = e.id in mine)) }
        val p = partners.map { pp -> pp.copy(watched = pp.watched.map { it.replace("e", id) }.toSet()) }
        return SharedShow(MediaItem(id, id, ItemKind.SERIES), episodes, KeepUp.of(id, episodes, p))
    }

    @Test fun invitesThenYourTurnThenCatchingUpThenWaitingThenStart() {
        val invite = MediaItem("dune", "Dune", ItemKind.SERIES)
        val waiting = show("w", setOf("e1-1", "e1-2"), kim)
        val catchUp = show("c", setOf("e1-1"), sam)
        val yours = show("y", setOf("e1-1", "e1-2"), sam)
        val done = show("d", eps.map { it.id }.toSet(), PartnerProgress("g", "x", "X", eps.map { it.id }.toSet(), null, null))
        val items = TogetherRow.items(listOf(invite), listOf(waiting, catchUp, yours, done))
        // Each show's card is the user's next episode; the finished show has none.
        assertEquals(listOf("dune", "y1-3", "c1-2", "w1-3", TogetherRow.START_ID), items.map { it.id })
        // Nothing shared and nothing asked: the row stays (on by default), with only the start card.
        assertEquals(listOf(TogetherRow.START_ID), TogetherRow.items(emptyList(), listOf(done)).map { it.id })
        // Without the Companion's watch groups: no row.
        assertTrue(TogetherCards(available = false).items.isEmpty())
    }

    @Test fun partWayWithAGroupComesFirstAndWaitingLast() {
        fun card(id: String, turn: Turn, at: Long = 0, percent: Double? = null) =
            TogetherCard(MediaItem(id, id, ItemKind.EPISODE, watchGroupId = "g", user = UserState(positionMs = at, playedPercentage = percent)), "g", "t", turn)
        val cards = TogetherCards(cards = listOf(card("yours", Turn.YOURS, percent = 40.0), card("begun", Turn.CATCH_UP, at = 5_000), card("waiting", Turn.WAITING, at = 5_000)))
        // By the group's resume point: how far the user got on their own doesn't count.
        assertEquals(listOf("begun", "yours", "waiting"), TogetherRow.begunFirst(cards).cards.map { it.item.id })
    }

    @Test fun aPlaylistsCardSaysWhichPlaylistAndWhatIsDue() {
        val card = MediaItem("e", "E", ItemKind.EPISODE, playlistId = "p", playlistCard = true, playlistName = "Marvel")
        assertEquals("Marvel", TogetherRow.cardLine(card, null, emptyMap(), inTogetherRow = false)?.short?.english())
        val due = card.copy(onSchedule = dev.nitrate.core.model.ScheduleNote(dev.nitrate.core.words.words("broadcast_due_tonight")))
        assertEquals("Marvel · Due tonight", TogetherRow.cardLine(due, null, emptyMap(), inTogetherRow = false)?.short?.english())
    }

    @Test fun onlySharedCardsAnswerForWatchingTogether() {
        val info = PartnersInfo(listOf(WatchGroup("g1", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0L)), emptyList(), emptyList())
        val standings = mapOf("bear" to keep(setOf("e1-1"), sam))
        assertTrue(TogetherRow.isShared(eps[1], info, standings))
        assertFalse(TogetherRow.isShared(MediaItem("x", "Other", ItemKind.EPISODE, seriesId = "other"), info, standings))
    }

    @Test fun waitingWithNothingLeftShowsTheShow() {
        val all = eps.map { it.id }.toSet()
        val s = show("w", all, kim)
        assertEquals("w", TogetherRow.card(s)?.id)
        assertEquals(ItemKind.SERIES, TogetherRow.card(s)?.kind)
    }

    @Test fun cardChoices() {
        val group = WatchGroup("g2", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("kim", "Kim")), 0)
        val info = PartnersInfo(listOf(group), emptyList(), emptyList())
        // The user has seen 1 and 2, Kim only 1: count episode 2 for Kim, or watch the next one now.
        val k = keep(setOf("e1-1", "e1-2"), kim)
        val episodes = eps.map { if (it.id in setOf("e1-1", "e1-2")) it.copy(user = UserState(played = true)) else it }
        val labels = TogetherRow.choices(eps[2], info, mapOf("bear" to k), episodes, canWatchNow = true, ownSpoilers = emptySet()).map { it.label }
        assertEquals(
            listOf(
                "Start a Live Group Session with Kim", "Watching in the same room", "Mark watched for the group", "Open the show",
            ),
            labels?.english(),
        )
        // The server takes asks: starting and asking are one choice, in a panel under its headings; the whole group's choices are its page's.
        val named = PartnersInfo(listOf(group.copy(name = "Bows & Blasters", schedule = GroupSchedule(together = true))), emptyList(), emptyList())
        val all = TogetherRow.choices(eps[2].copy(watchGroupId = "g2"), named, mapOf("bear" to k), episodes, canWatchNow = true, ownSpoilers = emptySet(), canAsk = true, groupPages = true)
        assertEquals(
            listOf(
                "Watch S1:E3" to listOf("Watch live together…", "Watching in the same room"),
                "This episode" to listOf("Mark watched for the group"),
                "More" to listOf("Open the group page", "Open the show", "Spoilers: Group's progress"),
            ),
            TogetherRow.sections(all).map { s -> s.heading?.english() to s.choices.map { it.label.english() } },
        )
        val live = all.filterIsInstance<TogetherChoice.WatchLive>().single()
        assertEquals(listOf("Asks Kim to join you.", "Ask Kim to start it"), listOf(live.startAbout.english(), live.askLabel.english()))
        val by = all.filterIsInstance<TogetherChoice.SpoilersBy>().single()
        assertEquals(listOf(false, true), by.options.map { it.on })
        assertFalse(by.own)
        assertEquals("Bows & Blasters", TogetherRow.panelLines(eps[2].copy(watchGroupId = "g2"), named, mapOf("bear" to k)).first().english().substringBefore(" · "))
        // A group's name held: the whole group's own; Easy mode changes neither its titles nor who is in it.
        assertEquals(
            listOf("Open the group page", "Schedule", "Add a title to the group", "Invite someone to watch with Kim", "Leave the group with Kim"),
            TogetherRow.groupChoices(named.groups[0], 0).map { it.label.english() },
        )
        assertEquals(listOf("Open the group page", "Schedule", "Invite someone to watch with Kim"), TogetherRow.groupChoices(named.groups[0], 0, easy = true).map { it.label.english() })
        assertEquals(1, TogetherRow.sections(TogetherRow.groupChoices(named.groups[0], 0)).size)
        // Sam ahead by one: catch up first; without invites on the server, no "now".
        val samGroup = group.copy(id = "g1", others = listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), schedule = GroupSchedule(together = true))
        val c = TogetherRow.choices(eps[1], PartnersInfo(listOf(samGroup), emptyList(), emptyList()), mapOf("bear" to keep(setOf("e1-1"), sam)), eps, canWatchNow = false, ownSpoilers = setOf("bear"))
        assertEquals("Mark watched for the group", c.filterIsInstance<TogetherChoice.Mark>().first().label.english())
        assertTrue(c.first() is TogetherChoice.CatchUp)
        assertEquals(TogetherChoice.CatchUp("Sam", listOf("e1-2")), c.filterIsInstance<TogetherChoice.CatchUp>().first())
        assertEquals("Catch up to Sam (1 episode)", c.filterIsInstance<TogetherChoice.CatchUp>().first().label)
        // Further on (the details page's "Watch group…"): everything up to there, for catching up; a watched one can be unmarked.
        val ahead = TogetherRow.choices(eps[3], PartnersInfo(listOf(samGroup), emptyList(), emptyList()), mapOf("bear" to keep(setOf("e1-1"), sam)), eps, canWatchNow = false, ownSpoilers = emptySet())
        val upTo = ahead.filterIsInstance<TogetherChoice.Mark>().first { it.itemIds.size > 1 }
        assertEquals("Mark everything up to here watched (3 episodes)", upTo.label)
        val back = TogetherRow.choices(eps[0], PartnersInfo(listOf(samGroup), emptyList(), emptyList()), mapOf("bear" to keep(setOf("e1-1"), sam)), eps, canWatchNow = false, ownSpoilers = emptySet())
        val unmark = back.filterIsInstance<TogetherChoice.Mark>().single()
        assertEquals("Mark unwatched for the group", unmark.label.english())
        assertEquals(TogetherChoice.Mark("g1", listOf("e1-1"), watched = false, unmark.label), unmark)
        assertTrue(c.none { it is TogetherChoice.WatchNow })
        assertTrue(c.any { it is TogetherChoice.SpoilersBy && it.own })
    }

    @Test fun inviteCardsAnswerAndSayWhoAsked() {
        val r = IncomingRequest("rq", "jess", "Jessica", "dune", "Dune", null, listOf("Jessica"), 0)
        val info = PartnersInfo(emptyList(), listOf(r), emptyList())
        val card = MediaItem("dune", "Dune", ItemKind.SERIES)
        assertEquals(r, TogetherRow.inviteFor(card, info))
        assertEquals("Invited · by Jessica", TogetherRow.line(card, info, emptyMap())?.short?.english())
        assertEquals(listOf("Accept", "Decline", "Open it"), TogetherRow.choices(card, info, emptyMap(), emptyList(), true, emptySet()).map { it.label })
        assertEquals(listOf(TogetherChoice.Start), TogetherRow.choices(TogetherRow.start, info, emptyMap(), emptyList(), true, emptySet()))
        assertNull(TogetherRow.inviteFor(MediaItem("e", "E", ItemKind.EPISODE, seriesId = "dune"), info))
        // Several titles are one invite, so one card: it says how many there are, and which.
        val several = info.copy(incoming = listOf(r.copy(titles = listOf(GroupTitle(card.id, "Dune"), GroupTitle("heat", "Heat")), schedule = null)))
        val line = TogetherRow.line(card, several, emptyMap())!!
        assertEquals("Invited · by Jessica · 2 titles", line.short.english())
        assertEquals("Jessica asked you to watch these with them: Dune and Heat.", line.long.english())
    }

    /** A group has one session for all its titles: the page of a title it doesn't play says which it's from. */
    @Test fun aSessionOnAnotherTitlesPageSaysWhichTitleItPlays() {
        val matrix = WatchGroup("g~matrix", "matrix", "The Matrix Release", listOf(dev.nitrate.core.writing.UserRef("j", "Joey")), 0, titleList = listOf(GroupTitle("matrix", "The Matrix Release")))
        val saga = WatchGroup("g~saga", "saga", "Star Wars Release", listOf(dev.nitrate.core.writing.UserRef("j", "Joey")), 0, titleList = listOf(GroupTitle("saga", "Star Wars Release")))
        val party = WatchParty("g", 10_000_000, 10_000_000, partId = "m1", partLabel = "The Matrix", runId = "g~matrix")
        val both = PartnersInfo(listOf(matrix.copy(party = party), saga.copy(party = party)), emptyList(), emptyList())
        val own = TogetherRow.sessionLine(both.groups[0], both, 0)!!.english()
        assertTrue(own, own.endsWith("· The Matrix"))
        assertEquals("$own · from The Matrix Release", TogetherRow.sessionLine(both.groups[1], both, 0)!!.english())
    }

    // ---- Films, playlists and collections ----

    private val film = MediaItem("dune", "Dune", ItemKind.MOVIE)

    @Test fun aFilmIsOneThingToHaveSeen() {
        val samSaw = PartnerProgress("g", "sam", "Sam", setOf("dune"), "Dune", null)
        val k = KeepUp.of("dune", listOf(film), listOf(samSaw))
        assertEquals("title", k.noun)
        assertEquals("Unwatched · Sam watched", WatchPartners.standing(film, k)!!.short?.english())
        assertEquals(Turn.CATCH_UP, TogetherRow.turn(k))
        val notYet = PartnerProgress("g", "sam", "Sam", emptySet(), null, null)
        assertEquals("Not yet · Sam not yet", WatchPartners.standing(film, KeepUp.of("dune", listOf(film), listOf(notYet)))!!.short)
        val seen = film.copy(user = UserState(played = true))
        assertEquals("Watched · Sam not yet", WatchPartners.standing(seen, KeepUp.of("dune", listOf(seen), listOf(notYet)))!!.short)
        // Everyone's seen it: no card, the group's done.
        val both = PartnerProgress("g", "sam", "Sam", setOf("dune"), "Dune", null)
        assertEquals(listOf(TogetherRow.START_ID), TogetherRow.items(emptyList(), listOf(SharedShow(seen, listOf(seen), KeepUp.of("dune", listOf(seen), listOf(both))))).map { it.id })
    }

    @Test fun aPlaylistKeepsPaceInItsOrder() {
        val items = listOf(
            MediaItem("m1", "First", ItemKind.MOVIE, user = UserState(played = true)),
            MediaItem("m2", "Second", ItemKind.MOVIE),
            MediaItem("m3", "Third", ItemKind.MOVIE),
        )
        val kim = PartnerProgress("g", "kim", "Kim", setOf("m1", "m2", "m3"), "Third", null)
        val k = KeepUp.of("list", items, listOf(kim))
        val standings = mapOf("list" to k)
        // The card is the user's next film; it belongs to the playlist's group.
        val card = TogetherRow.card(SharedShow(MediaItem("list", "Marathon", ItemKind.PLAYLIST), items, k))
        assertEquals("m2", card?.id)
        assertEquals("list", TogetherRow.titleOf(card!!, standings))
        assertEquals("Behind · Kim 2 ahead", TogetherRow.line(card, null, standings)?.short?.english())
        // Only the part that's next carries the title's standing: the others in a list (a details page's) say nothing.
        assertNull(TogetherRow.line(items[2], null, standings))
        assertNull(TogetherRow.line(items[0], null, standings))
        val group = WatchGroup("g", "list", "Marathon", listOf(dev.nitrate.core.writing.UserRef("kim", "Kim")), 0)
        val c = TogetherRow.choices(card, PartnersInfo(listOf(group), emptyList(), emptyList()), standings, items, canWatchNow = false, ownSpoilers = emptySet())
        assertEquals("Catch up to Kim (2 titles)", c.filterIsInstance<TogetherChoice.CatchUp>().first().label)
        assertTrue(c.none { it is TogetherChoice.SpoilersBy })
        assertTrue(c.any { it.label.english() == "Open it" })
    }

    @Test fun findingWhatToWatchWith() {
        assertEquals(listOf("Show", "Film", "Playlist", "Collection"), TogetherRow.KINDS.map { TogetherRow.kindLabel(MediaItem("x", "x", it))?.english() })
    }

    @Test fun betweenAndManyPartners() {
        fun p(name: String, upTo: Int) = PartnerProgress("g", name, name, (1..upTo).map { "e1-$it" }.toSet(), if (upTo > 0) "S1 E$upTo" else null, null)
        val k = KeepUp.of("bear", eps.map { if (it.id in setOf("e1-1", "e1-2")) it.copy(user = UserState(played = true)) else it },
            listOf(p("Kim", 0), p("Kevin", 4), p("Jane", 2), p("Lee", 1)))
        val s = WatchPartners.standing(eps[2], k)!!
        assertEquals("Between", s.word?.english())
        // Furthest ahead first, three shown, the rest counted.
        assertEquals("Kevin 2 ahead · Jane level · Lee 1 behind · and 1 more", s.partners)
        assertFalse(s.bright)
    }

    // ---- Schedules ----

    @Test fun scheduleLabels() {
        assertEquals("Binge", GroupSchedule().label?.english())
        assertEquals("Every Thursday, 7:00 PM", GroupSchedule(GroupSchedule.WEEKLY, day = 4, hour = 19).label)
        assertEquals("Every 2 days, 8:00 PM", GroupSchedule(GroupSchedule.DAYS2, hour = 20, softLock = true).label)
        assertEquals("12:00 PM", GroupSchedule.clockOf(12, 0))
        assertEquals("7:30 PM", GroupSchedule.clockOf(19, 30))
    }

    private val weekly = GroupSchedule(GroupSchedule.WEEKLY, day = 4, hour = 19)

    /** A live session planned is the bright label, a release alone the plain one; both: be there, with the release under it. */
    @Test fun theLabelSaysWhetherToBeThere() {
        val now = 1_800_000_000_000L // Friday 15 January 2027, 08:00 UTC.
        val opens = WatchGroup("g1", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0, weekly, lockedFromId = "e1-3", opensAtMs = 1, opensDay = 4)
        fun line(g: WatchGroup, mine: Set<String>, next: Int, sam: PartnerProgress = this.sam) =
            TogetherRow.line(eps[next].copy(watchGroupId = "g1"), PartnersInfo(listOf(g), emptyList(), emptyList()), mapOf("bear" to keep(mine, sam)), now)!!
        // Out: the newest part, to watch when you like. Further back it's catching up, and with nothing scheduled as ever.
        val out = line(opens, setOf("e1-1"), 1)
        assertEquals("New episode · Watch any time", out.word.english())
        assertEquals("Watch any time · Sam 1 ahead", out.short.english())
        assertEquals("Behind", line(opens, emptySet(), 0).word.english())
        assertEquals("Behind", line(opens.copy(schedule = null, titleList = emptyList()), setOf("e1-1"), 1).word.english())
        assertEquals("New episode · Watch together", line(opens.copy(schedule = weekly.copy(locked = true, together = true), titleList = opens.titles.map { it.copy(togetherFromId = "e1-2") }), setOf("e1-1"), 1).word.english())
        // Live: when to be there, and the part coming out before it.
        val party = WatchParty("g1", now + 12 * 3_600_000L, now + 12 * 3_600_000L)
        val both = line(opens.copy(party = party), setOf("e1-1", "e1-2"), 2)
        assertTrue(both.bright)
        assertEquals("Watch live · Tonight 8:00 PM", both.word.english())
        assertEquals("Episode out Thursday 7:00 PM · Sam level", both.partners.english())
        assertEquals("Watch live", both.tag?.english())
        assertEquals("Tonight 8:00 PM · Episode out Thursday 7:00 PM · Sam level", both.short.english())
        // Its time gone by and nobody started it: the release again, saying so.
        val missed = line(opens.copy(party = party.copy(startsAtMs = now - 60_000)), setOf("e1-1"), 1)
        assertFalse(missed.bright)
        assertTrue(missed.partners.english().startsWith("Live session was set for"))
    }

    @Test fun aLockedNextEpisodeSaysWhenItOpens() {
        // The user's seen 1 and 2 like Sam; 3 is locked until Thursday 7pm.
        val k = keep(setOf("e1-1", "e1-2"), sam)
        val group = WatchGroup("g1", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0, weekly, lockedFromId = "e1-3", opensAtMs = 1, opensDay = 4)
        val info = PartnersInfo(listOf(group), emptyList(), emptyList())
        val standings = mapOf("bear" to k)
        assertTrue(group.locks("e1-3", k.order))
        assertTrue(group.locks("e1-4", k.order))
        assertFalse(group.locks("e1-2", k.order))
        // On the group's card it says when it opens; elsewhere too (in every group, Together on or off).
        val line = TogetherRow.line(eps[2].copy(watchGroupId = "g1"), info, standings)!!
        assertEquals("New episode · Thursday 7:00 PM", line.word?.english())
        assertEquals("New episode", line.tag?.english())
        assertFalse(line.bright)
        assertEquals("Sam level", line.partners)
        assertEquals("New episode · Thursday 7:00 PM", TogetherRow.line(eps[2], info, standings)!!.word)
        assertEquals("Opens Thursday 7:00 PM", PartLock.of(eps[2], info, standings)!!.word)
        // The panel: who is where, then when it opens; the schedule itself is on the group's page.
        assertEquals(listOf("Sam is level with you", "S1:E3 opens Thursday 7:00 PM"), TogetherRow.panelLines(eps[2].copy(watchGroupId = "g1"), info, standings).map { it.english() })
        // Nothing is locked: watching it together now is offered; the schedule can be changed.
        val c = TogetherRow.choices(eps[2], info, standings, eps, canWatchNow = true, ownSpoilers = emptySet())
        assertTrue(c.any { it is TogetherChoice.WatchNow })
        // Without Live Group Sessions on the server, no Start a Live Group Session.
        assertFalse(TogetherRow.choices(eps[2], info, standings, eps, canWatchNow = false, ownSpoilers = emptySet()).any { it is TogetherChoice.WatchNow })
        // "Open the show" from a group's card carries the group into its details page.
        assertEquals("g1", TogetherRow.choices(eps[2].copy(watchGroupId = "g1"), info, standings, eps, true, emptySet()).filterIsInstance<TogetherChoice.OpenShow>().single().groupId)
        assertNull(c.filterIsInstance<TogetherChoice.OpenShow>().single().groupId)
        // The schedule is changed on the group's own page only.
        assertTrue(c.none { "schedule" in it.label.english().lowercase() })
    }

    @Test fun aChangeWaitingForYourVoteComesFirst() {
        val change = ScheduleChange("c1", "Sam", GroupSchedule(), listOf("Sam"), emptyList(), voted = false, atMs = 0)
        val group = WatchGroup("g1", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0, weekly, pending = change)
        val info = PartnersInfo(listOf(group), emptyList(), emptyList())
        val c = TogetherRow.choices(eps[2], info, mapOf("bear" to keep(setOf("e1-1", "e1-2"), sam)), eps, canWatchNow = true, ownSpoilers = emptySet())
        assertEquals(listOf("Agree to Sam's change: Binge", "Keep the schedule as it is"), c.take(2).map { it.label }?.english())
    }

    @Test fun playingSomethingLockedIsStoppedOrAsked() = kotlinx.coroutines.runBlocking {
        fun server(soft: Boolean): dev.nitrate.core.MediaServer =
            java.lang.reflect.Proxy.newProxyInstance(dev.nitrate.core.MediaServer::class.java.classLoader, arrayOf(dev.nitrate.core.MediaServer::class.java)) { _, m, _ ->
                when (m.name) {
                    "companion" -> dev.nitrate.core.companion.CompanionInfo("1", setOf("partners"))
                    "partners" -> PartnersInfo(listOf(WatchGroup("g1", "bear", "Bear", listOf(dev.nitrate.core.writing.UserRef("sam", "Sam")), 0, weekly.copy(softLock = soft), lockedFromId = "e1-3", opensDay = 4)), emptyList(), emptyList())
                    "titleItems" -> eps
                    else -> throw UnsupportedOperationException(m.name)
                }
            } as dev.nitrate.core.MediaServer
        val store = object : dev.nitrate.core.plugins.PluginStorage {
            override val enabledOverrides = kotlinx.coroutines.flow.flowOf(emptyMap<String, Boolean>())
            override suspend fun setEnabled(pluginId: String, enabled: Boolean) {}
            override fun raw(pluginId: String) = kotlinx.coroutines.flow.flowOf<String?>(null)
            override suspend fun saveRaw(pluginId: String, value: String) {}
        }
        val plugin = WatchPartnersPlugin()
        val card = dev.nitrate.core.partners.PlayOrigin.GroupCard("g1")
        // From the group's card: when it opens, never refused (the old Locked/Ask first makes no difference).
        for (soft in listOf(false, true)) {
            val ask = plugin.beforePlay(eps[2], dev.nitrate.core.plugins.PluginHost(server(soft), store), card) as dev.nitrate.core.plugins.GuardDecision.Ask
            assertEquals("Opens Thursday 7:00 PM", ask.title.english())
            assertEquals(listOf("Watch as Individual", "Not now"), ask.choices.map { it.label })
        }
        // What's out plays; from anywhere else, not out yet asks too, even with Together off.
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[1], dev.nitrate.core.plugins.PluginHost(server(false), store), card))
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[1], dev.nitrate.core.plugins.PluginHost(server(false), store)))
        val elsewhere = plugin.beforePlay(eps[2], dev.nitrate.core.plugins.PluginHost(server(false), store)) as dev.nitrate.core.plugins.GuardDecision.Ask
        assertEquals("Opens Thursday 7:00 PM", elsewhere.title.english())
        assertEquals(listOf("Watch as Individual", "Not now"), elsewhere.choices.map { it.label })
    }

    // ---- Together ----

    @Test fun togetherIsPartOfTheLabel() {
        assertEquals("Binge, keep pace", GroupSchedule(together = true).label?.english())
        assertEquals("Every Thursday, 7:00 PM, keep pace", weekly.copy(together = true, softLock = true).label)
        assertTrue(GroupSchedule(together = true).active)
        assertFalse(GroupSchedule().active)
        assertEquals("Keep pace", GroupSchedule(together = true).how)
        assertEquals("Keep pace off", GroupSchedule().how)
    }

    private val samRef = dev.nitrate.core.writing.UserRef("sam", "Sam")

    /** Sam and the user have both seen 1 and 2; nobody's seen 3 (together only from there). */
    private fun togetherGroup(soft: Boolean = false, schedule: GroupSchedule = GroupSchedule(together = true, softLock = soft)) =
        WatchGroup("g1", "bear", "Bear", listOf(samRef), 0, schedule, togetherFromId = "e1-3")

    @Test fun whatNobodyHasSeenIsForWatchingTogether() {
        val k = keep(setOf("e1-1", "e1-2"), sam)
        val g = togetherGroup()
        assertFalse(g.needsTogether("e1-2", k.order))
        assertTrue(g.needsTogether("e1-3", k.order))
        assertTrue(g.needsTogether("e1-4", k.order))
        // Separately: nothing needs anyone.
        assertFalse(g.copy(schedule = GroupSchedule(GroupSchedule.WEEKLY)).needsTogether("e1-3", k.order))
        val info = PartnersInfo(listOf(g), emptyList(), emptyList())
        val standings = mapOf("bear" to k)
        val lock = PartLock.of(eps[2], info, standings)!!
        assertTrue(lock.together)
        assertEquals("Watch together", lock.word?.english())
        assertNull(PartLock.of(eps[1], info, standings))
        val line = TogetherRow.line(eps[2], info, standings)!!
        assertEquals("Watch together", line.word)
        assertEquals("Watch together · Sam level", line.short)
        // On the group's own card it's simply the next part.
        assertNull(PartLock.of(eps[2].copy(watchGroupId = "g1"), info, standings))
        // Watching it together now is the way in, so it's offered.
        assertTrue(TogetherRow.choices(eps[2], info, standings, eps, canWatchNow = true, ownSpoilers = emptySet()).any { it is TogetherChoice.WatchNow })
        // Not out yet wins over together only.
        val both = g.copy(schedule = weekly.copy(together = true), lockedFromId = "e1-3", opensDay = 4)
        assertEquals("Opens Thursday 7:00 PM", PartLock.of(eps[2], PartnersInfo(listOf(both), emptyList(), emptyList()), standings)!!.word)
    }

    private val noStore = object : dev.nitrate.core.plugins.PluginStorage {
        override val enabledOverrides = kotlinx.coroutines.flow.flowOf(emptyMap<String, Boolean>())
        override suspend fun setEnabled(pluginId: String, enabled: Boolean) {}
        override fun raw(pluginId: String) = kotlinx.coroutines.flow.flowOf<String?>(null)
        override suspend fun saveRaw(pluginId: String, value: String) {}
    }

    private fun serverWith(group: WatchGroup): dev.nitrate.core.MediaServer =
        java.lang.reflect.Proxy.newProxyInstance(dev.nitrate.core.MediaServer::class.java.classLoader, arrayOf(dev.nitrate.core.MediaServer::class.java)) { _, m, _ ->
            when (m.name) {
                "companion" -> dev.nitrate.core.companion.CompanionInfo("1", setOf("partners"))
                "partners" -> PartnersInfo(listOf(group), emptyList(), emptyList())
                "titleItems" -> eps
                else -> throw UnsupportedOperationException(m.name)
            }
        } as dev.nitrate.core.MediaServer

    private class Session(var names: List<String>) : dev.nitrate.core.plugins.TogetherSession {
        val started = mutableListOf<String>()
        override fun participants() = names
        override suspend fun start(item: MediaItem, groupId: String, userIds: List<String>, names: Words) { started += "${item.id} $groupId $userIds ${names.english()}" }
    }

    @Test fun togetherAsksBeforePlayingWhatTheGroupHasntWatched() = kotlinx.coroutines.runBlocking {
        val plugin = WatchPartnersPlugin()
        val session = Session(emptyList())
        fun host(g: WatchGroup) = dev.nitrate.core.plugins.PluginHost(serverWith(g), noStore, session)
        // From the library, alone: asked first, never refused.
        val ask = plugin.beforePlay(eps[2], host(togetherGroup())) as dev.nitrate.core.plugins.GuardDecision.Ask
        assertEquals("Sam has not watched this yet", ask.title.english())
        assertEquals(listOf("Start a Live Group Session", "Watching in the same room", "Watch as Individual", "Not now"), ask.choices.map { it.label }?.english())
        assertTrue(ask.message.english(), ask.message.english().contains("Sam"))
        // Watching now together starts the session with the group's members invited, then plays.
        (ask.choices.first().action as dev.nitrate.core.plugins.GuardAction.RunThenPlay).run()
        assertEquals(listOf("e1-3 g1 [sam] Sam"), session.started)
        // The old "Ask first" changes nothing.
        assertEquals(ask.choices.map { it.label }, (plugin.beforePlay(eps[2], host(togetherGroup(soft = true))) as dev.nitrate.core.plugins.GuardDecision.Ask).choices.map { it.label })
        // Catching up to the furthest member, and rewatching, are free; so is the group's own card.
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[1], host(togetherGroup())))
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[2], host(togetherGroup()), PlayOrigin.GroupCard("g1")))
        // In a live session with someone else: still asked; with Sam in it: plays.
        session.names = listOf("me", "Kim")
        assertTrue(plugin.beforePlay(eps[2], host(togetherGroup())) is dev.nitrate.core.plugins.GuardDecision.Ask)
        session.names = listOf("me", "sam")
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[2], host(togetherGroup())))
        // Not out yet is said first, even together.
        session.names = emptyList()
        val notYet = togetherGroup(schedule = weekly.copy(together = true)).copy(lockedFromId = "e1-3", opensDay = 4)
        assertEquals("Opens Thursday 7:00 PM", (plugin.beforePlay(eps[2], host(notYet)) as dev.nitrate.core.plugins.GuardDecision.Ask).title.english())
        // In the same room with Sam (the player's chip): it plays, now and for the next part.
        val bareHost = dev.nitrate.core.plugins.PluginHost(serverWith(togetherGroup()), noStore)
        plugin.setRoom(bareHost, "bear", SameRoom("g1", listOf("sam")))
        assertEquals(WatchingWith.Group("g1"), plugin.chosenOn(bareHost, "bear"))
        assertEquals(dev.nitrate.core.plugins.GuardDecision.Allow, plugin.beforePlay(eps[2], bareHost))
        // Nobody in the room after all: asked again.
        plugin.setRoom(bareHost, "bear", null)
        assertTrue(plugin.beforePlay(eps[2], bareHost) is dev.nitrate.core.plugins.GuardDecision.Ask)
    }

    /**
     * What's half-watched with a group has one home: its group's card (the group's own resume
     * point) while Watching together shows; a later solo play makes it the user's own again; with
     * the row hidden it stays in Continue Watching as the group's card.
     */
    @Test fun halfWatchedWithAGroupResumesOnlyFromTheGroup() {
        val g = WatchGroup("g", "show", "Show", listOf(dev.nitrate.core.writing.UserRef("t", "Tommy")), 0, resume = mapOf("e4" to GroupResume(1_200_000, 10_000_000)))
        fun ep(id: String, lastPlayed: Long?, at: Long = 1_800_000) = MediaItem(id, id, ItemKind.EPISODE, user = UserState(positionMs = at, lastPlayedMs = lastPlayed))
        val withGroup = ep("e4", lastPlayed = 10_000_000)
        val solo = ep("e7", lastPlayed = 9_000_000)
        assertEquals(listOf("e7"), WatchPartners.continueWatching(listOf(withGroup, solo), listOf(g), togetherShown = true).map { it.id })
        // Played on their own since (a minute's slack aside): their own again, in Continue Watching.
        val laterAlone = ep("e4", lastPlayed = 10_000_000 + 5 * 60_000)
        assertEquals(listOf("e4"), WatchPartners.continueWatching(listOf(laterAlone), listOf(g), togetherShown = true).map { it.id })
        // Watching together hidden: kept here as the group's card, resuming where the group left it.
        val kept = WatchPartners.continueWatching(listOf(withGroup), listOf(g), togetherShown = false).single()
        assertEquals("g", kept.watchGroupId)
        assertEquals(1_200_000, kept.user.positionMs)
        // A group's card resumes at the group's point, or from the start: never the solo one.
        assertEquals(1_200_000, WatchPartners.withGroupResume(withGroup.copy(watchGroupId = "g"), g).user.positionMs)
        assertEquals(0, WatchPartners.withGroupResume(solo.copy(watchGroupId = "g"), g).user.positionMs)
    }
}
