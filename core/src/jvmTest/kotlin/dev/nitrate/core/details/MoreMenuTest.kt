package dev.nitrate.core.details

import kotlin.test.Test
import kotlin.test.assertEquals

class MoreMenuTest {
    @Test
    fun choicesFallUnderTheirGroupsInAFixedOrder() {
        val given = listOf(
            "Manage" to MoreEntry.MANAGE,
            "How it plays" to MoreEntry.HOW_IT_PLAYS,
            "Go to show" to MoreEntry.PLACE,
            "Go to season" to MoreEntry.PLACE,
            "More from 2023" to MoreEntry.MORE_FROM_YEAR,
            "More from Lumen" to MoreEntry.MORE_FROM_STUDIO,
            "Add to a list" to MoreEntry.ADD_TO_LIST,
        )
        val grouped = MoreMenu.grouped(given) { it.second }
        assertEquals(listOf(MoreGroup.PLACES, MoreGroup.SAVE_AND_SHARE, MoreGroup.LOOK_AND_SOUND, MoreGroup.FIND_MORE, MoreGroup.ADMIN), grouped.map { it.first })
        // Two places keep the order given; within Find more, the studio before the year.
        assertEquals(listOf("Go to show", "Go to season"), grouped[0].second.map { it.first })
        assertEquals(listOf("More from Lumen", "More from 2023"), grouped[3].second.map { it.first })
    }

    @Test
    fun emptyGroupsAreLeftOut() {
        val grouped = MoreMenu.grouped(listOf(MoreEntry.HOW_IT_PLAYS)) { it }
        assertEquals(listOf(MoreGroup.LOOK_AND_SOUND), grouped.map { it.first })
    }
}
