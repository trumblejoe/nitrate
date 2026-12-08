package dev.nitrate.core.nights

import dev.nitrate.core.words.english
import dev.nitrate.core.jellyfin.JellyfinJson
import dev.nitrate.core.jellyfin.NightDto
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.nitrate.core.words.assertEquals
import kotlin.test.assertNull

class ServerNightTest {
    @Test fun nightNewsIsToldApartFromTheOtherKinds() {
        val news = NightNews.decode("""{"Kind":"night","NightId":"0f8fad5bd9cb469fa16570867728950e","Event":"asked"}""")
        assertEquals(NightNews("0f8fad5b-d9cb-469f-a165-70867728950e", NightNews.ASKED), news)
        assertNull(NightNews.decode("""{"Kind":"ask","GroupId":"x","Event":"asked"}"""))
        assertNull(NightNews.decode("not json"))
    }

    @Test fun aNightAsTheCompanionSendsIt() {
        val json = """{"Id":"0f8fad5bd9cb469fa16570867728950e","HostName":"joe","IsHost":true,"Joined":true,
            "Here":[{"Id":"11111111111111111111111111111111","Name":"joe"}],"Guests":[{"Id":"22222222222222222222222222222222","Name":"Priya"}],
            "Picks":[{"ItemId":"33333333333333333333333333333333","Votes":2}],"MyVote":"33333333333333333333333333333333",
            "Queue":[{"ItemId":"44444444444444444444444444444444","Name":"Paddington 2","Kind":"Movie","Year":2017,"RuntimeMs":6180000,"AddedBy":"Priya","Mine":false,"Ups":4,"UpByMe":false}],
            "Code":"abc_DEF-123","Rules":{"LibraryIds":["55555555555555555555555555555555"],"MaxAge":10,"Open":true},"Expires":"2026-12-05T01:00:00+00:00"}"""
        val n = JellyfinJson.decodeFromString(NightDto.serializer(), json).toModel()
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", n.id)
        assertEquals(mapOf("33333333-3333-3333-3333-333333333333" to 2), n.tally)
        assertEquals("Film · 2017 · 1h 43m · added by Priya · 4 votes", n.queue.single().line.english())
        assertEquals(10, n.rules?.maxAge)
        assertEquals(1_796_432_400_000L, n.expiresMs)
        assertEquals("Adding from Movies · 10+ · 1 guest of 12", NightWords.rules(n.rules, mapOf("55555555-5555-5555-5555-555555555555" to "Movies"), n.guests.size).english())
        assertEquals("Guests cannot join right now", NightWords.rules(n.rules!!.copy(open = false), emptyMap(), 0).english())
    }

    @Test fun theQueueTakesItsPlaceInTheDealByUps() {
        val q = listOf(NightQueued("a", "A", "Movie", ups = 1), NightQueued("b", "B", "Movie", ups = 3)).mapIndexed { i, x -> x.asQueued(i) }
        assertEquals(listOf("b", "a"), Queue.ordered(q).map { it.id })
    }
}
