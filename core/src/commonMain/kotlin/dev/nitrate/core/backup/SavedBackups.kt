package dev.nitrate.core.backup

import kotlinx.serialization.Serializable

/**
 * A backup saved by hand (Settings → Device backup → Save a backup), kept apart from each device's
 * automatic one: up to [SavedBackups.MAX] per display profile, each locked from the moment it's saved
 * (nothing replaces or deletes it until it's unlocked on purpose). It holds the display profile's own
 * settings ([display], the profile's entries without their profile prefix) and the saving device's own
 * settings ([device]).
 */
@Serializable
data class SavedBackup(
    /** 1 to [SavedBackups.MAX], within its profile. */
    val slot: Int,
    val profileId: String,
    val profileName: String,
    val savedAtMs: Long,
    /** The device that saved it (its settings, and who it was). */
    val device: DeviceBackup,
    /** The profile's display settings, name to JSON, as stored under the profile. */
    val display: Map<String, String> = emptyMap(),
    /** Always saved locked: deleting needs it unlocked first (in the app, for as long as its page is open). */
    val locked: Boolean = true,
) {
    /** "1_2026-12-04": its number and the day it was saved. */
    val name: String get() = "${slot}_${SavedBackups.day(savedAtMs)}"
}

object SavedBackups {
    /** Saved backups each display profile can keep. */
    const val MAX = 3

    /** Display-preferences id holding one profile's saved backups (by slot). */
    fun prefsId(profileId: String) = "nitrate-saved-$profileId"

    /** The lowest free slot among [taken], or null when all [MAX] are used. */
    fun freeSlot(taken: Collection<Int>): Int? = (1..MAX).firstOrNull { it !in taken }

    /**
     * The list as shown: grouped by the device that saved them (the device saved to most recently
     * first), newest first within each device.
     */
    fun byDevice(backups: List<SavedBackup>): List<Pair<BackupSummary, List<SavedBackup>>> =
        backups.groupBy { it.device.deviceId }.values
            .map { group -> group.maxBy { it.savedAtMs }.device.summary to group.sortedByDescending { it.savedAtMs } }
            .sortedByDescending { (_, list) -> list.first().savedAtMs }

    /** "2026-12-04" (UTC) for [ms]: no date library needed, the same on every platform. */
    fun day(ms: Long): String {
        // Days since 1970-01-01 to a civil date (Howard Hinnant's algorithm).
        val z = ms.floorDiv(86_400_000L) + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }
}
