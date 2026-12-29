package dev.nitrate.core.details

import dev.nitrate.core.details.DetailsTrail.Stop
import dev.nitrate.core.details.DetailsTrail.Step
import kotlin.test.Test
import kotlin.test.assertEquals

class DetailsTrailTest {
    private val home = Stop.Other
    private val show = Stop.Title("show", show = "show")
    private fun season(n: Int) = Stop.Title("show", show = "show", seasonId = "s$n")
    private fun ep(n: Int) = Stop.Title("e$n", show = "show")
    private fun film(id: String) = Stop.Title(id)

    /** The trail after opening [opened] one after another. */
    private fun trail(start: List<Stop>, vararg opened: Stop.Title) = opened.fold(start) { now, to ->
        when (val step = DetailsTrail.step(now, to)) {
            Step.Add -> now + to
            is Step.Return -> now.take(step.index + 1)
            is Step.Replace -> now.take(step.index) + to
        }
    }

    @Test fun nextAndPreviousTakeThePagesPlace() =
        assertEquals(listOf(home, ep(6)), trail(listOf(home), ep(3), ep(4), ep(5), ep(6)))

    @Test fun showThenSeasonThenEpisodesLeavesTheShowBeneath() =
        assertEquals(listOf(home, Stop.List, show, ep(5)), trail(listOf(home, Stop.List), show, season(2), ep(3), ep(4), ep(5)))

    @Test fun anotherSeasonTakesTheSeasonsPlace() =
        assertEquals(listOf(home, show, season(3)), trail(listOf(home), show, season(2), season(3)))

    @Test fun goToShowReturnsToIt() = assertEquals(listOf(home, show), trail(listOf(home), show, season(2), ep(3), show))

    @Test fun goToShowFromAnEpisodeOpenedAloneTakesItsPlace() = assertEquals(listOf(home, show), trail(listOf(home), ep(3), show))

    /** No show's page was opened, so none is made up: the season it was picked from is. */
    @Test fun aSeasonOpenedAloneStaysForItsEpisodes() {
        assertEquals(listOf(home, season(2), ep(4)), trail(listOf(home), season(2), ep(3), ep(4)))
        assertEquals(listOf(home, season(3)), trail(listOf(home), season(2), ep(3), season(3)))
        assertEquals(listOf(home, season(2)), trail(listOf(home), season(2), ep(3), season(2)))
    }

    @Test fun otherTitlesAreSteps() = assertEquals(listOf(home, film("a"), film("b"), film("c")), trail(listOf(home), film("a"), film("b"), film("c")))

    @Test fun aTitlePassedThroughIsReturnedTo() {
        assertEquals(listOf(home, film("a")), trail(listOf(home), film("a"), film("b"), film("c"), film("a")))
        assertEquals(listOf<Stop>(home, film("a")), trail(listOf(home, film("a"), Stop.List), film("a")))
        assertEquals(listOf<Stop>(home, film("a")), trail(listOf(home, film("a")), film("a")))
    }

    @Test fun anotherShowIsAStepAndTheFirstIsKept() {
        val other = Stop.Title("x1", show = "other")
        assertEquals(listOf(home, ep(3), other, ep(4)), trail(listOf(home), ep(3), other, ep(4)))
        assertEquals(listOf(home, show, ep(3)), trail(listOf(home), show, ep(3), other, show, ep(3)))
    }

    /** Nothing beneath a player or a settings page is closed by opening a title over it. */
    @Test fun nothingBeneathAnotherKindOfPageIsClosed() =
        assertEquals(listOf(home, ep(3), Stop.Other, ep(4)), trail(listOf(home, ep(3), Stop.Other), ep(4)))

    /** A watch group's page is never swapped for the user's own, or the other way round. */
    @Test fun aGroupsPageIsAnotherPage() {
        val grouped = show.copy(group = "g")
        assertEquals(listOf(home, show), trail(listOf(home), grouped, show))
        assertEquals(listOf(home, film("a").copy(group = "g"), film("a")), trail(listOf(home), film("a").copy(group = "g"), film("b"), film("a")).filter { it != film("b") })
    }
}
