package dev.nitrate.core.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Saved backups: named "<slot>_<date>", the lowest free of three slots per profile, listed by device. */
class SavedBackupsTest {
    private fun dev(id: String, name: String = id) = DeviceBackup(id, name, "Model", "tv", savedAtMs = 0, settings = DeviceSettings())
    private fun saved(slot: Int, at: Long, device: String, profile: String = "p1") = SavedBackup(slot, profile, "Profile", at, dev(device))

    @Test fun namedByNumberAndDay() {
        assertEquals("1_2026-12-04", saved(1, 1_796_380_800_000L, "tv").name)
        assertEquals("1970-01-01", SavedBackups.day(0))
        assertEquals("2024-02-29", SavedBackups.day(1_709_164_800_000L))
    }

    @Test fun theLowestFreeSlotOfThree() {
        assertEquals(1, SavedBackups.freeSlot(emptyList()))
        assertEquals(2, SavedBackups.freeSlot(listOf(1, 3)))
        assertNull(SavedBackups.freeSlot(listOf(1, 2, 3)))
    }

    @Test fun listedByDeviceNewestFirst() {
        val list = listOf(saved(1, 100, "a"), saved(2, 300, "b"), saved(3, 200, "a"))
        val grouped = SavedBackups.byDevice(list)
        assertEquals(listOf("b", "a"), grouped.map { it.first.deviceId }, "the device saved to most recently first")
        assertEquals(listOf(200L, 100L), grouped[1].second.map { it.savedAtMs }, "newest first within a device")
    }
}
